package cloud.wafflecommons.pixelbrainreader.wear.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Queued
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * The watch's own notifications' taps (14.1, WO7): a choice or a clear, queued for the phone as
 * [NoticeActions] says, on what the notification showed (its step, its choice), then what the watch
 * remembers of it and the notifications follow. Not exported: only this app's own notifications reach it.
 */
class NoticeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val notice = noticeOf(intent) ?: return
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val graph = (context.applicationContext as WearApp).graph
        val result = goAsync()
        graph.scope.launch {
            try {
                when (intent.action) {
                    ACTION_CHOICE -> {
                        val choice = WatchChoice(
                            key = intent.getStringExtra(EXTRA_CHOICE).orEmpty(),
                            label = "",
                            sends = intent.getStringExtra(EXTRA_SENDS).orEmpty(),
                            ref = intent.getStringExtra(EXTRA_REF).orEmpty()
                        )
                        val action = NoticeActions.choice(notice, choice, id, now) ?: return@launch
                        // Kept, it ends the prompt here or walks on; not kept, the notification stays to try again.
                        graph.notices.once(notice, send = { graph.link.queue(action) == Queued.KEPT }) {
                            NoticeActions.remember(it, notice, choice, id)
                        }
                        // Keep playing or Stop: the running session's notification follows what waits.
                        graph.sessions.refresh()
                    }
                    ACTION_CLEARED -> graph.notices.once(notice, send = {
                        // Android clears a notification at its end the way a swipe does: the phone has
                        // nothing to clear then (it would refuse a tap after the end anyway).
                        if (!NoticeActions.endedBy(notice, now)) graph.link.queue(NoticeActions.cleared(notice, id, now))
                        // Cleared here whatever the phone will say: it never shows again.
                        true
                    }) { it.handle(notice.tag) }
                }
            } finally {
                result.finish()
            }
            // The send can wait on the radio: after the receiver is done.
            graph.link.flush(fresh = true)
        }
    }

    companion object {
        private const val ACTION_CHOICE = "cloud.wafflecommons.pixelbrainreader.wear.action.NOTICE_CHOICE"
        private const val ACTION_CLEARED = "cloud.wafflecommons.pixelbrainreader.wear.action.NOTICE_CLEARED"
        private const val EXTRA_TAG = "tag"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_STEP = "step"
        private const val EXTRA_AFTER = "after"
        private const val EXTRA_HAS_NEXT = "has_next"
        private const val EXTRA_ENDS_AT = "ends_at"
        private const val EXTRA_CHOICE = "choice"
        private const val EXTRA_SENDS = "sends"
        private const val EXTRA_REF = "ref"
        private const val NO_END = -1L

        /** [choice] of [notice] tapped: its own intent, told apart by its data (the prompt, the step, its place). */
        fun choiceIntent(context: Context, notice: Notice, choice: WatchChoice, index: Int): PendingIntent {
            val intent = base(context, notice, ACTION_CHOICE, "choice/${notice.tag}/${notice.step}/$index")
                .putExtra(EXTRA_CHOICE, choice.key)
                .putExtra(EXTRA_SENDS, choice.sends)
                .putExtra(EXTRA_REF, choice.ref)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** [notice] cleared (swiped away, or cleared with the others). */
        fun clearedIntent(context: Context, notice: Notice): PendingIntent {
            val intent = base(context, notice, ACTION_CLEARED, "cleared/${notice.tag}")
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun base(context: Context, notice: Notice, action: String, path: String): Intent =
            Intent(context, NoticeReceiver::class.java)
                .setAction(action)
                .setData(Uri.fromParts("pbr-notice", path, null))
                .putExtra(EXTRA_TAG, notice.tag)
                .putExtra(EXTRA_KIND, notice.kind)
                .putExtra(EXTRA_STEP, notice.step)
                .putExtra(EXTRA_AFTER, notice.after)
                .putExtra(EXTRA_HAS_NEXT, notice.hasNext)
                .putExtra(EXTRA_ENDS_AT, notice.endsAt ?: NO_END)

        /** The notification's prompt and step as it was posted; null for an intent without one. */
        private fun noticeOf(intent: Intent): Notice? {
            val tag = intent.getStringExtra(EXTRA_TAG)?.takeIf { it.isNotEmpty() } ?: return null
            return Notice(
                tag = tag,
                kind = intent.getStringExtra(EXTRA_KIND).orEmpty(),
                step = intent.getStringExtra(EXTRA_STEP).orEmpty(),
                title = "",
                text = "",
                lines = emptyList(),
                choices = emptyList(),
                postedAt = 0L,
                endsAt = intent.getLongExtra(EXTRA_ENDS_AT, NO_END).takeIf { it != NO_END },
                after = intent.getStringExtra(EXTRA_AFTER),
                hasNext = intent.getBooleanExtra(EXTRA_HAS_NEXT, false)
            )
        }
    }
}
