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
