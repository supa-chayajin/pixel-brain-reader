package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.bridge.isOver

/** A tap a tile offers in place (14.1, WO3b): each one of 14.0's kinds, named by what the tile showed. */
sealed interface Tap {
    /** Ticks the next open task. */
    data class TickTask(val taskId: String) : Tap

    /** The next mode after [from], the mode the edge button showed. */
    data class CycleMode(val from: String) : Tap

    /** A Focus session of [minutes]. */
    data class StartFocus(val minutes: Int) : Tap

    /** The game the tile showed, by its page key (Q50); blank when the phone sent none (a 14.0 phone picks). */
    data class PlayAgain(val gameKey: String) : Tap

    /** Stops the Focus session that began at [startedAt]. */
    data class StopFocus(val startedAt: Long) : Tap

    /** Stops the game that began at [startedAt]. */
    data class StopGame(val startedAt: Long) : Tap

    /** Answers "Still playing?" for the game that began at [startedAt]. */
    data class KeepPlaying(val startedAt: Long) : Tap
}

/**
 * The tiles' taps as clickable ids and back, and the action each sends (14.1, WO3b). A tile's tap
 * comes back as a new request naming the id it touched; the system may name the same id again on a
 * later request, so each id carries its layout's [nonce] and the service acts on an id once. Pure.
 */
object TileTaps {

    private const val SEPARATOR = '|'

    /** The clickable id of [tap] in the layout drawn as [nonce]. */
    fun id(tap: Tap, nonce: String): String = nonce + SEPARATOR + when (tap) {
        is Tap.TickTask -> "t" + SEPARATOR + tap.taskId
        is Tap.CycleMode -> "m" + SEPARATOR + tap.from
        is Tap.StartFocus -> "f" + SEPARATOR + tap.minutes
        is Tap.PlayAgain -> "g" + SEPARATOR + tap.gameKey
        is Tap.StopFocus -> "sf" + SEPARATOR + tap.startedAt
        is Tap.StopGame -> "sg" + SEPARATOR + tap.startedAt
        is Tap.KeepPlaying -> "k" + SEPARATOR + tap.startedAt
    }

    /** The tap an [id] names, or null for any other id (one this version doesn't draw, the app's own). */
    fun parse(id: String?): Tap? {
        val parts = id?.split(SEPARATOR, limit = 3)?.takeIf { it.size == 3 && it[0].isNotEmpty() } ?: return null
        val arg = parts[2]
        return when (parts[1]) {
            "t" -> arg.takeIf { it.isNotEmpty() }?.let(Tap::TickTask)
            "m" -> arg.takeIf { it.isNotEmpty() }?.let(Tap::CycleMode)
            "f" -> arg.toIntOrNull()?.takeIf { it > 0 }?.let(Tap::StartFocus)
            "g" -> Tap.PlayAgain(arg)
            "sf" -> arg.toLongOrNull()?.let(Tap::StopFocus)
            "sg" -> arg.toLongOrNull()?.let(Tap::StopGame)
            "k" -> arg.toLongOrNull()?.let(Tap::KeepPlaying)
            else -> null
        }
    }

    /**
     * The action [tap] sends, as [id] tapped [at], when it still applies to [view] (the task still open,
     * the mode still the one shown, no session running or the last one over by time as the looks show
     * it, the session shown still running): null
     * otherwise, so a tap answered twice never acts twice. A stop or a keep names a start still in
     * [pending] by its id, which the outbox sends only after it; else the start the tile showed.
     */
    fun action(tap: Tap, view: PendingView, pending: List<WatchAction>, id: String, at: Long): WatchAction? {
        val state = view.state
        if (state.readOnly) return null
        val sessions = state.sessions
        return when (tap) {
            is Tap.TickTask -> state.tasks.items.firstOrNull { it.id == tap.taskId && !it.done }
                ?.let { WatchAction.ToggleTask(id, at, taskId = it.id, done = true) }
            is Tap.CycleMode -> if (state.mode.current == tap.from) WatchAction.CycleMode(id, at, from = tap.from) else null
            is Tap.StartFocus -> if (sessions.focus?.isOver(at) != false && sessions.focusOffered) WatchAction.StartFocus(id, at, tap.minutes) else null
            is Tap.PlayAgain -> if (sessions.game?.isOver(at) != false && !sessions.nextGame.isNullOrBlank()) {
                WatchAction.StartGame(id, at, page = tap.gameKey.takeIf { it.isNotBlank() })
            } else {
                null
            }
            is Tap.StopFocus -> if (sessions.focus?.startedAt == tap.startedAt) {
                val start = pending.lastOrNull { it is WatchAction.StartFocus && it.at == tap.startedAt }
                WatchAction.StopFocus(id, at, startedAt = if (start == null) tap.startedAt else null, startId = start?.id)
            } else {
                null
            }
            is Tap.StopGame -> if (sessions.game?.startedAt == tap.startedAt) {
                val start = pending.lastOrNull { it is WatchAction.StartGame && it.at == tap.startedAt }
                WatchAction.StopGame(id, at, startedAt = if (start == null) tap.startedAt else null, startId = start?.id)
            } else {
                null
            }
            is Tap.KeepPlaying -> {
                val game = sessions.game
                if (game?.startedAt == tap.startedAt && game.askedAt != null) {
                    val start = pending.lastOrNull { it is WatchAction.StartGame && it.at == tap.startedAt }
                    WatchAction.KeepPlaying(id, at, startedAt = if (start == null) tap.startedAt else null, startId = start?.id)
                } else {
                    null
                }
            }
        }
    }
}
