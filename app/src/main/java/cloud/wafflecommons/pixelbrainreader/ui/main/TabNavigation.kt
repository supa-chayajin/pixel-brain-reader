package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination

/**
 * Opens [tab] (a [NavTabs] key, or Daily), from the bar, the rail, a widget or a notice. A tab always
 * answers (15.0, the owner's answer of 2026-12-26): Daily shows Daily, and the tab the page on screen was
 * opened from goes back to its own page. Restoring what the tab held, as between two tabs, put the page
 * opened over it straight back (Settings over Daily, a project over Projects), so the tap did nothing.
 * Between the other tabs, each still comes back as it was left.
 *
 * @param shown the bar already marks [tab] as open, for one of its pages opened from elsewhere (a
 *   project from Daily): its own page then, never the one it was left on.
 */
internal fun NavController.openTab(tab: String, shown: Boolean = false) {
    // Daily is the graph's start, so it is always under the others.
    val daily = graph.findStartDestination().route ?: return
    val inAnotherTab = NavTabs.ALL.any { it.key != daily && holds(it.key) }
    when {
        tab == daily -> popBackStack(daily, inclusive = false, saveState = inAnotherTab)
        holds(tab) -> popBackStack(tab, inclusive = false)
        else -> {
            if (shown) clearBackStack(tab)
            navigate(tab) {
                // Another tab's pages wait for its next tap; what was opened over Daily closes for good.
                popUpTo(daily) { saveState = inAnotherTab }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
}

/** True when a page of [route] is on the back stack. */
private fun NavController.holds(route: String): Boolean = runCatching { getBackStackEntry(route) }.isSuccess
