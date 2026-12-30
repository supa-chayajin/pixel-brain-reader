package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/** Brings back the phone's floating bar, hidden as a page scrolls down; nothing to do outside the main screen. */
val LocalShowNavBar: ProvidableCompositionLocal<() -> Unit> = staticCompositionLocalOf { {} }

/**
 * Brings the bar back each time one of [keys] changes (15.1). The main screen does it for a new route; a
 * tab whose pages open and close inside it (Projects' and Repo's) has none to tell it, so a page scrolled
 * down and closed left the tab without its bar.
 */
@Composable
fun ShowNavBarOn(vararg keys: Any?) {
    val show = LocalShowNavBar.current
    LaunchedEffect(*keys) { show() }
}
