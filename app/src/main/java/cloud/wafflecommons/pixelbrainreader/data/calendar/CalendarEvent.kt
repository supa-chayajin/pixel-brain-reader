package cloud.wafflecommons.pixelbrainreader.data.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * One occurrence of an event of the phone's own calendar (15.1's QT), as the Calendar tile and its panel
 * show it. Read when they do and kept nowhere: not in the vault, not in Room, not in a log.
 */
data class CalendarEvent(
    /** The event's id in the phone's calendar: a tap opens it there. */
    val id: Long,
    val title: String,
    /** The calendar's name, as the calendar app shows it. */
    val calendar: String,
    val begin: Instant,
    val end: Instant,
    val allDay: Boolean
) {
    /** When it is over: an event with no length lasts its minute. */
    val over: Instant get() = maxOf(end, begin.plus(ONE_MINUTE))

    /** A day on site, a trip: what happens meanwhile matters more. */
    val isBackground: Boolean get() = Duration.between(begin, over) > BACKGROUND

    /** The day it starts. The provider dates an all-day event at midnight UTC, which is another moment here. */
    fun firstDay(zone: ZoneId): LocalDate = begin.atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()

    /** The last day it touches: one that ends at midnight belongs to the day before. */
    fun lastDay(zone: ZoneId): LocalDate =
        maxOf(firstDay(zone), over.minusMillis(1).atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate())

    companion object {
        /** Longer than this, a running event is a background. */
        val BACKGROUND: Duration = Duration.ofHours(4)
        private val ONE_MINUTE: Duration = Duration.ofMinutes(1)
    }
}
