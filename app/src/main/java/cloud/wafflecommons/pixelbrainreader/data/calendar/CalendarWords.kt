package cloud.wafflecommons.pixelbrainreader.data.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the Calendar tile says: two short lines, and whether an event is running or about to start. */
data class CalendarNow(val title: String, val line: String, val lit: Boolean)

/** One event of the panel: [time] as its day reads it, its [title] and its [calendar] as the screen may show them, [event] as it is. */
data class CalendarPanelRow(val time: String, val title: String, val calendar: String, val event: CalendarEvent, val running: Boolean = false)

/** A day of the panel. [earlier]: what is over already, which the panel folds. */
data class CalendarPanelDay(val date: LocalDate, val rows: List<CalendarPanelRow>, val earlier: List<CalendarPanelRow> = emptyList())

/**
 * The words of the Calendar tile and its panel (15.1's QT; the owner's answers of 2026-12-30: "the event,
 * and the time left"). Pure: the events and the moment in, the lines out. [hideTitles] is the locked phone
 * and Screen-share safe: times stay, titles don't (MT's rule), nor a calendar's name, which can be an address.
 */
object CalendarWords {

    /** How far the tile looks for the next event. */
    const val DAYS_AHEAD = 8L

    /** An event this close goes before the one still running. */
    const val SOON_MINUTES = 10L

    const val HIDDEN_TITLE = "Event"
    private const val HIDDEN_RUNNING = "Busy"

    /**
     * The tile. The event running now, unless another starts within [SOON_MINUTES]; else the next of the
     * day; else what runs in the background (more than four hours); else the first of the days ahead. An
     * all-day event never takes the tile: it would hold it the whole day. Null when nothing comes.
     */
    fun tile(events: List<CalendarEvent>, now: ZonedDateTime, hideTitles: Boolean): CalendarNow? {
        val zone = now.zone
        // To the minute, as the clock beside it reads: at 14:05 and some seconds, 14:30 is in 25 min.
        val moment = now.toInstant().truncatedTo(ChronoUnit.MINUTES)
        val timed = events.filter { !it.allDay && it.over > moment }
        val running = timed.filter { it.begin <= moment }
        // The last one started: what an overlap means now.
        val current = running.filterNot { it.isBackground }.maxWithOrNull(compareBy<CalendarEvent> { it.begin }.thenByDescending { it.over })
        val next = timed.filter { it.begin > moment }.minWithOrNull(compareBy<CalendarEvent> { it.begin }.thenBy { it.over })
        val soon = next != null && minutesTo(next.begin, moment) <= SOON_MINUTES
        val background = running.filter { it.isBackground }.maxByOrNull { it.begin }

        fun coming(event: CalendarEvent) =
            CalendarNow(if (hideTitles) HIDDEN_TITLE else event.title, timeTo(event.begin, moment, zone), lit = soon)

        fun until(event: CalendarEvent, lit: Boolean) =
            CalendarNow(if (hideTitles) HIDDEN_RUNNING else event.title, "until ${endOf(event.over, moment, zone)}", lit)

        return when {
            next != null && soon -> coming(next)
            current != null -> until(current, lit = true)
            next != null && next.firstDay(zone) == moment.atZone(zone).toLocalDate() -> coming(next)
            background != null -> until(background, lit = false)
            next != null -> coming(next)
            else -> null
        }
    }

    /** "in 25 min", "in 2 h 10 · 14:30" from an hour, "tomorrow 09:30", then the day: "Mon 09:30", "6 Jan 09:30". */
    private fun timeTo(begin: Instant, moment: Instant, zone: ZoneId): String {
        val minutes = minutesTo(begin, moment)
        val at = begin.atZone(zone)
        val today = moment.atZone(zone).toLocalDate()
        return when {
            minutes < 60 -> "in $minutes min"
            at.toLocalDate() == today -> "in ${length(minutes)} · ${clock(at.toLocalTime())}"
            at.toLocalDate() == today.plusDays(1) -> "tomorrow ${clock(at.toLocalTime())}"
            else -> "${dayOf(at.toLocalDate(), today)} ${clock(at.toLocalTime())}"
        }
    }

    /** "Mon" within the week; from seven days on its name is today's again: "6 Jan". */
    private fun dayOf(day: LocalDate, today: LocalDate): String = day.format(if (day < today.plusDays(7)) DAY else DATE)

    /** "10:30", with its day when that is neither today nor within the coming night. */
    private fun endOf(end: Instant, moment: Instant, zone: ZoneId): String {
        val at = end.atZone(zone)
        val today = moment.atZone(zone).toLocalDate()
        val near = at.toLocalDate() == today || ChronoUnit.HOURS.between(moment, end) < NIGHT_HOURS
        return if (near) clock(at.toLocalTime()) else "${dayOf(at.toLocalDate(), today)} ${clock(at.toLocalTime())}"
    }

    /**
     * The panel: today and tomorrow, each with its all-day events first. An event over two days shows on
     * both, with the time that day knows of it.
     */
    fun panel(events: List<CalendarEvent>, now: ZonedDateTime, hideTitles: Boolean): List<CalendarPanelDay> {
        val moment = now.toInstant().truncatedTo(ChronoUnit.MINUTES)
        val today = now.toLocalDate()
        return listOf(today, today.plusDays(1)).map { day ->
            val rows = events
                .filter { it.firstDay(now.zone) <= day && it.lastDay(now.zone) >= day }
                .sortedWith(compareBy<CalendarEvent> { !it.allDay }.thenBy { it.begin }.thenBy { it.over })
                .map { event ->
                    CalendarPanelRow(
                        time = timeOn(day, event, now.zone),
                        title = if (hideTitles) HIDDEN_TITLE else event.title,
                        calendar = if (hideTitles) "" else event.calendar,
                        event = event,
                        running = !event.allDay && event.begin <= moment && event.over > moment
                    )
                }
            val (over, left) = rows.partition { !it.event.allDay && it.event.over <= moment }
            CalendarPanelDay(day, rows = left, earlier = over)
        }
    }

    private fun timeOn(day: LocalDate, event: CalendarEvent, zone: ZoneId): String {
        val starts = event.firstDay(zone) == day
        val ends = event.lastDay(zone) == day
        val from = clock(event.begin.atZone(zone).toLocalTime())
        val to = clock(event.over.atZone(zone).toLocalTime())
        return when {
            event.allDay || (!starts && !ends) -> "All day"
            starts && ends && event.end <= event.begin -> from
            starts && ends -> "$from – $to"
            starts -> "from $from"
            else -> "until $to"
        }
    }

    /** "Wednesday 30 December", the panel's heading beside Today and Tomorrow. */
    fun date(day: LocalDate): String = day.format(LONG_DATE)

    /** At least 1: an event still to come is never "in 0 min". */
    private fun minutesTo(begin: Instant, moment: Instant): Long = ChronoUnit.MINUTES.between(moment, begin).coerceAtLeast(1)

    private fun length(minutes: Long): String =
        if (minutes % 60 == 0L) "${minutes / 60} h" else "${minutes / 60} h %02d".format(Locale.ROOT, minutes % 60)

    private fun clock(time: LocalTime): String = time.format(CLOCK)

    private const val NIGHT_HOURS = 12L
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
}
