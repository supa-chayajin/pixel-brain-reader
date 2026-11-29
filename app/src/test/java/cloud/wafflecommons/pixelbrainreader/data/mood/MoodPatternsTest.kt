package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.experiments.Experiments
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.IsoFields

/** "What moves my mood" as pure code (13.5, MD10–MD12): made-up days, never the owner's. */
class MoodPatternsTest {

    /** A Sunday. */
    private val today = LocalDate.of(2026, 11, 29)
    private val window = MoodPatterns.window(today, 6)
    private val from = window.start
    private val to = window.endInclusive

    private val book = MoodTagBook(
        listOf(
            MoodTag("Baking", "cake", "activities"),
            MoodTag("Choir"),
            MoodTag("Cousins", "groups", "people"),
            MoodTag("Library", null, "places"),
            MoodTag("Seaside", "beach_access", "places")
        ),
        mapOf("Bakery" to "Baking", "Old library" to "Library")
    )

    private val clear = setOf(Verdict.HIGHER, Verdict.A_LITTLE_HIGHER, Verdict.A_LITTLE_LOWER, Verdict.LOWER)

    private fun point(hour: Int, score: Int, vararg tags: String) = CheckInPoint(hour * 60, score, tags.toSet())

    private fun day(date: LocalDate, vararg points: CheckInPoint) = MoodDay(date, points.toList())

    private fun daysOf(days: List<MoodDay>): Map<LocalDate, MoodDay> = days.associateBy { it.date }

    private fun daysOf(vararg days: MoodDay): Map<LocalDate, MoodDay> = days.associateBy { it.date }

    /** [count] days spread evenly over the 6-month window, from yesterday back, so both halves hold some. */
    private fun spreadDays(count: Int): List<LocalDate> {
        val step = 183L / count
        return (0 until count).map { to.minusDays(it * step) }
    }

    private fun Pair<Double, Double>.leavesOutZero(): Boolean = first > 0 || second < 0

    // --- The window ---

    @Test
    fun `the window ends yesterday and spans 3, 6 or 12 months`() {
        assertEquals(LocalDate.of(2026, 8, 29), MoodPatterns.window(today, 3).start)
        assertEquals(LocalDate.of(2026, 11, 28), MoodPatterns.window(today, 3).endInclusive)
        assertEquals(LocalDate.of(2026, 5, 29), MoodPatterns.window(today, 6).start)
        assertEquals(LocalDate.of(2025, 11, 29), MoodPatterns.window(today, 12).start)
        val result = MoodPatterns.of(emptyMap(), book, today, 12)
        assertEquals(LocalDate.of(2025, 11, 29), result.from)
        assertEquals(LocalDate.of(2026, 11, 28), result.to)
        assertEquals(listOf(3, 6, 12), MoodPatterns.WINDOWS)
    }

    @Test
    fun `an unknown window reads as 6 months`() {
        assertEquals(6, MoodPatterns.windowMonths(null))
        assertEquals(6, MoodPatterns.windowMonths(4))
        assertEquals(6, MoodPatterns.windowMonths(0))
        assertEquals(3, MoodPatterns.windowMonths(3))
        assertEquals(12, MoodPatterns.windowMonths(12))
        assertEquals(MoodPatterns.window(today, 6).start, MoodPatterns.of(emptyMap(), book, today, 5).from)
    }

    // --- Through the day ---

    @Test
    fun `a part of the day is compared with the rest of the same day`() {
        val days = spreadDays(20).mapIndexed { i, date ->
            day(date, point(8, if (i % 2 == 0) 5 else 4), point(19, if (i % 3 == 0) 3 else 2))
        }
        val parts = MoodPatterns.partsOfDay(daysOf(days), from, to)
        assertEquals(listOf(DayPart.NIGHT, DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING), parts.map { it.part })
        val byPart = parts.associate { it.part to it.comparison }
        val morning = byPart.getValue(DayPart.MORNING)
        val expected = days.map { (it.checkIns[0].score - it.checkIns[1].score).toDouble() }.average()
        assertEquals(20, morning.n)
        assertNull(morning.nOther)
        assertEquals(expected, morning.difference!!, 1e-9)
        assertTrue(morning.low!! > 0)
        assertEquals(Halves.SAME, morning.halves)
        assertEquals(Verdict.HIGHER, morning.verdict)
        // The evening is the same days the other way round.
        val evening = byPart.getValue(DayPart.EVENING)
        assertEquals(-expected, evening.difference!!, 1e-9)
        assertEquals(Verdict.LOWER, evening.verdict)
        // No check-in at night or in the afternoon: no pair.
        assertEquals(0, byPart.getValue(DayPart.NIGHT).n)
        assertEquals(Verdict.NOT_ENOUGH, byPart.getValue(DayPart.AFTERNOON).verdict)
    }

    @Test
    fun `a day without the part or without the rest is no pair`() {
        val onlyMornings = spreadDays(20).map { day(it, point(7, 4), point(10, 5)) }
        val parts = MoodPatterns.partsOfDay(daysOf(onlyMornings), from, to).associate { it.part to it.comparison }
        assertEquals(0, parts.getValue(DayPart.MORNING).n)
        assertEquals(0, parts.getValue(DayPart.EVENING).n)
        // Fourteen days with both, six with the morning alone: fourteen pairs. Today is never in the window.
        val mixed = spreadDays(20).mapIndexed { i, date -> if (i < 14) day(date, point(8, 5), point(20, 3)) else day(date, point(8, 4)) } +
            day(today, point(8, 5), point(20, 1))
        val morning = MoodPatterns.partsOfDay(daysOf(mixed), from, to).first { it.part == DayPart.MORNING }.comparison
        assertEquals(14, morning.n)
    }

    @Test
    fun `fewer than 14 paired days is not enough days yet`() {
        val days = spreadDays(13).map { day(it, point(8, 5), point(20, 3)) }
        val morning = MoodPatterns.partsOfDay(daysOf(days), from, to).first { it.part == DayPart.MORNING }.comparison
        assertEquals(13, morning.n)
        assertNull(morning.difference)
        assertNull(morning.low)
        assertEquals(Verdict.NOT_ENOUGH, morning.verdict)
        assertEquals("Not enough days yet", MoodPatterns.words(morning))
    }

    // --- The verdict ---

    @Test
    fun `an interval holding zero reads can't tell`() {
        val holding = Comparison(n = 20, nOther = 20, difference = 0.1, low = -0.2, high = 0.4)
        assertEquals(Verdict.CANT_TELL, holding.verdict)
        assertEquals("Can't tell", MoodPatterns.words(holding))
        assertEquals(Verdict.CANT_TELL, Comparison(20, 20, 0.4, 0.0, 0.8).verdict)
        // No interval could be drawn.
        assertEquals(Verdict.CANT_TELL, Comparison(20, 20, 0.4, null, null).verdict)
        // The week's exact check: a clear interval still needs p under 0.05.
        assertEquals(Verdict.CANT_TELL, Comparison(4, 4, 0.8, 0.2, 1.4, exactP = 0.05).verdict)
        assertEquals("Can't tell", MoodPatterns.words(Comparison(4, 4, 0.8, 0.2, 1.4, exactP = 0.05)))
        assertEquals(Verdict.HIGHER, Comparison(4, 4, 0.8, 0.2, 1.4, exactP = 0.03).verdict)
        // The same days on both sides: the interval holds zero.
        val same = (0 until 20).map { 3.0 + it % 3 }
        val bounds = MoodPatterns.interval(same, same.reversed(), 3L)!!
        assertFalse(bounds.leavesOutZero())
    }

    @Test
    fun `a small clear difference reads a little higher, a large one higher`() {
        val little = Comparison(20, 20, 0.2, 0.05, 0.35)
        assertEquals(Verdict.A_LITTLE_HIGHER, little.verdict)
        assertEquals("A little higher", MoodPatterns.words(little))
        // 0.3 itself is no longer "a little".
        assertEquals(Verdict.HIGHER, Comparison(20, 20, 0.3, 0.1, 0.5).verdict)
        assertEquals("Higher", MoodPatterns.words(Comparison(20, 20, 0.8, 0.4, 1.2, halves = Halves.SAME)))
        assertEquals(Verdict.A_LITTLE_LOWER, Comparison(20, 20, -0.29, -0.5, -0.1).verdict)
        assertEquals("A little lower", MoodPatterns.words(Comparison(20, 20, -0.29, -0.5, -0.1)))
        assertEquals(Verdict.LOWER, Comparison(20, 20, -0.8, -1.2, -0.4).verdict)
        assertEquals("Lower", MoodPatterns.words(Comparison(20, 20, -0.8, -1.2, -0.4)))
    }

    // --- The intervals ---

    @Test
    fun `the same days and window give the same interval`() {
        val random = java.util.Random(7)
        val a = List(20) { 3.0 + random.nextGaussian() * 0.5 }
        val b = List(20) { 3.4 + random.nextGaussian() * 0.5 }
        assertEquals(MoodPatterns.interval(a, b, 11L), MoodPatterns.interval(a, b, 11L))
        // A day in each month the window touches, so every month has an average.
        val days = daysOf(
            spreadDays(40).mapIndexed { i, date ->
                day(date, point(8, 3 + i % 3, "Baking"), point(20, 2 + i % 4, if (i % 2 == 0) "Library" else "Seaside"))
            } + day(LocalDate.of(2026, 5, 30), point(9, 4))
        )
        assertEquals(MoodPatterns.of(days, book, today, 6), MoodPatterns.of(days, book, today, 6))
    }

    @Test
    fun `the interval holds the difference and widens with fewer days`() {
        val random = java.util.Random(11)
        val a = List(40) { 3.2 + random.nextGaussian() * 0.6 }
        val b = List(40) { 3.8 + random.nextGaussian() * 0.6 }
        val (low, high) = MoodPatterns.interval(a, b, 5L)!!
        val difference = b.average() - a.average()
        assertTrue("$low < $difference < $high", low < difference && difference < high)
        val (fewLow, fewHigh) = MoodPatterns.interval(a.take(8), b.take(8), 5L)!!
        val fewDifference = b.take(8).average() - a.take(8).average()
        assertTrue(fewLow < fewDifference && fewDifference < fewHigh)
        assertTrue(fewHigh - fewLow > high - low)
        // The paired form too.
        val x = List(30) { 0.5 + random.nextGaussian() * 0.8 }
        val (pairedLow, pairedHigh) = MoodPatterns.pairedInterval(x, 5L)!!
        assertTrue(pairedLow < x.average() && x.average() < pairedHigh)
        val (fewPairedLow, fewPairedHigh) = MoodPatterns.pairedInterval(x.take(6), 5L)!!
        assertTrue(fewPairedHigh - fewPairedLow > pairedHigh - pairedLow)
    }

    @Test
    fun `no spread on either side gives the difference itself`() {
        assertEquals(1.0 to 1.0, MoodPatterns.interval(listOf(3.0, 3.0, 3.0), listOf(4.0, 4.0, 4.0), 1L))
        assertEquals(Verdict.HIGHER, Comparison(3, 3, 1.0, 1.0, 1.0).verdict)
        assertEquals(0.5 to 0.5, MoodPatterns.pairedInterval(listOf(0.5, 0.5), 1L))
        // A side of fewer than two values gives no interval.
        assertNull(MoodPatterns.interval(listOf(3.0), listOf(4.0, 5.0), 1L))
        assertNull(MoodPatterns.pairedInterval(listOf(0.5), 1L))
    }

    @Test
    fun `with no real difference, at most 7 in 100 intervals leave out zero`() {
        val values = java.util.Random(2026)
        fun madeUp() = values.nextGaussian() * 0.6 + 3.6
        var clearAt4 = 0
        var clearAt14 = 0
        var clearPaired = 0
        repeat(RUNS) { run ->
            val a = List(4) { madeUp() }
            val b = List(4) { madeUp() }
            if (MoodPatterns.interval(a, b, Experiments.seedOf("null:4:$run"))?.leavesOutZero() == true) clearAt4++
        }
        repeat(RUNS) { run ->
            val a = List(14) { madeUp() }
            val b = List(14) { madeUp() }
            if (MoodPatterns.interval(a, b, Experiments.seedOf("null:14:$run"))?.leavesOutZero() == true) clearAt14++
        }
        repeat(RUNS) { run ->
            // A part against the rest of the same day: two made-up scores of one day, no real difference.
            val x = List(14) { madeUp() - madeUp() }
            if (MoodPatterns.pairedInterval(x, Experiments.seedOf("null:paired14:$run"))?.leavesOutZero() == true) clearPaired++
        }
        assertTrue("4 a side: $clearAt4 of $RUNS", clearAt4 <= MAX_CLEAR)
        assertTrue("14 a side: $clearAt14 of $RUNS", clearAt14 <= MAX_CLEAR)
        assertTrue("14 paired: $clearPaired of $RUNS", clearPaired <= MAX_CLEAR)
    }

    @Test
    fun `the week's verdict on whole-score days stays clear at most 7 in 100 times with no real difference`() {
        val random = java.util.Random(2027)
        val weights = listOf(2 to 0.15, 3 to 0.35, 4 to 0.35, 5 to 0.15)
        fun score(): Double {
            var left = random.nextDouble()
            weights.forEach { (value, weight) ->
                if (left < weight) return value.toDouble()
                left -= weight
            }
            return 5.0
        }
        var clearWeeks = 0
        repeat(RUNS) { run ->
            val lastWeek = List(4) { score() }
            val thisWeek = List(4) { score() }
            val comparison = MoodPatterns.weekComparison(lastWeek, thisWeek, Experiments.seedOf("null:week:$run"))!!
            if (comparison.verdict in clear) clearWeeks++
        }
        assertTrue("clear weeks: $clearWeeks of $RUNS", clearWeeks <= MAX_CLEAR)
    }

    @Test
    fun `the exact check counts every split`() {
        assertEquals(2.0 / 6, MoodPatterns.exactP(listOf(1.0, 2.0), listOf(3.0, 4.0)), 1e-12)
        assertEquals(1.0, MoodPatterns.exactP(listOf(3.0, 3.0), listOf(3.0, 3.0)), 1e-12)
        // Four days a side at their furthest apart: the two extreme splits of 70.
        assertEquals(2.0 / 70, MoodPatterns.exactP(listOf(2.0, 2.0, 2.0, 2.0), listOf(5.0, 5.0, 5.0, 5.0)), 1e-12)
    }

    // --- The halves ---

    @Test
    fun `a clear difference the two halves of the window don't share reads can't tell`() {
        val half = from.plusDays(91)
        // First half: a day with Baking reads 5 against 3. Second half: 3 against 3.5 (a 3 and a 4).
        val first = (0L until 30L).map { i ->
            if (i < 15) day(from.plusDays(i), point(9, 5, "Baking")) else day(from.plusDays(i), point(9, 3))
        }
        val second = (0L until 30L).map { i ->
            val date = half.plusDays(1 + i)
            if (i < 15) day(date, point(9, 3, "Baking")) else day(date, point(9, 3), point(18, 4))
        }
        val baking = MoodPatterns.tags(daysOf(first + second), book, from, to).compared.single()
        assertEquals(0.75, baking.comparison.difference!!, 1e-9)
        assertTrue("the interval alone reads clear", baking.comparison.low!! > 0)
        assertEquals(Halves.OPPOSITE, baking.comparison.halves)
        assertEquals(Verdict.CANT_TELL, baking.comparison.verdict)
        assertEquals("Can't tell: the two halves of the window disagree", MoodPatterns.words(baking.comparison))
        assertEquals(Halves.OPPOSITE, MoodPatterns.halves(2.0, -0.5, 0.75))
        assertEquals(Halves.SAME, MoodPatterns.halves(0.5, 1.0, 0.75))
        assertEquals(Halves.OPPOSITE, MoodPatterns.halves(0.0, 1.0, 0.75))
    }

    @Test
    fun `a tag seen in one half of the window only reads can't tell`() {
        val half = from.plusDays(91)
        val first = (0L until 30L).map { i ->
            if (i < 15) day(from.plusDays(i), point(9, 5, "Seaside")) else day(from.plusDays(i), point(9, 3 + (i % 2).toInt()))
        }
        val second = (0L until 15L).map { i -> day(half.plusDays(1 + i), point(9, 3 + (i % 2).toInt())) }
        val seaside = MoodPatterns.tags(daysOf(first + second), book, from, to).compared.single()
        assertEquals(15, seaside.comparison.n)
        assertEquals(30, seaside.comparison.nOther)
        assertTrue(seaside.comparison.low!! > 0)
        assertEquals(Halves.ONE_HALF, seaside.comparison.halves)
        assertEquals(Verdict.CANT_TELL, seaside.comparison.verdict)
        assertEquals("Can't tell: only in one half of the window", MoodPatterns.words(seaside.comparison))
    }

    // --- Your tags ---

    @Test
    fun `tags compare days with against days without`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            if (i % 2 == 0) day(date, point(9, if (i % 4 == 0) 5 else 4, "Baking")) else day(date, point(9, if (i % 4 == 1) 3 else 2))
        }
        val baking = MoodPatterns.tags(daysOf(days), book, from, to).compared.single()
        assertEquals("Baking", baking.tag)
        assertEquals(MoodTagCategory.ACTIVITIES, baking.category)
        assertEquals(20, baking.comparison.n)
        assertEquals(20, baking.comparison.nOther)
        assertEquals(2.0, baking.comparison.difference!!, 1e-9)
        assertEquals(Halves.SAME, baking.comparison.halves)
        assertEquals(Verdict.HIGHER, baking.comparison.verdict)
    }

    @Test
    fun `a tag needs 14 days with and 14 without`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            val tags = buildList {
                if (i < 13) add("Library")
                if (i >= 26) add("Baking")
            }
            day(date, point(9, 3 + i % 3, *tags.toTypedArray()))
        }
        val tags = MoodPatterns.tags(daysOf(days), book, from, to)
        assertEquals(listOf("Baking"), tags.compared.map { it.tag })
        assertEquals(14, tags.compared.single().comparison.n)
        assertEquals(26, tags.compared.single().comparison.nOther)
        val library = tags.fewWith.single()
        assertEquals("Library", library.tag)
        assertEquals(MoodTagCategory.PLACES, library.category)
        assertEquals(13, library.comparison.n)
        assertEquals(27, library.comparison.nOther)
        assertEquals(Verdict.NOT_ENOUGH, library.comparison.verdict)
        assertTrue(tags.fewWithout.isEmpty())
    }

    @Test
    fun `a tag on nearly every day is short on the days without it`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            val tags = buildList {
                if (i < 35) add("Seaside")
                if (i < 30) add("Library")
            }
            day(date, point(9, 3 + i % 2, *tags.toTypedArray()))
        }
        val tags = MoodPatterns.tags(daysOf(days), book, from, to)
        assertTrue(tags.compared.isEmpty())
        assertTrue(tags.fewWith.isEmpty())
        // Each by its own short count, the days without: Library 10, Seaside 5.
        assertEquals(listOf("Library", "Seaside"), tags.fewWithout.map { it.tag })
        assertEquals(30, tags.fewWithout.first().comparison.n)
        assertEquals(10, tags.fewWithout.first().comparison.nOther)
    }

    @Test
    fun `a people tag is never compared nor listed`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            if (i % 2 == 0) day(date, point(9, 5, "Cousins")) else day(date, point(9, 3))
        }
        val tags = MoodPatterns.tags(daysOf(days), book, from, to)
        listOf(tags.compared, tags.fewWith, tags.fewWithout).forEach { list -> assertTrue(list.isEmpty()) }
        assertTrue(tags.notCompared.isEmpty())
        // Not even when an old name leads to it.
        val oldNames = spreadDays(40).mapIndexed { i, date ->
            if (i % 2 == 0) day(date, point(9, 5, "Old library")) else day(date, point(9, 3))
        }
        val viaOldName = MoodPatterns.tags(daysOf(oldNames), book.copy(aliases = mapOf("Old library" to "Cousins")), from, to)
        assertTrue(viaOldName.compared.isEmpty() && viaOldName.fewWith.isEmpty() && viaOldName.notCompared.isEmpty())
    }

    @Test
    fun `a tag without a set category and an unmapped old name are not compared but counted as waiting`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            when {
                i < 20 -> day(date, point(9, 4, "Choir"))
                i < 25 -> day(date, point(9, 3, "Old choir"))
                else -> day(date, point(9, 3))
            }
        }
        val tags = MoodPatterns.tags(daysOf(days), book, from, to)
        assertEquals(listOf("Choir", "Old choir"), tags.notCompared)
        assertTrue(tags.compared.isEmpty() && tags.fewWith.isEmpty() && tags.fewWithout.isEmpty())
        // A category key this version doesn't know is no set category either.
        val newer = book.copy(tags = book.tags.map { if (it.name == "Choir") it.copy(category = "weather") else it })
        assertEquals(listOf("Choir", "Old choir"), MoodPatterns.tags(daysOf(days), newer, from, to).notCompared)
    }

    @Test
    fun `an old name counts as the tag it maps to`() {
        val days = spreadDays(40).mapIndexed { i, date ->
            if (i % 2 == 0) day(date, point(9, 5, if (i % 4 == 0) "Bakery" else "Baking")) else day(date, point(9, 3))
        }
        val tags = MoodPatterns.tags(daysOf(days), book, from, to)
        val baking = tags.compared.single()
        assertEquals("Baking", baking.tag)
        assertEquals(20, baking.comparison.n)
        assertTrue(tags.notCompared.isEmpty())
        // Without the mapping, Bakery is an old name waiting, and Baking has only its own 10 days.
        val unmapped = MoodPatterns.tags(daysOf(days), book.copy(aliases = emptyMap()), from, to)
        assertEquals(listOf("Bakery"), unmapped.notCompared)
        assertEquals(10, unmapped.fewWith.single().comparison.n)
    }

    // --- Month by month ---

    @Test
    fun `months take each day first, leave out months under 5 days, and name the highest and lowest`() {
        val june = (1..10).map { day(LocalDate.of(2026, 6, it), point(9, 4)) }
        val july = (1..4).map { day(LocalDate.of(2026, 7, it), point(9, 5)) }
        val august = (1..6).map { day(LocalDate.of(2026, 8, it), point(9, if (it % 2 == 0) 2 else 3)) }
        val september = (1..5).map { day(LocalDate.of(2026, 9, it), point(9, 3)) }
        // A day of four 1s and four days of a 5: 4.2 each day first (its eight check-ins would say 3.0).
        val november = listOf(day(LocalDate.of(2026, 11, 2), point(8, 1), point(12, 1), point(16, 1), point(20, 1))) +
            (3..6).map { day(LocalDate.of(2026, 11, it), point(9, 5)) } +
            day(today, point(9, 1))
        val months = MoodPatterns.months(daysOf(june + july + august + september + november), from, to)
        assertEquals((5..11).map { YearMonth.of(2026, it) }, months.months.map { it.month })
        assertEquals(0, months.months.first().days)
        assertTrue(months.months.first().average.isNaN())
        assertEquals(4, months.months.first { it.month == YearMonth.of(2026, 7) }.days)
        val november2026 = months.months.last()
        assertEquals(5, november2026.days)
        assertEquals(4.2, november2026.average, 1e-9)
        assertEquals(YearMonth.of(2026, 11), months.highest?.month)
        assertEquals(YearMonth.of(2026, 8), months.lowest?.month)
        assertEquals(2.5, months.lowest!!.average, 1e-9)
    }

    @Test
    fun `one qualifying month names neither highest nor lowest`() {
        val june = (1..10).map { day(LocalDate.of(2026, 6, it), point(9, 4)) }
        val july = (1..4).map { day(LocalDate.of(2026, 7, it), point(9, 5)) }
        val one = MoodPatterns.months(daysOf(june + july), from, to)
        assertNull(one.highest)
        assertNull(one.lowest)
        // Two months alike: neither either.
        val september = (1..5).map { day(LocalDate.of(2026, 9, it), point(9, 4)) }
        val alike = MoodPatterns.months(daysOf(june + september), from, to)
        assertNull(alike.highest)
        assertNull(alike.lowest)
        // A tie at the top goes to the later month, a tie at the bottom to the earlier one.
        val august = (1..5).map { day(LocalDate.of(2026, 8, it), point(9, 2)) }
        val topTie = MoodPatterns.months(daysOf(june + august + september), from, to)
        assertEquals(YearMonth.of(2026, 9), topTie.highest?.month)
        val low = { month: Int -> (1..5).map { day(LocalDate.of(2026, month, it), point(9, 2)) } }
        val bottomTie = MoodPatterns.months(daysOf(low(6) + (1..5).map { day(LocalDate.of(2026, 8, it), point(9, 4)) } + low(9)), from, to)
        assertEquals(YearMonth.of(2026, 6), bottomTie.lowest?.month)
    }

    // --- This week ---

    @Test
    fun `this week is compared with the same weekdays of last week, from 4 days each`() {
        val friday = LocalDate.of(2026, 11, 27)
        val range = MoodPatterns.window(friday, 6)
        val thisWeek = listOf(5, 5, 4, 5).mapIndexed { i, score -> day(LocalDate.of(2026, 11, 23).plusDays(i.toLong()), point(9, score)) }
        val lastWeek = listOf(2, 3, 2, 2).mapIndexed { i, score -> day(LocalDate.of(2026, 11, 16).plusDays(i.toLong()), point(9, score)) }
        // Last week's Friday and Sunday aren't this week's weekdays yet, and today never counts.
        val others = listOf(day(LocalDate.of(2026, 11, 20), point(9, 1)), day(LocalDate.of(2026, 11, 22), point(9, 1)), day(friday, point(9, 1)))
        val week = MoodPatterns.week(daysOf(thisWeek + lastWeek + others), friday, range.start, range.endInclusive)
        assertEquals(4, week.daysThis)
        assertEquals(4, week.daysLast)
        assertEquals(4.75, week.thisWeek!!, 1e-9)
        assertEquals(2.25, week.lastWeek!!, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 26), week.lastDay)
        val comparison = week.comparison!!
        assertEquals(2.5, comparison.difference!!, 1e-9)
        assertEquals(4, comparison.n)
        assertEquals(4, comparison.nOther)
        assertNull(comparison.halves)
        assertEquals(2.0 / 70, comparison.exactP!!, 1e-12)
        assertEquals(Verdict.HIGHER, comparison.verdict)
        // Three days on a side: too early to tell.
        val short = MoodPatterns.week(daysOf(thisWeek.drop(1) + lastWeek), friday, range.start, range.endInclusive)
        assertEquals(3, short.daysThis)
        assertNull(short.comparison)
        assertNull(MoodPatterns.weekComparison(listOf(3.0, 3.0, 3.0), listOf(4.0, 4.0, 4.0, 4.0), 1L))
    }

    @Test
    fun `a Monday has no day of this week yet`() {
        val monday = LocalDate.of(2026, 11, 23)
        val range = MoodPatterns.window(monday, 6)
        val week = MoodPatterns.week(
            daysOf(day(LocalDate.of(2026, 11, 22), point(9, 4)), day(monday, point(9, 5))),
            monday,
            range.start,
            range.endInclusive
        )
        assertEquals(0, week.daysThis)
        assertEquals(0, week.daysLast)
        assertNull(week.thisWeek)
        assertNull(week.lastDay)
        assertNull(week.comparison)
    }

    @Test
    fun `the week starts on Monday across a 53-week year`() {
        val friday = LocalDate.of(2027, 1, 1)
        val range = MoodPatterns.window(friday, 3)
        // 2026 has 53 ISO weeks: this Friday's week starts on Monday 28 December 2026, in its W53.
        assertEquals(53, LocalDate.of(2026, 12, 28).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
        val thisWeek = (0L..3L).map { day(LocalDate.of(2026, 12, 28).plusDays(it), point(9, 4)) }
        val lastWeek = (0L..3L).map { day(LocalDate.of(2026, 12, 21).plusDays(it), point(9, 3)) }
        val sundayBefore = day(LocalDate.of(2026, 12, 27), point(9, 1))
        val week = MoodPatterns.week(daysOf(thisWeek + lastWeek + sundayBefore), friday, range.start, range.endInclusive)
        assertEquals(4, week.daysThis)
        assertEquals(4, week.daysLast)
        assertEquals(LocalDate.of(2026, 12, 31), week.lastDay)
        assertEquals(1.0, week.comparison!!.difference!!, 1e-9)
    }

    @Test
    fun `the usual week move is the median change between full weeks, and needs 4 pairs`() {
        // The window's first Monday is 1 June 2026. Five full weeks in a row, four days logged each:
        // 3.0, 3.5, 3.25, 4.0, 3.5, so the moves are 0.5, 0.25, 0.75, 0.5.
        val firstMonday = LocalDate.of(2026, 6, 1)
        val scores = listOf(listOf(3, 3, 3, 3), listOf(3, 3, 4, 4), listOf(3, 3, 3, 4), listOf(4, 4, 4, 4), listOf(4, 4, 3, 3))
        fun weeks(weekScores: List<List<Int>>) = weekScores.flatMapIndexed { w, days ->
            days.mapIndexed { d, score -> day(firstMonday.plusWeeks(w.toLong()).plusDays(d.toLong()), point(9, score)) }
        }
        assertEquals(0.5, MoodPatterns.usualWeekMove(daysOf(weeks(scores)), from, to)!!, 1e-9)
        assertEquals(0.5, MoodPatterns.week(daysOf(weeks(scores)), today, from, to).usualMove!!, 1e-9)
        // Four weeks are three pairs: no line.
        assertNull(MoodPatterns.usualWeekMove(daysOf(weeks(scores.take(4))), from, to))
        // A week of three days breaks the run: the weeks around it aren't consecutive.
        val broken = scores.mapIndexed { w, days -> if (w == 2) days.take(3) else days } + listOf(listOf(4, 4, 4, 4))
        assertNull(MoodPatterns.usualWeekMove(daysOf(weeks(broken)), from, to))
    }

    // --- The streak ---

    @Test
    fun `the streak counts back from today, or from yesterday when today is empty`() {
        assertEquals(3, MoodPatterns.streak(setOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(4)), today))
        assertEquals(2, MoodPatterns.streak(setOf(today.minusDays(1), today.minusDays(2)), today))
        // Through of(): today's check-in counts in the streak, never in the window.
        val days = daysOf(day(today, point(9, 4)), day(today.minusDays(1), point(9, 4)))
        assertEquals(2, MoodPatterns.of(days, book, today, 6).streak)
    }

    @Test
    fun `no check-in today or yesterday is no streak`() {
        assertEquals(0, MoodPatterns.streak(setOf(today.minusDays(2), today.minusDays(3)), today))
        assertEquals(0, MoodPatterns.streak(emptySet(), today))
    }

    private companion object {
        const val RUNS = 1_000

        /** A correct 95 % interval lands near 50 in 1,000; the percentile form gives 110 to 140 at 4 a side. */
        const val MAX_CLEAR = 70
    }
}
