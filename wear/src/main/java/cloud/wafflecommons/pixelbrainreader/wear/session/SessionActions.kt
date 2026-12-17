package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction

/**
 * The running session's buttons as the phone takes them (14.1, WO3c): each 14.0's kind, naming the
 * session by the start the watch showed ([startedAt]), so a session started on the phone stops too.
 * Pure, for the tests.
 */
object SessionActions {

    const val STOP_FOCUS = "cloud.wafflecommons.pixelbrainreader.wear.action.STOP_FOCUS"
    const val STOP_GAME = "cloud.wafflecommons.pixelbrainreader.wear.action.STOP_GAME"
    const val KEEP_PLAYING = "cloud.wafflecommons.pixelbrainreader.wear.action.KEEP_PLAYING"

    /** The action a button sends, tapped at [at]; null for a button this version doesn't know or no start. */
    /**
     * True when [action] is already waiting in [pending] (14.1 review): a second tap on Stop while the
     * first waits for the phone, or the same tap delivered twice; the phone would refuse the second, and
     * the tiles would say so for an hour. A Keep playing behind a stop of its session waits too.
     */
    fun alreadyWaiting(action: WatchAction, pending: List<WatchAction>): Boolean = when (action) {
        is WatchAction.StopFocus -> pending.any { it is WatchAction.StopFocus && it.startedAt == action.startedAt }
        is WatchAction.StopGame -> pending.any { it is WatchAction.StopGame && it.startedAt == action.startedAt }
        is WatchAction.KeepPlaying -> pending.any {
            (it is WatchAction.KeepPlaying && it.startedAt == action.startedAt) || (it is WatchAction.StopGame && it.startedAt == action.startedAt)
        }
        else -> false
    }

    fun of(button: String?, startedAt: Long, id: String, at: Long): WatchAction? {
        if (startedAt <= 0L) return null
        return when (button) {
            STOP_FOCUS -> WatchAction.StopFocus(id, at, startedAt = startedAt)
            STOP_GAME -> WatchAction.StopGame(id, at, startedAt = startedAt)
            KEEP_PLAYING -> WatchAction.KeepPlaying(id, at, startedAt = startedAt)
            else -> null
        }
    }
}
