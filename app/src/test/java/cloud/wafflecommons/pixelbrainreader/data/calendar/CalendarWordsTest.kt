package cloud.wafflecommons.pixelbrainreader.data.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** What the Calendar tile and its panel say (15.1's QT), minute by minute. 2026-12-30 is a Wednesday. */
class CalendarWordsTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 30)
    private var ids = 0L

    private fun at(time: String, day: LocalDate = today): ZonedDateTime = LocalDateTime.parse("${day}T$time").atZone(zone)

    private fun event(title: String, from: String, to: String, day: LocalDate = today, until: LocalDate = day, calendar: String = "Home") =
        CalendarEvent(++ids, title, calendar, at(from, day).toInstant(), at(to, until).toInstant(), allDay = false)

    private fun allDay(title: String, first: LocalDate = today, days: Long = 1) = CalendarEvent(
        ++ids, title, "Home", first.atStartOfDay(ZoneOffset.UTC).toInstant(), first.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant(), allDay = true
    )

    private fun said(events: List<CalendarEvent>, now: String, day: LocalDate = today, hide: Boolean = false): String? =
        CalendarWords.tile(events, at(now, day), hide)?.let { "${it.title} | ${it.line}" + if (it.lit) " *" else "" }

    @Test
    fun `the next event and the time left`() {
        val dentist = listOf(event("Dentist", "14:30", "15:00"))
        assertEquals("Dentist | in 25 min", said(dentist, "14:05"))
        assertEquals("the seconds don't make it 24", "Dentist | in 25 min", said(dentist, "14:05:40"))
        assertEquals("Dentist | in 59 min", said(dentist, "13:31"))
        assertEquals("Dentist | in 1 h · 14:30", said(dentist, "13:30"))
        assertEquals("Dentist | in 2 h 10 · 14:30", said(dentist, "12:20"))
        assertEquals("Dentist | in 5 h 05 · 14:30", said(dentist, "09:25"))
    }

    @Test
    fun `lit while it runs and just before`() {
        val dentist = listOf(event("Dentist", "14:30", "15:00"))
        assertEquals("Dentist | in 11 min", said(dentist, "14:19"))
        assertEquals("Dentist | in 10 min *", said(dentist, "14:20"))
        assertEquals("Dentist | in 1 min *", said(dentist, "14:29"))
        assertEquals("Dentist | until 15:00 *", said(dentist, "14:30"))
        assertEquals("Dentist | until 15:00 *", said(dentist, "14:59"))
        assertNull("over", said(dentist, "15:00"))
    }

    @Test
    fun `one about to start goes before the one that runs`() {
        val day = listOf(event("Planning", "10:00", "11:00"), event("Call", "11:00", "11:30"))
        assertEquals("Planning | until 11:00 *", said(day, "10:49"))
        assertEquals("Call | in 10 min *", said(day, "10:50"))
        assertEquals("Call | until 11:30 *", said(day, "11:00"))
    }

    @Test
    fun `of two at once, the last one started`() {
        val day = listOf(event("Planning", "10:00", "12:00"), event("Call", "10:30", "11:00"))
        assertEquals("Call | until 11:00 *", said(day, "10:45"))
        assertEquals("Planning | until 12:00 *", said(day, "11:15"))
    }

    @Test
    fun `a day on site is a background, the next event goes first`() {
        val day = listOf(event("On site", "09:00", "18:00"), event("Lunch", "12:30", "13:30"))
        assertEquals("On site | in 30 min", said(day, "08:30"))
        assertEquals("Lunch | in 2 h 30 · 12:30", said(day, "10:00"))
        assertEquals("Lunch | until 13:30 *", said(day, "13:00"))
        assertEquals("not lit: it lasts the day", "On site | until 18:00", said(day, "15:00"))
    }

    @Test
    fun `a day over gives tomorrow's first, then the first of the days ahead`() {
        val standup = event("Standup", "09:30", "09:45", today.plusDays(1))
        assertEquals("Standup | tomorrow 09:30", said(listOf(standup, event("Review", "11:00", "12:00", today.plusDays(1))), "19:00"))
        assertEquals("Trip | Sat 08:00", said(listOf(event("Trip", "08:00", "12:00", today.plusDays(3))), "19:00"))
        assertEquals("the last day a weekday names alone", "Trip | Tue 08:00", said(listOf(event("Trip", "08:00", "12:00", today.plusDays(6))), "19:00"))
        assertEquals("a week on, today's own name", "Trip | 6 Jan 08:00", said(listOf(event("Trip", "08:00", "12:00", today.plusDays(7))), "19:00"))
        assertEquals("across midnight, the time left", "Standup | in 20 min", said(listOf(event("Standup", "00:10", "00:30", today.plusDays(1))), "23:50"))
        assertNull("nothing ahead", said(emptyList(), "19:00"))
    }

    @Test
    fun `one that ends another day says which`() {
        val night = listOf(event("Night train", "22:00", "06:30", today, today.plusDays(1)))
        assertEquals("the coming morning is plain", "Night train | until 06:30", said(night, "23:00"))
        val trip = listOf(event("Trip", "08:00", "18:00", today, today.plusDays(2)))
        assertEquals("Trip | until Fri 18:00", said(trip, "12:00"))
        assertEquals("Trip | until 7 Jan 18:00", said(listOf(event("Trip", "08:00", "18:00", today, today.plusDays(8))), "12:00"))
    }

    @Test
    fun `an all-day event never takes the tile`() {
        assertNull(said(listOf(allDay("Birthday")), "12:00"))
        assertEquals("Dentist | in 30 min", said(listOf(allDay("Birthday"), event("Dentist", "12:30", "13:00")), "12:00"))
    }

    @Test
    fun `an event with no length lasts its minute`() {
        val pill = listOf(event("Bins out", "20:00", "20:00"))
        assertEquals("Bins out | in 5 min *", said(pill, "19:55"))
        assertEquals("Bins out | until 20:01 *", said(pill, "20:00"))
        assertNull(said(pill, "20:01"))
    }

    @Test
    fun `the locked phone and a shared screen get times, at no minute a title`() {
        val day = listOf(
            allDay("Secret holiday"), event("Secret site", "09:00", "18:00"), event("Secret call", "10:00", "10:30"),
            event("Secret lunch", "12:30", "13:30"), event("Secret standup", "09:30", "09:45", today.plusDays(1))
        )
        var minute = at("00:00")
        while (minute.toLocalDate() == today) {
            val look = CalendarWords.tile(day, minute, hideTitles = true)
            assertFalse("$minute: $look", look.toString().contains("Secret"))
            CalendarWords.panel(day, minute, hideTitles = true).flatMap { it.rows + it.earlier }.forEach {
                assertEquals("Event", it.title)
                assertEquals("its calendar's name can be an address", "", it.calendar)
            }
            minute = minute.plusMinutes(1)
        }
        assertEquals("Event | in 25 min", said(day, "12:05", hide = true))
        assertEquals("Busy | until 10:30 *", said(day, "10:05", hide = true))
        assertEquals("Event | tomorrow 09:30", said(day, "18:30", hide = true))
    }

    private fun panel(events: List<CalendarEvent>, now: String): List<List<String>> =
        CalendarWords.panel(events, at(now), hideTitles = false).map { day -> day.rows.map { "${it.time} ${it.title}" + if (it.running) " *" else "" } }

    @Test
    fun `the panel holds today's rest and tomorrow, all-day events first`() {
        val events = listOf(
            event("Standup", "09:30", "09:45"), event("Dentist", "14:30", "15:00"), allDay("Birthday"), event("Call", "12:00", "12:30"),
            event("Review", "11:00", "12:00", today.plusDays(1)), event("Later", "11:00", "12:00", today.plusDays(2))
        )
        assertEquals(
            listOf(listOf("All day Birthday", "12:00 – 12:30 Call *", "14:30 – 15:00 Dentist"), listOf("11:00 – 12:00 Review")),
            panel(events, "12:10")
        )
        assertEquals("what is over is folded, not lost", listOf("Standup"), CalendarWords.panel(events, at("12:10"), false)[0].earlier.map { it.title })
    }

    @Test
    fun `an event over several days shows on each, with that day's time`() {
        val trip = event("Trip", "18:00", "10:00", today.minusDays(1), today.plusDays(1))
        val night = event("Night train", "22:00", "06:30", today, today.plusDays(1))
        assertEquals(
            listOf(listOf("All day Trip *", "from 22:00 Night train"), listOf("until 10:00 Trip *", "until 06:30 Night train")),
            panel(listOf(trip, night), "12:00")
        )
        assertEquals(
            "one that ends at midnight isn't tomorrow's",
            listOf(listOf("20:00 – 00:00 Party"), emptyList<String>()),
            panel(listOf(event("Party", "20:00", "00:00", today, today.plusDays(1))), "12:00")
        )
    }

    @Test
    fun `an all-day event is on its own days wherever the phone is`() {
        val holiday = allDay("Holiday", today, days = 2)
        listOf("Europe/Paris", "America/Los_Angeles", "Pacific/Auckland", "UTC").forEach { name ->
            val there = ZoneId.of(name)
            fun on(day: LocalDate) = CalendarWords.panel(listOf(holiday), day.atTime(12, 0).atZone(there), false).map { it.rows.size }
            assertEquals(name, listOf(0, 1), on(today.minusDays(1)))
            assertEquals(name, listOf(1, 1), on(today))
            assertEquals(name, listOf(1, 0), on(today.plusDays(1)))
        }
    }

    @Test
    fun `the clock's change is counted as time, not as hours on the dial`() {
        // 2027-03-28, 02:00 becomes 03:00 in Paris: from 01:30, 04:00 is an hour and a half away.
        val spring = LocalDate.of(2027, 3, 28)
        assertEquals("Flight | in 1 h 30 · 04:00", said(listOf(event("Flight", "04:00", "05:00", spring)), "01:30", spring))
    }

    @Test
    fun `the panel's date`() {
        assertEquals("Wednesday 30 December", CalendarWords.date(today))
    }

    // --- the provider's rows ---

    private fun row(
        title: String?, begin: ZonedDateTime = at("10:00"), end: ZonedDateTime = at("11:00"),
        status: Int? = 1, answer: Int? = null, calendar: String? = "Home"
    ) = CalendarRow(++ids, title, calendar, begin.toInstant().toEpochMilli(), end.toInstant().toEpochMilli(), allDay = false, status = status, answer = answer)

    @Test
    fun `what is cancelled or declined isn't in the day`() {
        val rows = sequenceOf(row("Kept"), row("No status", status = null), row("Cancelled", status = 2), row("Declined", answer = 2), row("Accepted", answer = 1), row("Not answered", answer = 3))
        assertEquals(listOf("Kept", "No status", "Accepted", "Not answered"), CalendarRows.events(rows).map { it.title })
    }

    @Test
    fun `the same event in two calendars shows once`() {
        val rows = sequenceOf(row("Dinner", calendar = "Home"), row("Dinner", calendar = "Family"), row("Dinner", begin = at("10:30"), calendar = "Family"))
        val events = CalendarRows.events(rows)
        assertEquals(listOf("Home", "Family"), events.map { it.calendar })
        assertTrue(events[1].begin > events[0].begin)
    }

    @Test
    fun `a title takes one line, and says when there is none`() {
        val rows = sequenceOf(row(null), row("  "), row("Two\r\nlines\tand a tab "))
        assertEquals(listOf("No title", "Two lines and a tab"), CalendarRows.events(rows).map { it.title })
    }
}
