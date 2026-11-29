package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Each day first, and the day against its usual (13.5, MD6, MD16, default 14). */
class MoodDaysTest {

    private val book = MoodTagBook(listOf(MoodTag("Baking", category = "activities")), mapOf("Bakery" to "Baking"))

    private fun row(date: String, time: String, score: Int, vararg tags: String, position: Int = 0) =
        MoodEntity(0L, date, time, score, "", tags.joinToString(MoodRows.TAG_SEPARATOR.toString()), null, "#$position", null, position)

    @Test
    fun `each day is averaged first`() {
        val rows = listOf(
            row("2026-11-28", "08:00", 5),
            row("2026-11-28", "12:30", 5, "Bakery", position = 1),
            row("2026-11-28", "20:00", 2, position = 2),
            row("2026-11-29", "09:00", 3),
            row("not a date", "09:00", 1)
        )
        val days = MoodDays.of(rows, book)
        assertEquals(listOf(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 29)), days.keys.toList())
        val saturday = days.getValue(LocalDate.of(2026, 11, 28))
        assertEquals(4.0, saturday.average, 1e-9)
        assertEquals(3, saturday.count)
        // A check-in's minute of the day, and its tags through the mapping.
        assertEquals(CheckInPoint(12 * 60 + 30, 5, setOf("Baking")), saturday.checkIns[1])
        val averages = MoodDays.averages(rows)
        assertEquals(mapOf(LocalDate.of(2026, 11, 28) to 4.0, LocalDate.of(2026, 11, 29) to 3.0), averages)
        // Both days weigh the same: 3.5, not the 3.75 of the four check-ins.
        assertEquals(3.5, MoodDays.meanOfDays(averages, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))!!, 1e-9)
    }

    @Test
    fun `a day held a low check-in when a score is 1 or 2`() {
        val days = MoodDays.of(
            listOf(
                row("2026-11-27", "08:00", 5),
                row("2026-11-27", "21:00", 2, position = 1),
                row("2026-11-28", "08:00", 1),
                row("2026-11-29", "08:00", 3),
                row("2026-11-29", "18:00", 4, position = 1)
            )
        )
        assertTrue(days.getValue(LocalDate.of(2026, 11, 27)).hadLow)
        assertTrue(days.getValue(LocalDate.of(2026, 11, 28)).hadLow)
        assertFalse(days.getValue(LocalDate.of(2026, 11, 29)).hadLow)
    }

    @Test
    fun `better over a rank of 80 percent, lower under 20 percent among the 90 days before, usual between`() {
        val day = LocalDate.of(2026, 11, 29)
        // Twenty distinct days before it, 2.0 to 3.9, and one 91 days before, outside its baseline.
        val before = (1L..20L).associate { day.minusDays(it) to 1.9 + it / 10.0 } + (day.minusDays(91) to 1.0)
        assertEquals(DayBand.BETTER, MoodBands.of(before + (day to 4.5))[day])
        assertEquals(DayBand.LOWER, MoodBands.of(before + (day to 1.5))[day])
        assertEquals(DayBand.USUAL, MoodBands.of(before + (day to 2.95))[day])
        // The edges: a rank of exactly 0.2 or 0.8 is still usual.
        val five = listOf(1.0, 2.0, 3.0, 4.0, 5.0).let { values -> List(4) { values }.flatten() }
        assertEquals(0.2, MoodBands.rank(1.5, five), 1e-9)
        assertEquals(DayBand.USUAL, MoodBands.bandOf(1.5, five))
        assertEquals(0.8, MoodBands.rank(4.5, five), 1e-9)
        assertEquals(DayBand.USUAL, MoodBands.bandOf(4.5, five))
        assertEquals(DayBand.LOWER, MoodBands.bandOf(1.0, five))
        assertEquals(DayBand.BETTER, MoodBands.bandOf(5.0, five))
    }

    @Test
    fun `whole-score days at 30, 40 and 30 percent mark the 3s lower and the 5s better`() {
        val baseline = List(30) { 3.0 } + List(40) { 4.0 } + List(30) { 5.0 }
        assertEquals(0.15, MoodBands.rank(3.0, baseline), 1e-9)
        assertEquals(0.5, MoodBands.rank(4.0, baseline), 1e-9)
        assertEquals(0.85, MoodBands.rank(5.0, baseline), 1e-9)
        assertEquals(DayBand.LOWER, MoodBands.bandOf(3.0, baseline))
        assertEquals(DayBand.USUAL, MoodBands.bandOf(4.0, baseline))
        assertEquals(DayBand.BETTER, MoodBands.bandOf(5.0, baseline))
    }

    @Test
    fun `a baseline of one repeated value marks every day usual`() {
        val baseline = List(30) { 4.0 }
        assertEquals(0.5, MoodBands.rank(4.0, baseline), 1e-9)
        // The same mean computed another way still counts as equal.
        assertEquals(DayBand.USUAL, MoodBands.bandOf(listOf(3, 4, 5).average() + 1e-12, baseline))
        val start = LocalDate.of(2026, 10, 1)
        val bands = MoodBands.of((0L until 40L).associate { start.plusDays(it) to 4.0 })
        assertEquals(DayBand.UNKNOWN, bands[start])
        assertTrue(bands.filterKeys { !it.isBefore(start.plusDays(14)) }.values.all { it == DayBand.USUAL })
    }

    @Test
    fun `distinct averages put about one day in five in each outer band`() {
        val random = java.util.Random(2026)
        val start = LocalDate.of(2025, 1, 1)
        val averages = (0L until 500L).associate { start.plusDays(it) to 1.0 + 4.0 * random.nextDouble() }
        val bands = MoodBands.of(averages).filterKeys { !it.isBefore(start.plusDays(MoodBands.BASELINE_DAYS)) }
        val lower = bands.values.count { it == DayBand.LOWER }.toDouble() / bands.size
        val better = bands.values.count { it == DayBand.BETTER }.toDouble() / bands.size
        assertTrue("lower: $lower", lower in 0.15..0.25)
        assertTrue("better: $better", better in 0.15..0.25)
    }

    @Test
    fun `a day's rank counts half of the days equal to it`() {
        assertEquals(0.375, MoodBands.rank(3.0, listOf(2.0, 3.0, 4.0, 4.0)), 1e-9)
        assertEquals(0.5, MoodBands.rank(3.0, listOf(2.0, 3.0, 3.0, 4.0)), 1e-9)
        assertEquals(0.0, MoodBands.rank(1.0, listOf(2.0, 3.0)), 1e-9)
        assertEquals(1.0, MoodBands.rank(5.0, listOf(2.0, 3.0)), 1e-9)
    }

    @Test
    fun `under 14 days before there is no band`() {
        val day = LocalDate.of(2026, 11, 29)
        val thirteen = (1L..13L).associate { day.minusDays(it) to 3.0 + it % 3 }
        assertEquals(DayBand.UNKNOWN, MoodBands.of(thirteen + (day to 5.0))[day])
        // A 14th day 91 days before is outside the baseline; 90 days before, inside.
        assertEquals(DayBand.UNKNOWN, MoodBands.of(thirteen + (day.minusDays(91) to 3.0) + (day to 5.0))[day])
        assertEquals(DayBand.BETTER, MoodBands.of(thirteen + (day.minusDays(90) to 3.0) + (day to 5.0))[day])
        assertEquals(DayBand.UNKNOWN, MoodBands.bandOf(5.0, List(13) { 3.0 }))
    }

    @Test
    fun `meanOfDays takes each day once`() {
        val averages = mapOf(
            LocalDate.of(2026, 11, 1) to 2.0,
            LocalDate.of(2026, 11, 2) to 4.0,
            LocalDate.of(2026, 11, 30) to 5.0
        )
        assertEquals(3.0, MoodDays.meanOfDays(averages, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2))!!, 1e-9)
        assertEquals(11.0 / 3, MoodDays.meanOfDays(averages, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))!!, 1e-9)
        assertNull(MoodDays.meanOfDays(averages, LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 29)))
    }
}
