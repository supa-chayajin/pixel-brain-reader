package cloud.wafflecommons.pixelbrainreader.ui.utils

import android.content.Context
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Runs [block] to its end once started, even when its page closes meanwhile. A tap on another tab closes
 * what was opened over Daily (15.0): a report half written, or a conflict half resolved, went with it.
 * [pageOpen] says whether the page is still there to show what came of it.
 */
internal fun ViewModel.launchToTheEnd(block: suspend CoroutineScope.() -> Unit): Job =
    viewModelScope.launch { withContext(NonCancellable, block) }

/** False once this ViewModel's page has closed for good. */
internal val ViewModel.pageOpen: Boolean get() = viewModelScope.isActive

/**
 * Says a line over whatever is on screen, for work that outlives its page: it holds the app's context alone.
 * A line too long for one toast follows in the next ones (15.1, [inToasts]).
 */
@Composable
internal fun rememberSay(): (String) -> Unit {
    val app = LocalContext.current.applicationContext
    return remember(app) {
        { line -> inToasts(line) { fitsAToast(app, it) }.forEach { Toast.makeText(app, it, Toast.LENGTH_LONG).show() } }
    }
}

/**
 * [line] cut into what [fits] one toast each, in order (15.1, pure): Android shows two lines of an app's toast
 * and drops the rest, so what to do next went unread. Whole sentences while they fit together; one too long
 * alone is halved.
 */
internal fun inToasts(line: String, fits: (String) -> Boolean): List<String> {
    val toasts = mutableListOf<String>()
    line.trim().split(SENTENCE_END).filter { it.isNotBlank() }.forEach { sentence ->
        val joined = toasts.lastOrNull()?.let { "$it $sentence" }
        if (joined != null && fits(joined)) toasts[toasts.lastIndex] = joined else toasts += halved(sentence, fits)
    }
    return toasts
}

/** [text] cut at the space nearest its middle, and each half again, until all of them fit: no toast holds a last word alone. */
private fun halved(text: String, fits: (String) -> Boolean): List<String> {
    if (fits(text)) return listOf(text)
    val middle = text.indices.filter { text[it] == ' ' }.minByOrNull { abs(it - text.length / 2) } ?: return listOf(text)
    return halved(text.take(middle), fits) + halved(text.drop(middle + 1), fits)
}

/** After a sentence's end, at its space: "links.json" and "1.5" stay whole. */
private val SENTENCE_END = Regex("(?<=[.!?…]) +")

/** Whether Android shows [text] whole in a toast, at the device's text size. */
private fun fitsAToast(context: Context, text: String): Boolean {
    val metrics = context.resources.displayMetrics
    val paint = TextPaint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TOAST_TEXT_SP, metrics) }
    val width = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, TOAST_LINE_DP, metrics).toInt()
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, width).build().lineCount <= TOAST_LINES
}

/** The system's toast (SystemUI's text_toast.xml, Android 17): two lines of 234 dp, counted a little short for a wider font. */
private const val TOAST_LINES = 2
private const val TOAST_LINE_DP = 220f
private const val TOAST_TEXT_SP = 14f
