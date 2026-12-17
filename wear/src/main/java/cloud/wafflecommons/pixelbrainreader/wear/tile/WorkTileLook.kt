package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import java.time.Instant

/**
 * What the Work tile shows (14.1, WO3b; the owner's Q32 and Q86): the next meeting and the next action,
 * in Work mode only. The phone sends nothing of work outside Work mode or under screen-share safe, and
 * the tile says which; past the mode's end ([until]) it stops showing work even while the phone is
 * away, as the Meeting complication does. Pure, for the tests.
 */
data class WorkTileLook(
    /** "14:00" and its title; null when no meeting is left. */
    val meeting: Meeting?,
    val next: Next?,
    /** Why there is nothing to show (before any state, outside Work mode, screen-share safe), or that nothing is planned. */
    val notice: String?,
    val away: String?
) {
    data class Meeting(val time: String, val title: String) {
        val description: String get() = "Next meeting at $time" + if (title.isNotEmpty()) ": $title" else ""
    }

    data class Next(val project: String, val text: String)

    companion object {
        const val TITLE = "Work"
        const val ONLY_IN_WORK = "Shows in Work mode"
        const val SCREEN_SHARE_SAFE = "Hidden while screen-share safe"
        const val NOTHING_PLANNED = "No meeting or action left"

        fun of(glance: TileGlance): WorkTileLook {
            val view = glance.view ?: return WorkTileLook(null, null, TileGlance.WAITING_FOR_PHONE, glance.away)
            val state = view.state
            val now = glance.now.toEpochMilli()
            val ended = state.mode.until?.let { now >= it } ?: false
            // A tile's mode tap still waiting moves the mode at once: work then shows only in Work.
            val inWork = state.mode.current == WatchModeKeys.WORK && !ended
            val work = state.work?.takeIf { inWork && !view.waiting.mode }
            if (work == null) {
                val why = when {
                    inWork && view.waiting.mode -> TileGlance.WAITING_FOR_PHONE
                    !inWork -> ONLY_IN_WORK
                    state.mode.screenShareSafe -> SCREEN_SHARE_SAFE
                    else -> ONLY_IN_WORK
                }
                return WorkTileLook(null, null, why, glance.away)
            }
            val meeting = work.meetings.filter { it.startsAt > now }.minByOrNull { it.startsAt }?.let {
                Meeting(TileGlance.time(it.startsAt, glance.zone), BridgeText.line(it.title, TEXT_LENGTH))
            }
            val next = work.next?.takeIf { it.text.isNotBlank() }?.let { Next(BridgeText.line(it.project, TEXT_LENGTH), BridgeText.line(it.text, TEXT_LENGTH)) }
            return WorkTileLook(meeting, next, if (meeting == null && next == null) NOTHING_PLANNED else null, glance.away)
        }

        /** When the look changes by itself: each meeting's start, and the mode's end. */
        fun changesAfter(glance: TileGlance): List<Instant> {
            val state = glance.view?.state ?: return emptyList()
            val starts = state.work?.meetings.orEmpty().map { it.startsAt }
            return (starts + listOfNotNull(state.mode.until)).map(Instant::ofEpochMilli).filter { it.isAfter(glance.now) }.distinct().sorted()
        }

        private const val TEXT_LENGTH = 40
    }
}
