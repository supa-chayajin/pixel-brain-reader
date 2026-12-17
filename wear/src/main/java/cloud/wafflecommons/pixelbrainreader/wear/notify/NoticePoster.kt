package cloud.wafflecommons.pixelbrainreader.wear.notify

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.bridge.OutboxStore
import cloud.wafflecommons.pixelbrainreader.wear.bridge.StateStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * The watch's own notifications (14.1, WO7; W9): the phone's prompts ([WatchNotices]) against what is
 * posted, one notification per prompt (its tag the prompt's id): posted, updated in place quietly when
 * its words or choices change, cancelled when it leaves. A tap or a clear goes to the phone through
 * [NoticeReceiver]; what the watch did with each prompt is kept ([NoticeMemory]) until it leaves the
 * phone's state. Refreshed at each new state, after a tap, a clock change and when the process starts
 * (a reboot clears notifications). Nothing is posted without the grant the app asks for (Q24).
 */
class NoticePoster(
    private val context: Context,
    private val states: StateStore,
    private val outbox: OutboxStore
) {

    private val lock = Mutex()

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    suspend fun refresh() = lock.withLock { refreshLocked() }

    /**
     * A tap or a clear on [notice], once ([NoticeMemory.took]): [send] queues what goes to the phone and
     * says whether to remember it ([update]); then the notifications follow.
     */
    suspend fun once(notice: Notice, send: suspend () -> Boolean, update: (NoticeMemory) -> NoticeMemory) = lock.withLock {
        val memory = readMemory()
        if (memory.took(notice)) return@withLock
        if (send()) writeMemory(update(memory))
        refreshLocked()
    }

    private suspend fun refreshLocked() {
        val state = try {
            states.current()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The last state couldn't be read: ${e.javaClass.simpleName}")
            return
        }
        val pending = try {
            outbox.read().pending
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        var memory = readMemory()
        if (state != null) {
            val pruned = memory.prunedTo(state.prompts.mapTo(HashSet()) { it.id })
            if (pruned != memory) {
                writeMemory(pruned)
                memory = pruned
            }
        }
        val now = System.currentTimeMillis()
        val notices = WatchNotices.of(state, pending, memory, now)
        val manager = NotificationManagerCompat.from(context)
        val posted = try {
            manager.activeNotifications.filter { it.id == ID_NOTICE && it.tag != null }
        } catch (e: Exception) {
            emptyList()
        }
        // What left the phone's prompts (answered there, ended, cleared here) goes from the wrist.
        posted.filter { shown -> notices.none { it.tag == shown.tag } }.forEach { manager.cancel(it.tag, ID_NOTICE) }
        if (!allowed()) return
        for (notice in notices) {
            val same = posted.any { it.tag == notice.tag && it.notification.extras.getInt(EXTRA_SIGNATURE, 0) == notice.signature }
            if (!same) post(manager, notice, now)
        }
    }

    private fun post(manager: NotificationManagerCompat, notice: Notice, now: Long) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val channel = NoticeChannel.of(notice.kind)
        ensureChannel(manager, channel)
        val body = (listOf(notice.text) + notice.lines).filter { it.isNotEmpty() }.joinToString("\n")
        val builder = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(iconOf(notice.kind))
            .setContentTitle(notice.title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (channel == NoticeChannel.STILL_PLAYING) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
            // An update (the check-in's next step, a habit ticked) never buzzes again.
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setAutoCancel(false)
            .setWhen(notice.postedAt.takeIf { it > 0L } ?: now)
            .setShowWhen(true)
            .setDeleteIntent(NoticeReceiver.clearedIntent(context, notice))
            .addExtras(Bundle().apply { putInt(EXTRA_SIGNATURE, notice.signature) })
        // The sessions' questions open the app's Session page; the rest have nothing more on the watch.
        if (channel == NoticeChannel.STILL_PLAYING || channel == NoticeChannel.FOCUS_DONE) {
            builder.setContentIntent(MainActivity.sessionIntent(context))
        }
        notice.endsAt?.let { builder.setTimeoutAfter((it - now).coerceAtLeast(1L)) }
        notice.choices.forEachIndexed { index, choice ->
            builder.addAction(0, choice.label, NoticeReceiver.choiceIntent(context, notice, choice, index))
        }
        manager.notify(notice.tag, ID_NOTICE, builder.build())
    }

    private fun ensureChannel(manager: NotificationManagerCompat, channel: NoticeChannel) {
        val (name, description) = when (channel) {
            NoticeChannel.CHECK_IN -> R.string.notice_checkin_channel_name to R.string.notice_checkin_channel_description
            NoticeChannel.STILL_PLAYING -> R.string.notice_still_playing_channel_name to R.string.notice_still_playing_channel_description
            NoticeChannel.FOCUS_DONE -> R.string.notice_focus_done_channel_name to R.string.notice_focus_done_channel_description
            NoticeChannel.REMINDERS -> R.string.notice_reminders_channel_name to R.string.notice_reminders_channel_description
        }
        val builder = if (channel == NoticeChannel.STILL_PLAYING) {
            // It vibrates (Q56), without passing Do Not Disturb.
            NotificationChannelCompat.Builder(channel.id, NotificationManagerCompat.IMPORTANCE_HIGH).setVibrationEnabled(true)
        } else {
            NotificationChannelCompat.Builder(channel.id, NotificationManagerCompat.IMPORTANCE_DEFAULT)
        }
        manager.createNotificationChannel(builder.setName(context.getString(name)).setDescription(context.getString(description)).build())
    }

    private fun iconOf(kind: String): Int = when (kind) {
        WatchPromptKinds.CHECK_IN -> R.drawable.ic_complication_mood
        WatchPromptKinds.STILL_PLAYING, WatchPromptKinds.FOCUS_DONE -> R.drawable.ic_complication_session
        WatchPromptKinds.CHORES -> R.drawable.ic_complication_habits
        WatchPromptKinds.MEETING_PREP, WatchPromptKinds.ONE_ON_ONE -> R.drawable.ic_complication_meeting
        else -> R.drawable.ic_complication_tasks
    }

    private fun allowed(): Boolean = notificationsAllowed(context)

    private fun readMemory(): NoticeMemory = NoticeMemory.decode(prefs.getString(KEY_MEMORY, null))

    private fun writeMemory(memory: NoticeMemory) {
        prefs.edit { putString(KEY_MEMORY, NoticeMemory.encode(memory)) }
    }

    companion object {
        private const val TAG = "NoticePoster"
        private const val PREFS = "watch_notices"
        private const val KEY_MEMORY = "memory"
        private const val EXTRA_SIGNATURE = "cloud.wafflecommons.pixelbrainreader.wear.extra.NOTICE_SIGNATURE"

        /** One id for every prompt: each notification is told apart by its tag, the prompt's id. */
        const val ID_NOTICE = 10

        /** Whether the watch app may post its own notifications now: the hello says so to the phone (Q58). */
        fun notificationsAllowed(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
