package cloud.wafflecommons.pixelbrainreader.wear.session

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.bridge.OutboxStore
import cloud.wafflecommons.pixelbrainreader.wear.bridge.StateStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

/**
 * The running sessions on the wrist (14.1, WO3c; RFC-010 §3, Q23): one ongoing notification per
 * running session ([SessionNotices]), each an Ongoing Activity, so the face shows its icon and the
 * recents its timer; its tap opens the app's Session page; Stop, and Keep playing while asked, go to
 * the phone as 14.0's kinds ([SessionActionReceiver]). Low and quiet, and the watch's own.
 *
 * Refreshed at each new state, after a clock change (the timers count on the watch's uptime,
 * converted from the phone's wall-clock times at each post), after a tap, and when the app's process
 * starts (a reboot clears notifications). A session leaves by itself at its end ([SessionNotice.endsAt]),
 * the phone away. Nothing is posted without the notification grant (Q24), which the app asks for
 * when it first opens (WO5).
 */
class SessionOngoing(
    private val context: Context,
    private val states: StateStore,
    private val outbox: OutboxStore
) {

    private val lock = Mutex()

    suspend fun refresh() = lock.withLock {
        val state = try {
            states.current()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The last state couldn't be read: ${e.javaClass.simpleName}")
            return@withLock
        }
        val pending = try {
            outbox.read().pending
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val now = System.currentTimeMillis()
        val notices = SessionNotices.of(state, pending, now, ZoneId.systemDefault())
        val manager = NotificationManagerCompat.from(context)
        SessionKind.entries.forEach { kind ->
            val notice = notices.firstOrNull { it.kind == kind }
            if (notice == null) manager.cancel(kind.notificationId) else post(manager, notice, now)
        }
    }

    private fun post(manager: NotificationManagerCompat, notice: SessionNotice, now: Long) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.session_channel_name))
                .setDescription(context.getString(R.string.session_channel_description))
                .setVibrationEnabled(false)
                .setSound(null, null)
                .build()
        )
        val open = MainActivity.sessionIntent(context)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_complication_session)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setLocalOnly(true)
            .setWhen(notice.reference)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(notice.countDown)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.session_stop), SessionActionReceiver.stopIntent(context, notice))
        if (notice.keepPlaying) {
            builder.addAction(0, context.getString(R.string.session_keep_playing), SessionActionReceiver.keepPlayingIntent(context, notice))
        }
        notice.endsAt?.let { builder.setTimeoutAfter((it - now).coerceAtLeast(1L)) }
        // The Ongoing Activity's timers count on the watch's uptime: the phone's wall-clock times converted now.
        val elapsed = SystemClock.elapsedRealtime() + (notice.reference - now)
        val time = if (notice.countDown) Status.TimerPart(elapsed) else Status.StopwatchPart(elapsed)
        val status = Status.Builder()
            .addTemplate("#type# · #time#")
            .addPart("type", Status.TextPart(notice.title))
            .addPart("time", time)
            .build()
        OngoingActivity.Builder(context, notice.kind.notificationId, builder)
            .setStaticIcon(R.drawable.ic_complication_session)
            .setTouchIntent(open)
            .setStatus(status)
            .build()
            .apply(context)
        manager.notify(notice.kind.notificationId, builder.build())
    }

    private companion object {
        const val TAG = "SessionOngoing"
        const val CHANNEL = "session"
    }
}
