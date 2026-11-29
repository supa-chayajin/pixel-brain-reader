package cloud.wafflecommons.pixelbrainreader.ui.mood

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** The Mood tab's calendar math (13.5, MD8, default 13). */
class MoodCalendarMathTest {

    private lateinit var savedLocale: Locale

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @After
    fun tearDown() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun `weeks start on Monday and page 0 is the week of the first logged day's month's 1st`() {
        val first = LocalDate.of(2026, 10, 14) // a Wednesday
        val today = LocalDate.of(2026, 11, 25) // a Wednesday

        // The calendar starts on the 1st of the first logged month, a Thursday; its week starts on Monday 28 September.
        assertEquals(LocalDate.of(2026, 10, 1), MoodCalendarMath.start(first, today))
        assertEquals(LocalDate.of(2026, 9, 28), MoodCalendarMath.weekStart(LocalDate.of(2026, 10, 1)))
        assertEquals(DayOfWeek.MONDAY, MoodCalendarMath.mondayOf(0, first, today).dayOfWeek)
        assertEquals(LocalDate.of(2026, 9, 28), MoodCalendarMath.mondayOf(0, first, today))
        assertEquals(0, MoodCalendarMath.pageOf(LocalDate.of(2026, 10, 1), first, today))
        // This week is the last page: 28 September to 23 November is 8 weeks on.
        assertEquals(9, MoodCalendarMath.weekCount(first, today))
        assertEquals(8, MoodCalendarMath.pageOf(today, first, today))
        // No check-in yet: today's month alone.
        assertEquals(LocalDate.of(2026, 11, 1), MoodCalendarMath.start(null, today))
    }

    @Test
    fun `a day of the first logged month before the first logged week has its page`() {
        val first = LocalDate.of(2026, 10, 21)
        val today = LocalDate.of(2026, 11, 25)

        val early = LocalDate.of(2026, 10, 2) // before the first logged week, in the first logged month
        assertTrue(MoodCalendarMath.canPick(early, first, today))
        assertEquals(0, MoodCalendarMath.pageOf(early, first, today))
        assertEquals(MoodCalendarMath.weekStart(early), MoodCalendarMath.mondayOf(MoodCalendarMath.pageOf(early, first, today), first, today))
    }

    @Test
    fun `a Monday adds a page`() {
        val first = LocalDate.of(2026, 11, 3)
        val sunday = LocalDate.of(2026, 11, 29)
        val monday = LocalDate.of(2026, 11, 30)

        assertEquals(MoodCalendarMath.weekCount(first, sunday) + 1, MoodCalendarMath.weekCount(first, monday))
        assertEquals(MoodCalendarMath.pageOf(sunday, first, sunday) + 1, MoodCalendarMath.pageOf(monday, first, monday))
    }

    @Test
    fun `the weeks page across the 53rd ISO week of 2026 without a gap`() {
        val first = LocalDate.of(2026, 12, 2)
        val today = LocalDate.of(2027, 1, 20)
        // 2026 has 53 ISO weeks: Monday 28 December 2026 is week 53, Monday 4 January 2027 week 1.
        val mondays = (0 until MoodCalendarMath.weekCount(first, today)).map { MoodCalendarMath.mondayOf(it, first, today) }

        assertTrue(LocalDate.of(2026, 12, 28) in mondays)
        assertTrue(LocalDate.of(2027, 1, 4) in mondays)
        mondays.zipWithNext().forEach { (a, b) -> assertEquals(a.plusWeeks(1), b) }
        assertEquals(
            MoodCalendarMath.pageOf(LocalDate.of(2026, 12, 31), first, today) + 1,
            MoodCalendarMath.pageOf(LocalDate.of(2027, 1, 4), first, today)
        )
        assertEquals("28 December 2026 – 3 January 2027", MoodCalendarMath.weekLabel(LocalDate.of(2026, 12, 28), today))
    }

    @Test
    fun `the same weekday is kept and clamped to today`() {
        val first = LocalDate.of(2026, 10, 14)
        val today = LocalDate.of(2026, 11, 25) // a Wednesday
        val lastPage = MoodCalendarMath.pageOf(today, first, today)

        // Wednesday 25 → the week before: Wednesday 18.
        assertEquals(LocalDate.of(2026, 11, 18), MoodCalendarMath.sameWeekday(lastPage - 1, today, first, today))
        // Sunday 22 → this week: Sunday 29 hasn't come yet, so today.
        assertEquals(today, MoodCalendarMath.sameWeekday(lastPage, LocalDate.of(2026, 11, 22), first, today))
        // Monday 5 October → page 0: Monday 28 September is before the calendar starts, so its 1st.
        assertEquals(LocalDate.of(2026, 10, 1), MoodCalendarMath.sameWeekday(0, LocalDate.of(2026, 10, 5), first, today))
        assertEquals("This week · 23–29 November", MoodCalendarMath.weekLabel(LocalDate.of(2026, 11, 23), today))
        assertEquals("26 October – 1 November", MoodCalendarMath.weekLabel(LocalDate.of(2026, 10, 26), today))
    }

    @Test
    fun `a month is six rows Monday first`() {
        // November 2026 starts on a Sunday.
        val cells = MoodCalendarMath.monthCells(YearMonth.of(2026, 11))

        assertEquals(42, cells.size)
        assertEquals(6, cells.chunked(7).size)
        (0 until 6).forEach { assertNull(cells[it]) }
        assertEquals(LocalDate.of(2026, 11, 1), cells[6])
        assertEquals(DayOfWeek.MONDAY, cells[7]?.dayOfWeek)
        assertEquals(LocalDate.of(2026, 11, 30), cells[35])
        assertEquals(30, cells.count { it != null })
    }

    @Test
    fun `the year is twelve rows of each month's days`() {
        val rows = MoodCalendarMath.yearRows(2028)

        assertEquals(12, rows.size)
        assertEquals(31, rows[0].size)
        assertEquals(29, rows[1].size) // 2028 is a leap year
        assertEquals(30, rows[10].size)
        assertEquals(LocalDate.of(2028, 12, 31), rows[11].last())
    }

    @Test
    fun `a future day can't be picked`() {
        val first = LocalDate.of(2026, 10, 14)
        val today = LocalDate.of(2026, 11, 25)

        assertTrue(MoodCalendarMath.canPick(today, first, today))
        assertFalse(MoodCalendarMath.canPick(today.plusDays(1), first, today))
        assertFalse(MoodCalendarMath.canPick(LocalDate.of(2026, 9, 30), first, today))
    }

    @Test
    fun `the axis is whole scores around the values`() {
        assertEquals(3.0..5.0, MoodCalendarMath.axisFor(listOf(3.4, 4.6)))
        assertEquals(3.0..4.0, MoodCalendarMath.axisFor(listOf(3.0, 3.0)))
        assertEquals(4.0..5.0, MoodCalendarMath.axisFor(listOf(5.0)))
        assertEquals(1.0..2.0, MoodCalendarMath.axisFor(listOf(1.0)))
        assertEquals(1.0..5.0, MoodCalendarMath.axisFor(emptyList()))
        assertEquals(2.0..3.0, MoodCalendarMath.axisFor(listOf(2.2, 2.8, Double.NaN)))
    }
}
