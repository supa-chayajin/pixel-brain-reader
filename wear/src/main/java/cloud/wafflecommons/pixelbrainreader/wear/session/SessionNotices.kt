package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Which running session a notice is: each has its own notification, so both can show. */
enum class SessionKind(val notificationId: Int) {
    FOCUS(1),
    GAME(2)
}

/**
 * A running session as the watch's notification shows it (14.1, WO3c; Q23): its [title] and line
 * ([text]), the start the phone sent ([startedAt], which Stop and Keep playing name), the moment its
 * timer counts down to or up from ([reference], wall-clock milliseconds, [countDown] for Focus), when
 * it goes by itself ([endsAt]: Focus's end, an unanswered "Still playing?"'s deadline; null: until
 * the phone says), and whether Keep playing is offered.
 */
data class SessionNotice(
    val kind: SessionKind,
    val title: String,
    val text: String,
    val startedAt: Long,
    val reference: Long,
    val countDown: Boolean,
    val endsAt: Long?,
    val keepPlaying: Boolean
)

object SessionNotices {

    /** A game's title as a notification's title. */
    const val TITLE = 40

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    /**
     * The sessions to show at [now] from the phone's last [state]. Only a 14.1 phone's: a 14.0 phone's
     * own session notification still reaches the wrist, which would show each twice. Focus until its
     * end; a game until an unanswered "Still playing?" runs out. A session whose Stop waits in the
     * outbox ([pending], tapped after it began) is over already, and a Keep playing tapped since the
     * question takes the question away until the phone's next state.
     */
    fun of(state: WatchState?, pending: List<WatchAction>, now: Long, zone: ZoneId): List<SessionNotice> {
        state ?: return emptyList()
        if (state.phoneVersionCode < BridgeVersions.V14_1) return emptyList()
        val notices = mutableListOf<SessionNotice>()
        state.sessions.focus?.let { focus ->
            val stopped = pending.any { it is WatchAction.StopFocus && it.at >= focus.startedAt }
            if (now < focus.endsAt && !stopped) {
                notices += SessionNotice(
                    kind = SessionKind.FOCUS,
                    title = "Focus",
                    text = "Ends at ${time(focus.endsAt, zone)}",
                    startedAt = focus.startedAt,
                    reference = focus.endsAt,
                    countDown = true,
                    endsAt = focus.endsAt,
                    keepPlaying = false
                )
            }
        }
        state.sessions.game?.let { game ->
            val stopped = pending.any { it is WatchAction.StopGame && it.at >= game.startedAt }
            val answerBy = game.answerBy
            val askedAt = game.askedAt
            val over = answerBy != null && now >= answerBy
            if (!stopped && !over) {
                val asked = askedAt != null && answerBy != null
                val kept = askedAt != null && pending.any { it is WatchAction.KeepPlaying && it.at >= askedAt }
                val ask = asked && !kept
                notices += SessionNotice(
                    kind = SessionKind.GAME,
                    title = game.title.takeIf { it.isNotBlank() }?.let { BridgeText.line(it, TITLE) } ?: "Game",
                    text = if (ask) "Still playing? Answer by ${time(answerBy, zone)}" else "Since ${time(game.startedAt, zone)}",
                    startedAt = game.startedAt,
                    reference = game.startedAt,
                    countDown = false,
                    endsAt = if (kept) null else answerBy,
                    keepPlaying = ask
                )
            }
        }
        return notices
    }

    private fun time(millis: Long?, zone: ZoneId): String = millis?.let { TIME.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: ""
}
