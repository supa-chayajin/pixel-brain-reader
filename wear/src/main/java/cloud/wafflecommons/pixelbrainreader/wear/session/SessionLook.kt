package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.wear.tile.SessionTileLook
import cloud.wafflecommons.pixelbrainreader.wear.tile.Tap
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import java.time.Instant

/**
 * The app's Session page (14.1, WO5; RFC-010 §3): the sessions running, each with its timer and Stop,
 * and Keep playing while "Still playing?" asks; with nothing running, Focus's lengths (while the mode
 * offers Focus) and the game to play again. From the state with what waits applied (Q48), not tied
 * to the day (a session runs past midnight). Its taps are the tiles' ([Tap], acted on through
 * `TileTaps.action`). On a read-only phone everything shows and nothing can be tapped. Pure.
 */
data class SessionLook(
    /** Focus first, then the game: both can run. */
    val running: List<Running>,
    /** What can start, with nothing running; null otherwise. */
    val start: Start?,
    /** "Waiting for the phone" before any state, "Read-only phone", or that nothing can start in this mode. */
    val notice: String?,
    val away: String?
) {
    sealed interface Running {
        val marked: Boolean
        val stop: Tap?
    }

    /** Focus runs until [endsAt] ("10:25"). */
    data class Focus(val startedAt: Long, val endsAt: Long, val ends: String, override val marked: Boolean, override val stop: Tap?) : Running

    /** A game runs since [startedAt] ("09:40"); [answerBy] ("10:50") while "Still playing?" asks, then [keep]. */
    data class Game(
        val title: String,
        val startedAt: Long,
        val since: String,
        val answerBy: String?,
        override val marked: Boolean,
        override val stop: Tap?,
        val keep: Tap?
    ) : Running

    /** Focus's lengths (empty while the mode hides Focus) and the game to play again (null without one). */
    data class Start(val focus: List<SessionTileLook.FocusChoice>, val game: SessionTileLook.Game?)

    companion object {
        const val TITLE = "Session"
        const val NOTHING = "Nothing to start in this mode"

        fun of(glance: TileGlance): SessionLook {
            val view = glance.view ?: return SessionLook(emptyList(), null, TileGlance.WAITING_FOR_PHONE, glance.away)
            val state = view.state
            val sessions = state.sessions
            val readOnly = state.readOnly
            val now = glance.now.toEpochMilli()
            val running = buildList {
                sessions.focus?.takeIf { now < it.endsAt }?.let { focus ->
                    add(Focus(focus.startedAt, focus.endsAt, TileGlance.time(focus.endsAt, glance.zone), view.waiting.focus,
                        stop = if (readOnly) null else Tap.StopFocus(focus.startedAt)))
                }
                // A "Still playing?" left unanswered ends the session at the time it was due (the phone's rule).
                sessions.game?.takeIf { game -> game.answerBy?.let { now < it } ?: true }?.let { game ->
                    val asked = game.askedAt != null && game.answerBy != null
                    add(
                        Game(
                            title = game.title.takeIf { it.isNotBlank() }?.let { BridgeText.line(it, TITLE_LENGTH) } ?: SessionTileLook.GAME,
                            startedAt = game.startedAt,
                            since = TileGlance.time(game.startedAt, glance.zone),
                            answerBy = game.answerBy?.takeIf { asked }?.let { TileGlance.time(it, glance.zone) },
                            marked = view.waiting.game,
                            stop = if (readOnly) null else Tap.StopGame(game.startedAt),
                            keep = if (readOnly || !asked) null else Tap.KeepPlaying(game.startedAt)
                        )
                    )
                }
            }
            val notice = if (readOnly) TileGlance.READ_ONLY else null
            if (running.isNotEmpty()) return SessionLook(running, null, notice, glance.away)
            // With nothing running, the tile's own choices: the same lengths, the same game.
            val idle = SessionTileLook.of(glance).content as? SessionTileLook.Idle
                ?: return SessionLook(emptyList(), null, notice ?: NOTHING, glance.away)
            return SessionLook(emptyList(), Start(idle.focus, idle.game), notice, glance.away)
        }

        /** When the page changes by itself: Focus's end, the question's deadline. */
        fun changesAfter(glance: TileGlance): List<Instant> = SessionTileLook.changesAfter(glance)

        private const val TITLE_LENGTH = 32
    }
}
