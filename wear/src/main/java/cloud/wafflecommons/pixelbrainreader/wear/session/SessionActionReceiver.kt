package cloud.wafflecommons.pixelbrainreader.wear.session

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Queued
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * The running session's buttons on the wrist (14.1, WO3c): Stop, and Keep playing while asked, each
 * queued for the phone as 14.0's kind, naming the session by the start the watch showed. Not
 * exported: only this app's own notification reaches it.
 */
class SessionActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val startedAt = intent.getLongExtra(EXTRA_STARTED_AT, 0L)
        val action = SessionActions.of(intent.action, startedAt, UUID.randomUUID().toString(), System.currentTimeMillis()) ?: return
        val graph = (context.applicationContext as WearApp).graph
        val result = goAsync()
        graph.scope.launch {
            var kept = false
            try {
                taps.withLock {
                    // 14.1 review: a second tap while the first waits (or one delivered twice) is not sent again.
                    if (SessionActions.alreadyWaiting(action, graph.outboxNow().pending)) return@withLock
                    kept = graph.link.queue(action) == Queued.KEPT
                }
                // The stop or the keep waits in the outbox: the notification follows it at once.
                graph.sessions.refresh()
            } finally {
                result.finish()
            }
            // Sent after the receiver is done: a radio that takes its time never holds the button on screen.
            if (kept) graph.link.flush(fresh = true)
        }
    }

    companion object {
        /** One tap at a time, so the check of what waits and the queueing go together. */
        private val taps = Mutex()

        private const val EXTRA_STARTED_AT = "started_at"

        /** Stop for [notice]'s session: Focus's or the game's kind. */
        fun stopIntent(context: Context, notice: SessionNotice): PendingIntent = when (notice.kind) {
            SessionKind.FOCUS -> intent(context, SessionActions.STOP_FOCUS, notice.startedAt, REQUEST_STOP_FOCUS)
            SessionKind.GAME -> intent(context, SessionActions.STOP_GAME, notice.startedAt, REQUEST_STOP_GAME)
        }

        /** Keep playing for [notice]'s game, while the phone asks "Still playing?". */
        fun keepPlayingIntent(context: Context, notice: SessionNotice): PendingIntent =
            intent(context, SessionActions.KEEP_PLAYING, notice.startedAt, REQUEST_KEEP_PLAYING)

        private fun intent(context: Context, action: String, startedAt: Long, request: Int): PendingIntent {
            val intent = Intent(context, SessionActionReceiver::class.java).setAction(action).putExtra(EXTRA_STARTED_AT, startedAt)
            return PendingIntent.getBroadcast(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private const val REQUEST_STOP_FOCUS = 1
        private const val REQUEST_STOP_GAME = 2
        private const val REQUEST_KEEP_PLAYING = 3
    }
}
