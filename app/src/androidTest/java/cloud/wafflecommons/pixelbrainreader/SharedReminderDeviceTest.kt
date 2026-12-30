package cloud.wafflecommons.pixelbrainreader

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A meeting's reminders already in the shade as the screen starts being shared (15.1's MT): their title goes,
 * the rest stays, the tap included. Android alone can say what it kept of a notification. Emulator only.
 */
@RunWith(AndroidJUnit4::class)
class SharedReminderDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val before = manager.activeNotifications.map { it.id }.toSet()

    /** Android adds a summary of its own above two notifications of an app: it isn't ours, and says nothing. */
    private fun mine(): List<StatusBarNotification> = manager.activeNotifications
        .filter { it.id !in before && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .sortedBy { it.id }

    private fun StatusBarNotification.said(key: String): String = notification.extras.getCharSequence(key).toString()

    /** Android posts a notification a moment after it is asked to. */
    private fun waitFor(what: String, ready: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ready()) {
            check(System.currentTimeMillis() < end) { what }
            Thread.sleep(50)
        }
    }

    @After
    fun tearDown() = mine().forEach { manager.cancel(it.tag, it.id) }

    @Test
    fun aReminderInTheShadeLosesItsTitleAlone() {
        NotificationHelper.postMeetingPrep(context, "a meeting", "Planning", notes = 3, decisions = 1)
        NotificationHelper.postOneOnOne(context, "a one on one", "Catching up", linked = false)
        waitFor("the reminders aren't posted: are the app's notifications allowed?") { mine().size == 2 }
        val told = mine().map { it.said(Notification.EXTRA_TITLE) }
        assertEquals(listOf("Planning in 10 min", "Catching up in 30 min"), told)
        val texts = mine().map { it.said(Notification.EXTRA_TEXT) }

        NotificationHelper.hideMeetingTitles(context)
        waitFor("the titles stay") { mine().none { it.said(Notification.EXTRA_TITLE) in told } }
        assertEquals(listOf("Meeting in 10 min", "Meeting in 30 min"), mine().map { it.said(Notification.EXTRA_TITLE) })
        assertEquals(texts, mine().map { it.said(Notification.EXTRA_TEXT) })
        mine().forEach { shown ->
            assertNotNull("a tap still opens the meeting", shown.notification.contentIntent)
            assertEquals("silently", Notification.FLAG_ONLY_ALERT_ONCE, shown.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        }
    }
}
