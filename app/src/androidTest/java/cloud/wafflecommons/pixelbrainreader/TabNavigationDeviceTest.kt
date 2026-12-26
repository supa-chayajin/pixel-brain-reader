package cloud.wafflecommons.pixelbrainreader

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.wafflecommons.pixelbrainreader.ui.main.Screen
import cloud.wafflecommons.pixelbrainreader.ui.main.V11Routes
import cloud.wafflecommons.pixelbrainreader.ui.main.openTab
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A tab always answers (15.0): Settings over Daily, or a project over Projects, made the tab's tap do
 * nothing. Runs the real back stack on a graph of made-up pages: no vault, no app state is touched.
 */
@RunWith(AndroidJUnit4::class)
class TabNavigationDeviceTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController

    @Before
    fun graph() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = DAILY) {
                listOf(DAILY, SETTINGS, SETTINGS_PAGE, HABITS, PROJECTS, "$PROJECT/{root}").forEach { route ->
                    composable(route) { page -> Text(page.arguments?.getString("root")?.let { "$PROJECT/$it" } ?: route) }
                }
            }
        }
    }

    @Test
    fun dailyClosesTheSettingsOpenedOverIt() {
        open(SETTINGS)
        open(SETTINGS_PAGE)

        tap(DAILY)

        shows(DAILY)
    }

    @Test
    fun dailyShowsDailyAfterAnotherTab() {
        open(SETTINGS)
        open(SETTINGS_PAGE)
        tap(HABITS)
        shows(HABITS)

        tap(DAILY)
        shows(DAILY)

        // And no Settings page comes back later on.
        tap(HABITS)
        tap(DAILY)
        shows(DAILY)
    }

    @Test
    fun theTabItIsInGoesBackToItsOwnPage() {
        tap(PROJECTS)
        open("$PROJECT/a")

        tap(PROJECTS)

        shows(PROJECTS)
    }

    @Test
    fun anotherTabComesBackAsItWasLeft() {
        tap(PROJECTS)
        open("$PROJECT/a")
        tap(HABITS)
        shows(HABITS)

        tap(PROJECTS)
        shows("$PROJECT/a")

        tap(DAILY)
        shows(DAILY)
        tap(PROJECTS)
        shows("$PROJECT/a")
    }

    @Test
    fun aTabShownForAPageOpenedFromDailyOpensItsOwnPage() {
        // Projects left on a project, then another one opened from Daily: the bar marks Projects as open.
        tap(PROJECTS)
        open("$PROJECT/a")
        tap(DAILY)
        open("$PROJECT/b")

        tap(PROJECTS, shown = true)
        shows(PROJECTS)

        // The page it was left on is gone for good.
        tap(HABITS)
        tap(PROJECTS)
        shows(PROJECTS)
    }

    @Test
    fun backFromATabStillGoesToDaily() {
        open(SETTINGS)
        tap(HABITS)

        compose.runOnUiThread { nav.popBackStack() }

        shows(DAILY)
    }

    private fun open(route: String) {
        compose.runOnUiThread { nav.navigate(route) }
        compose.waitForIdle()
    }

    private fun tap(tab: String, shown: Boolean = false) {
        compose.runOnUiThread { nav.openTab(tab, shown) }
        compose.waitForIdle()
    }

    private fun shows(page: String) {
        compose.waitForIdle()
        compose.onNodeWithText(page).assertIsDisplayed()
    }

    private companion object {
        const val DAILY = Screen.DailyNote
        const val SETTINGS = "settings"
        const val SETTINGS_PAGE = "settings_page"
        const val HABITS = "habits"
        const val PROJECTS = V11Routes.PROJECTS
        const val PROJECT = "a_project"
    }
}
