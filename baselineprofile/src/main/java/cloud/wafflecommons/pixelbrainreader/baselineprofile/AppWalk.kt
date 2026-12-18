package cloud.wafflecommons.pixelbrainreader.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

/** The phone app, as the phone emulator holds it (15.0's CS). */
internal const val TARGET_PACKAGE = "cloud.wafflecommons.pixelbrainreader"

/** How long a screen may take on the emulator. */
private const val SCREEN_WAIT_MS = 20_000L

/** How long the app must stay stopped before a cold start. */
private const val SETTLE_MS = 1_500L

/** How many times the app is stopped before the start goes on regardless. */
private const val STOP_TRIES = 5

/**
 * Waits until Daily is drawn: its Add box on a writing device, else its "More today" fold. A logged-out
 * app shows the login screen, never these: the walk then stops, rather than keep a profile of the
 * login alone.
 */
internal fun MacrobenchmarkScope.waitForDaily() {
    val shown = device.wait(Until.hasObject(By.textStartsWith("Add a task")), SCREEN_WAIT_MS) == true ||
        device.wait(Until.hasObject(By.text("More today")), SCREEN_WAIT_MS) == true
    check(shown) { "Daily didn't show: is the app logged in on this device?" }
    device.waitForIdle()
}

/**
 * Leaves no background job to bring the app back: the start's indexing and the widgets' rebuild run as
 * jobs, and Android starts the app again at once for a job a stop cut short, before the cold start it
 * would spoil (the benchmark's first run, 18 December: a job restarted it half a second after the
 * stop). Its jobs are cancelled while it runs, then it is stopped, until it stays stopped (WorkManager
 * schedules a job it lost again); its next start schedules them again, as any start does.
 */
internal fun MacrobenchmarkScope.stopBackgroundWork() {
    repeat(STOP_TRIES) {
        device.executeShellCommand("cmd jobscheduler cancel $TARGET_PACKAGE")
        killProcess()
        Thread.sleep(SETTLE_MS)
        if (device.executeShellCommand("pidof $TARGET_PACKAGE").isBlank()) return
    }
}

/** Scrolls Daily's blocks down and back, when it scrolls. */
internal fun MacrobenchmarkScope.scrollDaily() {
    val list = device.findObject(By.scrollable(true)) ?: return
    list.setGestureMargin(device.displayWidth / 5)
    list.fling(Direction.DOWN)
    device.waitForIdle()
    list.fling(Direction.UP)
    device.waitForIdle()
}

/** Opens a tab by its name when the navigation shows it (the rail shows every tab, a phone's bar four). */
internal fun MacrobenchmarkScope.openTab(name: String) {
    val tab = device.findObject(By.text(name)) ?: return
    tab.click()
    device.waitForIdle()
}
