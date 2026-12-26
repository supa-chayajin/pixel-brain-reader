package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import cloud.wafflecommons.pixelbrainreader.ui.components.TabReturn

/**
 * A tap on [tab] in the bar or the rail: [openTab], and a tab that was open already goes back to its
 * first page, the one it opened inside itself closed too ([TabReturn]).
 *
 * @param shown as [openTab]'s.
 */
internal fun NavController.tapTab(tab: String, shown: Boolean, tabReturn: TabReturn) {
    if (shown || holds(tab)) tabReturn.ask(tab)
    openTab(tab, shown)
}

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
    val inAnotherTab = inATab(daily)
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

/**
 * Opens [route], a page that isn't a tab, for a notice, a widget, a tile or a share: over Daily, with what
 * it was asked for. Until 15.0 it restored the page of that kind left open before, with what that one was
 * asked for: a second meeting's reminder showed the first meeting's prep, the Log tile the log without its
 * new entry, a second shared error the first one.
 */
internal fun NavController.openPage(route: String) {
    val daily = graph.findStartDestination().route ?: return
    val inAnotherTab = inATab(daily)
    navigate(route) { popUpTo(daily) { saveState = inAnotherTab } }
}

/**
 * Shows Repo's own page, for a note or a folder opened from anywhere: never a page it was left on (the
 * hand-off composer), which would cover the note.
 */
internal fun NavController.openRepo() {
    openTab(Screen.Home)
    popBackStack(Screen.Home, inclusive = false)
}

/** True when one of the tabs, other than [daily], holds the page on screen. */
private fun NavController.inATab(daily: String): Boolean = NavTabs.ALL.any { it.key != daily && holds(it.key) }

/** True when a page of [route] is on the back stack. */
private fun NavController.holds(route: String): Boolean = runCatching { getBackStackEntry(route) }.isSuccess
