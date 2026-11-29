package cloud.wafflecommons.pixelbrainreader.ui.mood

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The Mood tab's calendar, pure (MD8, default 13): ISO weeks, Monday first; the week strip's pages,
 * a month's cells, the year's rows, and the labels. Page 0 is the week of [start], the last page
 * this week.
 */
object MoodCalendarMath {

    /** Month cells: six rows of seven, Monday first. */
    private const val MONTH_CELLS = 42

    /**
     * The calendar's first day: the 1st of the first logged day's month (null: today's month's 1st).
     * The strip, the month and the year never go before it, so every day the month can pick has its
     * week.
     */
    fun start(first: LocalDate?, today: LocalDate): LocalDate {
        val base = if (first == null || first.isAfter(today)) today else first
        return base.withDayOfMonth(1)
    }

    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** ISO weeks from weekStart(start) to today's, at least 1: a Monday adds a page. */
    fun weekCount(first: LocalDate?, today: LocalDate): Int =
        (ChronoUnit.WEEKS.between(weekStart(start(first, today)), weekStart(today)) + 1).toInt().coerceAtLeast(1)

    /** The strip's page holding [date], coerced to 0..weekCount−1. */
    fun pageOf(date: LocalDate, first: LocalDate?, today: LocalDate): Int {
        val weeks = ChronoUnit.WEEKS.between(weekStart(start(first, today)), weekStart(date))
        return weeks.coerceIn(0L, (weekCount(first, today) - 1).toLong()).toInt()
    }

    /** The Monday of [page] (coerced to the strip's pages). */
    fun mondayOf(page: Int, first: LocalDate?, today: LocalDate): LocalDate =
        weekStart(start(first, today)).plusWeeks(page.coerceIn(0, weekCount(first, today) - 1).toLong())

    /** The same weekday as [current] in [page]'s week, clamped to [start, today]. */
    fun sameWeekday(page: Int, current: LocalDate, first: LocalDate?, today: LocalDate): LocalDate {
        val candidate = mondayOf(page, first, today).plusDays((current.dayOfWeek.value - 1).toLong())
        val earliest = start(first, today)
        return when {
            candidate.isAfter(today) -> today
            candidate.isBefore(earliest) -> earliest
            else -> candidate
        }
    }

    /** 42 cells, Monday first, null padding before the 1st and after the month's last day. */
    fun monthCells(month: YearMonth): List<LocalDate?> {
        val lead = month.atDay(1).dayOfWeek.value - 1
        return List(MONTH_CELLS) { index ->
            val day = index - lead + 1
            if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
        }
    }

    /** 12 rows of each month's days. */
    fun yearRows(year: Int): List<List<LocalDate>> = (1..12).map { monthValue ->
        val month = YearMonth.of(year, monthValue)
        (1..month.lengthOfMonth()).map { month.atDay(it) }
    }

    /**
     * "This week · 9–15 November", "30 November – 6 December"; the year when the week isn't in
     * [today]'s, and on both ends when it spans two.
     */
    fun weekLabel(monday: LocalDate, today: LocalDate): String {
        val sunday = monday.plusDays(6)
        val locale = Locale.getDefault()
        fun month(date: LocalDate): String = date.month.getDisplayName(TextStyle.FULL, locale)
        val range = when {
            monday.year != sunday.year ->
                "${monday.dayOfMonth} ${month(monday)} ${monday.year} – ${sunday.dayOfMonth} ${month(sunday)} ${sunday.year}"
            monday.month == sunday.month -> {
                val days = "${monday.dayOfMonth}–${sunday.dayOfMonth} ${month(sunday)}"
                if (sunday.year != today.year) "$days ${sunday.year}" else days
            }
            else -> {
                val days = "${monday.dayOfMonth} ${month(monday)} – ${sunday.dayOfMonth} ${month(sunday)}"
                if (sunday.year != today.year) "$days ${sunday.year}" else days
            }
        }
        return if (monday == weekStart(today)) "This week · $range" else range
    }

    /** Not after today and not before [start]. */
    fun canPick(date: LocalDate, first: LocalDate?, today: LocalDate): Boolean =
        !date.isAfter(today) && !date.isBefore(start(first, today))

    /** The months curve's axis: whole scores around [values], at least 1 apart, inside 1..5. */
    fun axisFor(values: List<Double>): ClosedFloatingPointRange<Double> {
        val finite = values.filter { it.isFinite() }
        if (finite.isEmpty()) return 1.0..5.0
        var low = floor(finite.min()).coerceIn(1.0, 5.0)
        var high = ceil(finite.max()).coerceIn(1.0, 5.0)
        if (high - low < 1.0) {
            if (high < 5.0) high = low + 1.0 else low = high - 1.0
        }
        return low..high
    }
}
