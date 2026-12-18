package cloud.wafflecommons.pixelbrainreader.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a start and the first screens run (15.0's CS), kept by the plugin in
 * app/src/main/generated/baselineProfiles. Run through :app:generateBaselineProfile only.
 */
@RunWith(AndroidJUnit4::class)
class StartupProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** The cold start to Daily: also the start-up profile, which R8 lays out first in the APK. */
    @Test
    fun startup() = rule.collect(packageName = TARGET_PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        waitForDaily()
    }

    /** Daily's blocks and the tabs opened most after it: compiled ahead, never laid out with the start. */
    @Test
    fun firstScreens() = rule.collect(packageName = TARGET_PACKAGE) {
        pressHome()
        startActivityAndWait()
        waitForDaily()
        scrollDaily()
        for (tab in listOf("Mood", "Habits", "Daily")) openTab(tab)
    }
}
