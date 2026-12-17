package cloud.wafflecommons.pixelbrainreader.wear.home

/**
 * The watch app's pages (14.1, WO5; the owner's Q52): Today, Mood and Session, in that order, opening
 * on Today. An intent names a page by its action from this fixed list only, never anything to do:
 * an action only ever comes from a tap on the watch.
 */
enum class WatchPage {
    TODAY,
    MOOD,
    SESSION;

    companion object {
        /** Today's page: the Tasks, Habits, Vitals and Meeting complications, and the tiles' boxes. */
        const val ACTION_TODAY = "cloud.wafflecommons.pixelbrainreader.wear.action.TODAY"

        /** The Session page: the Session complication, its Start, the running session's notification. */
        const val ACTION_SESSION = "cloud.wafflecommons.pixelbrainreader.wear.action.SESSION"

        /** The page an intent's [action] names; any other action, or none, is Today. */
        fun of(action: String?): WatchPage = when (action) {
            ACTION_SESSION -> SESSION
            else -> TODAY
        }
    }
}
