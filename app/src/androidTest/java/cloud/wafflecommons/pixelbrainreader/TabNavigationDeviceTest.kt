package cloud.wafflecommons.pixelbrainreader

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.wafflecommons.pixelbrainreader.ui.components.HubListDetail
import cloud.wafflecommons.pixelbrainreader.ui.components.LocalShowNavBar
import cloud.wafflecommons.pixelbrainreader.ui.components.LocalTabReturn
import cloud.wafflecommons.pixelbrainreader.ui.components.TabReturn
import cloud.wafflecommons.pixelbrainreader.ui.main.ExpressiveNavBar
import cloud.wafflecommons.pixelbrainreader.ui.main.NavBarHideOnScroll
import cloud.wafflecommons.pixelbrainreader.ui.main.Screen
import cloud.wafflecommons.pixelbrainreader.ui.main.V11Routes
import cloud.wafflecommons.pixelbrainreader.ui.main.isOpenTab
import cloud.wafflecommons.pixelbrainreader.ui.main.openPage
import cloud.wafflecommons.pixelbrainreader.ui.main.openRepo
import cloud.wafflecommons.pixelbrainreader.ui.main.tapTab
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith

/**
 * A tab always answers (15.0): Settings over Daily, or a project over Projects, made the tab's tap do
 * nothing. Each tap goes through the real bar (the review of 2026-12-26: it kept the open tab's tap to
 * itself, so a test on the back stack alone passed), on a graph of made-up pages and the real hub of a list
 * and its page: no vault, no app state is touched. The bar hides as a page scrolls down, as in the app, and
 * a page closed inside its tab brings it back (15.1).
 */
@RunWith(AndroidJUnit4::class)
class TabNavigationDeviceTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController

    /** The phone's Back. */
    private lateinit var back: OnBackPressedDispatcher

    /** What hides the bar as a page scrolls down, wired as the main screen's. */
    private val barHide = NavBarHideOnScroll(thresholdPx = 60f)

    /** The app's bar over the made-up pages, wired as the main screen's; [narrow] makes any window a phone's. */
    private fun app(narrow: Boolean = true) {
        // Daily's sun turns for as long as Daily is open: the test moves the clock, or it would wait for its end.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (narrow) Density(density.density * NARROWER) else density) {
                nav = rememberNavController()
                back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                val tabReturn = remember { TabReturn() }
                val entry by nav.currentBackStackEntryAsState()
                val route = entry?.destination?.route
                CompositionLocalProvider(LocalTabReturn provides tabReturn, LocalShowNavBar provides barHide::show) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).nestedScroll(barHide)) {
                            NavHost(nav, startDestination = Screen.DailyNote) {
                                listOf(Screen.DailyNote, Screen.Home, HABITS, SETTINGS, SETTINGS_PAGE).forEach { page ->
                                    composable(page) { Text("Page $page") }
                                }
                                composable(V11Routes.PROJECTS) {
                                    HubListDetail(
                                        list = { _, onOpen -> Column { Text(THE_LIST); Button(onClick = { onOpen("a") }) { Text("Open a") } } },
                                        detail = { root, _ ->
                                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                                Text("Project $root")
                                                Spacer(Modifier.height(4_000.dp))
                                            }
                                        },
                                        emptyDetail = { Text("None open") },
                                        tab = V11Routes.PROJECTS
                                    )
                                }
                                composable(V11Routes.PROJECT) { page -> Text("Project ${page.arguments?.getString("root")} alone") }
                                composable(PREP) { page -> Text("Prep ${page.arguments?.getString("entry")}") }
                            }
                        }
                        ExpressiveNavBar(
                            currentRoute = route,
                            isViewingDailyNote = false,
                            isLargeScreen = false,
                            order = listOf(Screen.Home, HABITS, V11Routes.PROJECTS),
                            onSelect = { tab -> nav.tapTab(tab, shown = isOpenTab(tab, route, isViewingDailyNote = false), tabReturn = tabReturn) }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun dailyClosesTheSettingsOpenedOverIt() {
        app()
        open(SETTINGS)
        open(SETTINGS_PAGE)

        tap("Daily")

        shows("Page ${Screen.DailyNote}")
    }

    @Test
    fun dailyShowsDailyAfterAnotherTab() {
        app()
        open(SETTINGS)
        open(SETTINGS_PAGE)
        tap("Habits")
        shows("Page $HABITS")

        tap("Daily")
        shows("Page ${Screen.DailyNote}")

        // And no Settings page comes back later on.
        tap("Habits")
        tap("Daily")
        shows("Page ${Screen.DailyNote}")
    }

    @Test
    fun theOpenTabClosesTheProjectOpenedInIt() {
        app()
        tap("Projects")
        openProjectInTheHub()

        tap("Projects")

        shows(THE_LIST)
        gone("Project a")
    }

    @Test
    fun theOpenTabClosesTheProjectOpenedInItSideBySideToo() {
        app(narrow = false)
        tap("Projects")
        openProjectInTheHub()

        tap("Projects")

        shows(THE_LIST)
        gone("Project a")
    }

    @Test
    fun theOpenTabClosesThePageOverTheProjectAndTheProject() {
        app()
        tap("Projects")
        openProjectInTheHub()
        open(SETTINGS)
        gone("Project a")

        tap("Projects")

        shows(THE_LIST)
        gone("Project a")
    }

    @Test
    fun anotherTabComesBackAsItWasLeft() {
        app()
        tap("Projects")
        openProjectInTheHub()
        tap("Habits")
        shows("Page $HABITS")

        tap("Projects")
        shows("Project a")

        tap("Daily")
        shows("Page ${Screen.DailyNote}")
        tap("Projects")
        shows("Project a")
    }

    @Test
    fun aTabShownForAPageOpenedFromDailyOpensItsOwnPage() {
        app()
        // Projects left on a project, then another one opened from Daily: the bar marks Projects as open.
        tap("Projects")
        openProjectInTheHub()
        tap("Daily")
        open(V11Routes.project("b"))
        shows("Project b alone")

        tap("Projects")
        shows(THE_LIST)
        gone("Project a")

        // The page it was left on is gone for good.
        tap("Habits")
        tap("Projects")
        shows(THE_LIST)
        gone("Project a")
    }

    @Test
    fun backFromATabStillGoesToDaily() {
        app()
        open(SETTINGS)
        tap("Habits")

        ask { popBackStack() }

        shows("Page ${Screen.DailyNote}")
    }

    @Test
    fun aSecondReminderOpensItsOwnMeeting() {
        app()
        ask { openPage("prep/a") }
        shows("Prep a")

        ask { openPage("prep/b") }
        shows("Prep b")

        // Over Daily, and alone: Back never goes through the first one.
        ask { popBackStack() }
        shows("Page ${Screen.DailyNote}")
    }

    @Test
    fun aReminderLeavesTheTabAsItWas() {
        app()
        tap("Projects")
        openProjectInTheHub()

        ask { openPage("prep/a") }
        shows("Prep a")

        tap("Projects")
        shows("Project a")
    }

    @Test
    fun aNoteToReadIsNeverUnderThePageRepoWasLeftOn() {
        app()
        tap("Repo")
        open(SETTINGS)
        tap("Daily")

        ask { openRepo() }

        shows("Page ${Screen.Home}")
    }

    @Test
    fun aScrolledProjectClosedBringsTheBarBack() {
        app()
        tap("Projects")
        openProjectInTheHub()
        scrollTheProjectDown()
        assertTrue("hidden as the page scrolls down", barHide.hidden)

        compose.runOnUiThread { back.onBackPressed() }
        settle()

        shows(THE_LIST)
        assertFalse(barHide.hidden)
    }

    /** The finger goes up the page, from its bottom to its top. */
    private fun scrollTheProjectDown() {
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        settle()
    }

    private fun openProjectInTheHub() {
        compose.onNodeWithText("Open a").performClick()
        settle()
        shows("Project a")
    }

    private fun open(route: String) = ask { navigate(route) }

    private fun ask(open: NavHostController.() -> Unit) {
        settle()
        compose.runOnUiThread { nav.open() }
        settle()
    }

    /** Taps [name] in the bar: the tab's icon carries its name, and the piece around it takes the tap. */
    private fun tap(name: String) {
        settle()
        compose.onNode(hasContentDescription(name) and hasClickAction()).performClick()
        settle()
    }

    /** Long enough for a page or a pane to have slid in. */
    private fun settle() {
        compose.mainClock.advanceTimeBy(SETTLED_MS)
        compose.waitForIdle()
    }

    private fun shows(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    private fun gone(text: String) = compose.onNodeWithText(text).assertDoesNotExist()

    private companion object {
        const val HABITS = "habits"
        const val SETTINGS = "settings"
        const val SETTINGS_PAGE = "settings_page"
        const val PREP = "prep/{entry}"
        const val THE_LIST = "The projects"

        /** An unfolded Fold (about 850 dp) or a tablet counts as a phone. */
        const val NARROWER = 2.4f

        const val SETTLED_MS = 1_000L
    }
}
