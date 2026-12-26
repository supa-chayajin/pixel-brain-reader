package cloud.wafflecommons.pixelbrainreader.ui.main

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageDecoder
import android.util.Log
import android.util.LruCache
import android.webkit.WebView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** What came of drawing a diagram. */
internal sealed interface MermaidDrawing {
    /** The picture, and the diagram's own size in dp. */
    class Picture(val image: ImageBitmap, val width: Float, val height: Float) : MermaidDrawing

    /** Why there is none. [ofTheSource]: Mermaid can't read it as it is written, so asking again changes nothing. */
    data class Problem(val reason: String, val ofTheSource: Boolean) : MermaidDrawing
}

/**
 * Draws the notes' Mermaid diagrams as pictures (15.0), so that a note scrolls over plain images: one
 * hidden page ([MermaidPage.PAINTER]), opened with the first diagram, draws them one after the other,
 * offline, and closes a minute after the last. The pictures stay in memory while there is room, never
 * on the disk: a diagram can come from a private note.
 */
@Singleton
class MermaidPainter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    private val drawn = object : LruCache<MermaidRequest, MermaidDrawing>(MEMORY_BYTES) {
        override fun sizeOf(key: MermaidRequest, value: MermaidDrawing): Int =
            if (value is MermaidDrawing.Picture) value.image.asAndroidBitmap().allocationByteCount else PROBLEM_BYTES
    }

    /** One diagram at a time, in the order asked. */
    private val turn = Mutex()

    // The page and its clock: read and written on the main thread only.
    private var page: WebView? = null
    private var closing: Job? = null
    private var lastId = 0

    /** The question the page hasn't answered yet: it never will once the page is gone. */
    private var asking: CancellableContinuation<String?>? = null

    /** What is already drawn for [request], at once. */
    internal fun ready(request: MermaidRequest): MermaidDrawing? = drawn[request]

    internal suspend fun draw(request: MermaidRequest): MermaidDrawing =
        // The turn is taken and given back on the main thread: a caller that stops halfway, its own
        // dispatcher gone with it, would keep it for good otherwise.
        drawn[request] ?: withContext(Dispatchers.Main) {
            turn.withLock {
                drawn[request] ?: paint(request).also { drawing ->
                    val lasting = drawing is MermaidDrawing.Picture || (drawing as? MermaidDrawing.Problem)?.ofTheSource == true
                    if (lasting) drawn.put(request, drawing)
                }
            }
        }

    private suspend fun paint(request: MermaidRequest): MermaidDrawing {
        closing?.cancel()
        return try {
            val answer = withTimeoutOrNull(TIMEOUT_MS) {
                // The page's process can be reclaimed while it draws: a fresh one gets a second try.
                ask(request) ?: ask(request)
            }
            // Stuck, or gone twice: the next diagram starts from a fresh page.
            if (answer == null) close()
            answer?.let { drawingOf(it) } ?: MermaidDrawing.Problem(NO_ANSWER, ofTheSource = false)
        } finally {
            closeLater()
        }
    }

    /** Asks the page for [request] and waits; null when the page went away meanwhile or can't open. */
    private suspend fun ask(request: MermaidRequest): String? {
        val view = page ?: open() ?: return null
        while (view.ask(MermaidPage.IS_READY) != "true") {
            if (page !== view) return null
            delay(POLL_MS)
        }
        val id = ++lastId
        view.evaluateJavascript(MermaidPage.draw(id, request), null)
        while (page === view) {
            val answer = view.ask(MermaidPage.take(id))
            if (answer != null && answer != "null") return answer
            delay(POLL_MS)
        }
        return null
    }

    @SuppressLint("SetJavaScriptEnabled") // Mermaid draws with scripts: only the bundled one, offline.
    private suspend fun open(): WebView? {
        // Starting the web engine holds the main thread for a moment: once the note has slid in.
        delay(OPEN_AFTER_MS)
        val view = try {
            WebView(context)
        } catch (e: RuntimeException) {
            // No WebView on this device, or one being updated.
            Log.w(TAG, "No web view to draw with: ${e.javaClass.simpleName}")
            return null
        }
        with(view.settings) {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            // The page measures the words, and its picture draws them, at their own size: the note enlarges
            // the picture with the phone's font size, and the web view would enlarge the words measured too.
            textZoom = 100
        }
        view.webViewClient = OfflineMermaidClient(onGone = { gone -> if (page === gone) close() else gone.destroy() })
        // A viewport: some kinds measure the page they are laid out on.
        view.layout(0, 0, VIEWPORT, VIEWPORT)
        view.loadDataWithBaseURL(MermaidPage.BASE_URL, MermaidPage.PAINTER, "text/html", "utf-8", null)
        page = view
        return view
    }

    private fun close() {
        page?.destroy()
        page = null
        asking?.takeIf { it.isActive }?.resume(null)
        asking = null
    }

    private fun closeLater() {
        closing?.cancel()
        closing = scope.launch(Dispatchers.Main) {
            delay(KEEP_OPEN_MS)
            turn.withLock { close() }
        }
    }

    private suspend fun WebView.ask(script: String): String? = suspendCancellableCoroutine { waiting ->
        asking = waiting
        evaluateJavascript(script) { if (waiting.isActive) waiting.resume(it) }
    }

    private suspend fun drawingOf(answer: String): MermaidDrawing = withContext(Dispatchers.Default) {
        try {
            val read = json.decodeFromString<Answer>(answer)
            if (read.png == null) {
                MermaidDrawing.Problem(read.error?.ifBlank { null } ?: NO_ANSWER, ofTheSource = read.error != null)
            } else {
                val bytes = ByteBuffer.wrap(Base64.getDecoder().decode(read.png))
                MermaidDrawing.Picture(ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)).asImageBitmap(), read.width, read.height)
            }
        } catch (e: SerializationException) {
            unreadable(e)
        } catch (e: IOException) {
            unreadable(e)
        } catch (e: IllegalArgumentException) {
            unreadable(e)
        }
    }

    private fun unreadable(e: Exception): MermaidDrawing {
        Log.w(TAG, "A drawing can't be read: ${e.javaClass.simpleName}")
        return MermaidDrawing.Problem(NO_ANSWER, ofTheSource = false)
    }

    /** What the page answers: a picture and its size, or Mermaid's error. */
    @Serializable
    private data class Answer(val width: Float = 0f, val height: Float = 0f, val png: String? = null, val error: String? = null)

    private companion object {
        const val TAG = "MermaidPainter"
        const val NO_ANSWER = "The drawing didn't come through."
        const val MEMORY_BYTES = 48 * 1024 * 1024
        const val PROBLEM_BYTES = 1024
        const val VIEWPORT = 1200
        const val POLL_MS = 25L
        const val OPEN_AFTER_MS = 300L
        const val KEEP_OPEN_MS = 60_000L
        const val TIMEOUT_MS = 30_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}
