@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.main

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cloud.wafflecommons.pixelbrainreader.ui.components.rememberCopyToClipboard
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.delay

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MermaidEntryPoint {
    fun mermaidPainter(): MermaidPainter
}

@Composable
private fun rememberMermaidPainter(): MermaidPainter {
    val context = LocalContext.current.applicationContext
    return remember(context) { EntryPointAccessors.fromApplication(context, MermaidEntryPoint::class.java).mermaidPainter() }
}

/** The diagrams' colours on a note's page, from the scheme in use. */
@Composable
private fun rememberMermaidStyle(): MermaidStyle {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) { MermaidStyle.of(scheme) }
}

/** How large a diagram shows in the note. */
internal object MermaidFit {
    /** Below half their size, a diagram's words are too small to read. */
    private const val SMALLEST = 0.5f
    private const val SCROLLED = 0.75f

    /** The whole diagram in [room] while its words can be read; a wider one is larger, and scrolls sideways. */
    fun scale(width: Float, room: Float): Float {
        if (width <= room) return 1f
        val whole = room / width
        return if (whole >= SMALLEST) whole else SCROLLED
    }
}

/**
 * A ```mermaid block of a note, drawn straight on its page (15.0, the owner's look): the picture
 * [MermaidPainter] made of it, a tap opening it full screen to zoom. A block Mermaid can't read
 * shows its code and why. [live]: in the preview over the editor, the last drawing stays while its
 * block is being written.
 */
@Composable
fun MermaidDiagram(source: String, modifier: Modifier = Modifier, live: Boolean = false) {
    val painter = rememberMermaidPainter()
    val style = rememberMermaidStyle()
    val density = LocalDensity.current
    var open by rememberSaveable(source) { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        // The diagram's words follow the text size chosen on the phone, as the note's do.
        val room = maxWidth.value / density.fontScale
        val width = MermaidPage.widthFor(source, room)
        val sharpness = density.density * density.fontScale
        val request = remember(source, style, width, sharpness) { MermaidRequest(source, style, width, sharpness) }
        val shown = remember(if (live) Unit else source) { ShownDiagram().apply { painter.ready(request)?.let { take(it, source) } } }
        LaunchedEffect(request) { shown.take(painter.draw(request), source, keepPicture = live) }

        val picture = shown.picture
        val problem = shown.problem
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (picture != null) {
                val scale = MermaidFit.scale(picture.width, room) * density.fontScale
                DiagramPicture(picture, scale, shown.description, onOpen = { open = true })
            }
            if (problem != null) DiagramProblem(problem)
            if (picture == null) if (problem != null) DiagramCode(source) else DiagramWaiting()
        }
    }
    if (open) MermaidDialog(source, style, onDismiss = { open = false })
}

/** What a diagram's place shows: its last picture, and what is wrong with it now. */
@Stable
private class ShownDiagram {
    var picture by mutableStateOf<MermaidDrawing.Picture?>(null)
        private set
    var problem by mutableStateOf<MermaidDrawing.Problem?>(null)
        private set

    /** What [picture] is, for TalkBack: the last drawing's own words while the block goes on being written. */
    var description by mutableStateOf("")
        private set

    fun take(drawing: MermaidDrawing, source: String, keepPicture: Boolean = false) {
        when (drawing) {
            is MermaidDrawing.Picture -> {
                picture = drawing
                description = MermaidPage.describe(source)
            }
            is MermaidDrawing.Problem -> if (!keepPicture) picture = null
        }
        problem = drawing as? MermaidDrawing.Problem
    }
}

@Composable
private fun DiagramPicture(picture: MermaidDrawing.Picture, scale: Float, description: String, onOpen: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Open full screen", role = Role.Image, onClick = onOpen)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Image(
                bitmap = picture.image,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.size((picture.width * scale).dp, (picture.height * scale).dp)
            )
        }
    }
}

/** Mermaid's first line says where: "Parse error on line 3". */
@Composable
private fun DiagramProblem(problem: MermaidDrawing.Problem) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
        Text(
            "This diagram can't be drawn. " + problem.reason.lineSequence().first().trim().trimEnd(':', '.') + ".",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The block as a note shows any other code. */
@Composable
private fun DiagramCode(source: String) {
    // A fence longer than any run of backticks in the source: nothing in it can end the block.
    val fence = "`".repeat(maxOf(3, (Regex("`+").findAll(source).maxOfOrNull { it.value.length } ?: 0) + 1))
    MarkwonContent(content = "$fence\n$source\n$fence", onWikiLinkClick = {}, modifier = Modifier.fillMaxWidth())
}

/** A diagram's place while it is drawn: a sign of life only when it takes a moment. */
@Composable
private fun DiagramWaiting() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLOW_MS)
        slow = true
    }
    Box(
        modifier = Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = "Drawing the diagram" },
        contentAlignment = Alignment.Center
    ) {
        if (slow) LoadingIndicator()
    }
}

private const val SLOW_MS = 400L

/**
 * The diagram full screen, drawn offline. Scripts must run (Mermaid draws with them), but only the
 * bundled file is ever loaded: network loads are blocked, the client refuses every other request,
 * and files and content providers stay out of reach.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MermaidWebView(source: String, style: MermaidStyle, modifier: Modifier) {
    val html = remember(source, style) { MermaidPage.html(source, style) }
    // A page whose process the system reclaimed can't be used again: another takes its place.
    var tries by remember { mutableIntStateOf(0) }
    key(tries) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    with(settings) {
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = true
                        builtInZoomControls = true
                        displayZoomControls = false
                    }
                    webViewClient = OfflineMermaidClient(onGone = { tries++ })
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
            },
            update = { view ->
                if (view.tag != html) {
                    view.tag = html
                    view.loadDataWithBaseURL(MermaidPage.BASE_URL, html, "text/html", "utf-8", null)
                }
            },
            onRelease = { it.destroy() },
            modifier = modifier
        )
    }
}

@Composable
private fun MermaidDialog(source: String, style: MermaidStyle, onDismiss: () -> Unit) {
    val copy = rememberCopyToClipboard()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                    Text(MermaidPage.nameOf(source), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { copy(source) }, shapes = ButtonDefaults.shapes()) { Text("Copy source") }
                }
                Text(
                    "Drawn on the phone, offline. Pinch to zoom.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                MermaidWebView(source, style, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
