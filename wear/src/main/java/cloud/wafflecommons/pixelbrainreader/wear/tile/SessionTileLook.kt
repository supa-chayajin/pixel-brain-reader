package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import java.time.Instant

/**
 * What the Session tile shows (14.1, WO3b; the owner's Q32, Q86, Q87): idle, Focus's 25 · 50 · 90 and
 * the game to play again (Q50: the one it shows); running, Focus counting down or the game counting up
 * with Stop on the edge button; "Still playing?" with Keep playing on the edge button and Stop above
 * it. A session a waiting tap started or stopped shows so at once, marked. Not tied to the day: a
 * session runs past midnight. Pure, for the tests.
 */
data class SessionTileLook(val content: Content, val away: String?) {

    sealed interface Content

    /** Before any state. */
    data object Waiting : Content

    /** Nothing runs: what can start ([focus] empty while Focus is hidden in the mode; [game] null without one). */
    data class Idle(val focus: List<FocusChoice>, val game: Game?, val readOnly: Boolean) : Content

    /** A Focus choice; [highlighted] for the phone's default length. */
    data class FocusChoice(val minutes: Int, val highlighted: Boolean, val tap: Tap?)

    /** The game to play again. */
    data class Game(val title: String, val tap: Tap?)

    /** Focus runs until [endsAt] ("15:12"); [marked] while its start or stop waits. */
    data class Focus(val endsAt: Long, val ends: String, val marked: Boolean, val stop: Tap?) : Content

    /** A game runs since [startedAt] ("20:15"). */
    data class Playing(val title: String, val startedAt: Long, val since: String, val marked: Boolean, val stop: Tap?) : Content

    /** The phone asks "Still playing?" until [answerBy] ("23:15"). */
    data class Asked(
        val title: String,
        val startedAt: Long,
        val since: String,
        val answerBy: String,
        val marked: Boolean,
        val keep: Tap?,
        val stop: Tap?
    ) : Content

    /** Nothing runs and nothing can start in this mode. */
    data object Nothing : Content

    companion object {
        const val TITLE = "Session"
        const val DEFAULT_FOCUS = 50
        const val GAME = "Game"

        /** The look of [glance] at its moment. */
        fun of(glance: TileGlance): SessionTileLook {
            val view = glance.view ?: return SessionTileLook(Waiting, glance.away)
            val state = view.state
            val sessions = state.sessions
            val now = glance.now.toEpochMilli()
            val readOnly = state.readOnly
            val focus = sessions.focus?.takeIf { now < it.endsAt }
            if (focus != null) {
                val stop = if (readOnly) null else Tap.StopFocus(focus.startedAt)
                return SessionTileLook(Focus(focus.endsAt, TileGlance.time(focus.endsAt, glance.zone), view.waiting.focus, stop), glance.away)
            }
            // A "Still playing?" left unanswered ends the session at the time it was due (the phone's rule).
            val game = sessions.game?.takeIf { game -> game.answerBy?.let { now < it } ?: true }
            if (game != null) {
                val title = game.title.takeIf { it.isNotBlank() }?.let { BridgeText.line(it, TITLE_LENGTH) } ?: GAME
                val since = TileGlance.time(game.startedAt, glance.zone)
                val stop = if (readOnly) null else Tap.StopGame(game.startedAt)
                val answerBy = game.answerBy
                val content = if (game.askedAt != null && answerBy != null) {
                    Asked(title, game.startedAt, since, TileGlance.time(answerBy, glance.zone), view.waiting.game,
                        keep = if (readOnly) null else Tap.KeepPlaying(game.startedAt), stop = stop)
                } else {
                    Playing(title, game.startedAt, since, view.waiting.game, stop)
                }
                return SessionTileLook(content, glance.away)
            }
            val choices = if (sessions.focusOffered) {
                sessions.focusMinutes.filter { it > 0 }.distinct().take(MAX_CHOICES).map { minutes ->
                    FocusChoice(minutes, highlighted = minutes == DEFAULT_FOCUS, tap = if (readOnly) null else Tap.StartFocus(minutes))
                }
            } else {
                emptyList()
            }
            val next = sessions.nextGame?.takeIf { it.isNotBlank() }?.let {
                Game(BridgeText.line(it, TITLE_LENGTH), tap = if (readOnly) null else Tap.PlayAgain(sessions.nextGameKey.orEmpty()))
            }
            if (choices.isEmpty() && next == null) return SessionTileLook(Nothing, glance.away)
            return SessionTileLook(Idle(choices, next, readOnly), glance.away)
        }

        /** When the look changes by itself after [glance]'s moment: Focus's end, the question's deadline. */
        fun changesAfter(glance: TileGlance): List<Instant> {
            val sessions = glance.view?.state?.sessions ?: return emptyList()
            return listOfNotNull(sessions.focus?.endsAt, sessions.game?.answerBy)
                .map(Instant::ofEpochMilli)
                .filter { it.isAfter(glance.now) }
                .sorted()
        }

        private const val TITLE_LENGTH = 32
        private const val MAX_CHOICES = 3
    }
}
