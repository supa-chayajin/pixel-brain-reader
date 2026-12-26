package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * A tap on the tab already open (15.0, the owner's answer of 2026-12-26: "goes back to its first page").
 * The pages opened over the tab's own close with the back stack; the ones it opens inside itself
 * (Projects' and Repo's, beside their list or over it) are its own to close, through [OnTabReturn].
 */
@Stable
class TabReturn {
    /** The tab asked to go back to its first page, until it has. */
    var asked: String? by mutableStateOf(null)
        private set

    fun ask(tab: String) {
        asked = tab
    }

    internal fun answered() {
        asked = null
    }
}

/** The bar's and the rail's asks, for the tab on screen; null outside the main screen (a test, a preview). */
val LocalTabReturn: ProvidableCompositionLocal<TabReturn?> = staticCompositionLocalOf { null }

/**
 * Runs [toFirstPage] when [tab], this page's own, was tapped while it was open. Asked before the page is
 * back on screen (another page was over it), it runs as soon as it is.
 */
@Composable
fun OnTabReturn(tab: String, toFirstPage: () -> Unit) {
    val tabReturn = LocalTabReturn.current ?: return
    val act by rememberUpdatedState(toFirstPage)
    LaunchedEffect(tabReturn.asked) {
        if (tabReturn.asked == tab) {
            tabReturn.answered()
            act()
        }
    }
}
