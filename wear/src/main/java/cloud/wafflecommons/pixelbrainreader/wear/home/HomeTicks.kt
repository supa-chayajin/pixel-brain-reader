package cloud.wafflecommons.pixelbrainreader.wear.home

import cloud.wafflecommons.pixelbrainreader.wear.session.SessionLook
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import cloud.wafflecommons.pixelbrainreader.wear.today.TodayLook
import java.time.Duration
import java.time.Instant

/**
 * When the app's pages change by themselves (14.1, WO5): Focus's end, the question's deadline, the
 * away line's minute, a timeline entry going by (15.0), the watch's midnight (Today's counts are no
 * longer today's). The pages read the
 * clock again then, and at least every [MAX_WAIT_MS] (a clock set by hand). Pure.
 */
object HomeTicks {

    /** The longest the pages go without reading the clock, while they show. */
    const val MAX_WAIT_MS = 60_000L

    /** The next moment [glance]'s pages change by themselves. */
    fun nextChange(glance: TileGlance): Instant {
        val midnight = glance.now.atZone(glance.zone).toLocalDate().plusDays(1).atStartOfDay(glance.zone).toInstant()
        return (SessionLook.changesAfter(glance) + TodayLook.changesAfter(glance) + listOfNotNull(glance.awayChange()))
            .filter { it.isAfter(glance.now) }
            .minOrNull()
            ?.coerceAtMost(midnight)
            ?: midnight
    }

    /** How long to wait from [glance]'s moment before reading the clock again: never less than a millisecond. */
    fun waitMillis(glance: TileGlance): Long =
        Duration.between(glance.now, nextChange(glance)).toMillis().coerceIn(1L, MAX_WAIT_MS)
}
