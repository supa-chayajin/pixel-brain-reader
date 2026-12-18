package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** "What moves my mood" on the Mood Meter (v14, MM6, the owner's Q11): made-up days, never the owner's. */
class MoodMeterPatternsTest {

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
            MoodTag("Seaside", "beach_access", "places")
        )
    )

    private fun point(hour: Int, score: Int, energy: MoodEnergy? = null, tags: Set<String> = emptySet(), words: Set<String> = emptySet()) =
        CheckInPoint(hour * 60, score, tags, energy, words)

    /** A day whose [quadrant], when given, is also each of its check-ins' own (14.1, Q89: the mix counts check-ins). */
    private fun day(date: LocalDate, vararg points: CheckInPoint, quadrant: MoodQuadrant? = null) =
        MoodDay(date, points.map { if (quadrant != null && it.quadrant == null) it.copy(quadrant = quadrant) else it }, quadrant)

    private fun daysOf(days: List<MoodDay>): Map<LocalDate, MoodDay> = days.associateBy { it.date }

    /** [count] days spread evenly over the 6-month window, from yesterday back, so both halves hold some. */
    private fun spreadDays(count: Int): List<LocalDate> {
        val step = 183L / count
        return (0 until count).map { to.minusDays(it * step) }
    }

    // --- The day model carries the Mood Meter ---

    private fun row(date: String, time: String, score: Int, energy: String = "", feelings: String = "", position: Int = 0) =
        MoodEntity(0L, date, time, score, "", "", null, "#$position", null, position, energy = energy, feelings = feelings)

    @Test
    fun `a day's check-ins carry their energy and words, and the day the quadrant it shows`() {
        val sep = MoodRows.TAG_SEPARATOR.toString()
        val days = MoodDays.of(
            listOf(
                row("2026-11-28", "08:00", 4, "low", "relaxed${sep}grateful"), // calm
                row("2026-11-28", "12:00", 5, "high", position = 1), // charged
                row("2026-11-28", "20:00", 4, "LOW ", "not-a-word", position = 2), // calm
                row("2026-11-29", "09:00", 3)
            )
        )
        val saturday = days.getValue(LocalDate.of(2026, 11, 28))
        assertEquals(MoodEnergy.LOW, saturday.checkIns[0].energy)
        assertEquals(setOf("relaxed", "grateful"), saturday.checkIns[0].words)
        // A key read whatever its case and spaces; any word named counts, a typed one's included (15.0's MW).
        assertEquals(MoodEnergy.LOW, saturday.checkIns[2].energy)
        assertEquals(setOf("not-a-word"), saturday.checkIns[2].words)
        // Calm twice, Charged once: the day shows Calm, as Daily's halo does; each check-in keeps its own.
        assertEquals(MoodQuadrant.CALM, saturday.quadrant)
        assertEquals(listOf(MoodQuadrant.CALM, MoodQuadrant.CHARGED, MoodQuadrant.CALM), saturday.checkIns.map { it.quadrant })
        val sunday = days.getValue(LocalDate.of(2026, 11, 29))
        assertNull(sunday.checkIns.single().energy)
        assertNull(sunday.checkIns.single().quadrant)
        assertNull(sunday.quadrant)
    }

    // --- Energy through the day ---

    @Test
    fun `energy through the day compares each part with the rest of the same day, with energy's own a little`() {
        // Thirty days: one in three has its morning a step above its evening, the others level.
        val days = spreadDays(30).mapIndexed { i, date ->
            if (i % 3 == 0) day(date, point(9, 4, MoodEnergy.HIGH), point(20, 4, MoodEnergy.MEDIUM))
            else day(date, point(9, 4, MoodEnergy.MEDIUM), point(20, 4, MoodEnergy.MEDIUM))
        }
        val parts = MoodMeterPatterns.energyParts(daysOf(days), from, to).associateBy { it.part }
        val morning = parts.getValue(DayPart.MORNING).comparison
        assertEquals(30, morning.n)
        assertEquals(1.0 / 3, morning.difference!!, 1e-9)
        assertEquals(MoodMeterPatterns.ENERGY_A_LITTLE, morning.little, 0.0)
        // A third of a step: "a little" for energy (a step is 1), where a mood's 0.3 would read "higher".
        assertEquals(Verdict.A_LITTLE_HIGHER, morning.verdict)
        assertEquals("A little higher", MoodPatterns.words(morning))
        assertEquals(Verdict.A_LITTLE_LOWER, parts.getValue(DayPart.EVENING).comparison.verdict)
        // No check-in at night or in the afternoon: nothing to compare.
        assertEquals(0, parts.getValue(DayPart.NIGHT).comparison.n)
        assertEquals(Verdict.NOT_ENOUGH, parts.getValue(DayPart.AFTERNOON).comparison.verdict)
    }

    @Test
    fun `a check-in without an energy counts on neither side`() {
        val days = spreadDays(20).map { date -> day(date, point(9, 4, MoodEnergy.HIGH), point(20, 2)) }
        val morning = MoodMeterPatterns.energyParts(daysOf(days), from, to).single { it.part == DayPart.MORNING }.comparison
        assertEquals(0, morning.n)
        assertEquals(Verdict.NOT_ENOUGH, morning.verdict)
    }

    @Test
    fun `energy reads low, medium and high as 1, 2 and 3`() {
        assertEquals(listOf(1, 2, 3), listOf(MoodEnergy.LOW, MoodEnergy.MEDIUM, MoodEnergy.HIGH).map(MoodMeterPatterns::level))
    }

    // --- The quadrant mix, by week and by month ---

    @Test
    fun `the weeks run Monday to Sunday, the one under way last and cut at yesterday`() {
        val days = daysOf(
            listOf(
                day(LocalDate.of(2026, 11, 24), point(9, 4, MoodEnergy.LOW), quadrant = MoodQuadrant.CALM),
                day(LocalDate.of(2026, 11, 25), point(9, 5, MoodEnergy.HIGH), quadrant = MoodQuadrant.CHARGED),
                day(LocalDate.of(2026, 11, 26), point(9, 3)),
                // Today and the week before the first one are left out.
                day(today, point(9, 5, MoodEnergy.HIGH), quadrant = MoodQuadrant.CHARGED),
                day(LocalDate.of(2026, 10, 4), point(9, 4, MoodEnergy.LOW), quadrant = MoodQuadrant.CALM)
            )
        )
        val weeks = MoodMeterPatterns.weeks(days, today)
        assertEquals(MoodMeterPatterns.WEEKS, weeks.size)
        assertEquals(LocalDate.of(2026, 10, 5), weeks.first().start)
        val last = weeks.last()
        assertEquals(LocalDate.of(2026, 11, 23), last.start)
        assertEquals(LocalDate.of(2026, 11, 28), last.end)
        assertEquals(mapOf(MoodQuadrant.CALM to 1, MoodQuadrant.CHARGED to 1), last.counts.counts)
        assertEquals(3, last.counts.checkIns)
        assertEquals(2, last.counts.placed)
        assertTrue(weeks.dropLast(1).all { it.counts.checkIns == 0 })
        // On a Monday the week under way is still last week, whole.
        val onMonday = MoodMeterPatterns.weeks(days, LocalDate.of(2026, 11, 30)).last()
        assertEquals(LocalDate.of(2026, 11, 29), onMonday.end)
        assertEquals(4, onMonday.counts.checkIns)
    }

    @Test
    fun `the mix counts every check-in by its own quadrant, not each day once`() {
        // One day, three check-ins: Calm, Charged, Calm, and one without a quadrant.
        val days = daysOf(
            listOf(
                day(
                    LocalDate.of(2026, 11, 24),
                    point(9, 4, MoodEnergy.LOW).copy(quadrant = MoodQuadrant.CALM),
                    point(12, 5, MoodEnergy.HIGH).copy(quadrant = MoodQuadrant.CHARGED),
                    point(18, 4, MoodEnergy.LOW).copy(quadrant = MoodQuadrant.CALM),
                    point(21, 3)
                ).copy(quadrant = MoodQuadrant.CALM)
            )
        )
        val counts = MoodMeterPatterns.counts(days, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29))

        assertEquals(mapOf(MoodQuadrant.CALM to 2, MoodQuadrant.CHARGED to 1), counts.counts)
        assertEquals(4, counts.checkIns)
        assertEquals(3, counts.placed)
    }

    @Test
    fun `the months follow the window, each counting its days inside it`() {
        val days = daysOf(
            listOf(
                day(LocalDate.of(2026, 5, 28), point(9, 4, MoodEnergy.LOW), quadrant = MoodQuadrant.CALM), // before the window
                day(LocalDate.of(2026, 5, 30), point(9, 1, MoodEnergy.HIGH), quadrant = MoodQuadrant.TENSE),
                day(LocalDate.of(2026, 11, 2), point(9, 1, MoodEnergy.LOW), quadrant = MoodQuadrant.DRAINED),
                day(LocalDate.of(2026, 11, 3), point(9, 2, MoodEnergy.LOW), quadrant = MoodQuadrant.DRAINED),
                day(LocalDate.of(2026, 11, 4), point(9, 5, MoodEnergy.HIGH), quadrant = MoodQuadrant.CHARGED)
            )
        )
        val months = MoodMeterPatterns.months(days, from, to)
        assertEquals((5..11).map { YearMonth.of(2026, it) }, months.map { it.month })
        assertEquals(mapOf(MoodQuadrant.TENSE to 1), months.first().counts.counts)
        val november = months.last().counts
        // Most first, a tie in the Meter's order.
        assertEquals(listOf(MoodQuadrant.DRAINED to 2, MoodQuadrant.CHARGED to 1), november.ranked)
        // A month without a check-in: nothing, and no day.
        assertEquals(QuadrantCounts.EMPTY, months[3].counts)
    }

    // --- Tags by quadrant ---

    /**
     * Forty days with a quadrant over the window: every other one has Seaside (and the cousins) and is
     * Calm; of the others, one in five is Calm and the rest Charged. Baking is on twelve days only.
     */
    private fun tagDays(): Map<LocalDate, MoodDay> = daysOf(
        spreadDays(40).mapIndexed { i, date ->
            val seaside = i % 2 == 0
            val tags = buildSet {
                if (seaside) addAll(listOf("Seaside", "Cousins", "Choir"))
                if (i < 12) add("Baking")
            }
            val quadrant = when {
                seaside -> MoodQuadrant.CALM
                i % 10 == 1 -> MoodQuadrant.CALM
                else -> MoodQuadrant.CHARGED
            }
            day(date, point(9, 4, MoodEnergy.LOW, tags), quadrant = quadrant)
        }
    )

    @Test
    fun `a tag leans towards a quadrant when its days show it more often, clearly`() {
        val result = MoodMeterPatterns.tags(tagDays(), book, from, to)
        val calm = result.byQuadrant.single { it.quadrant == MoodQuadrant.CALM }.leans
        val seaside = calm.single()
        assertEquals("Seaside", seaside.tag)
        assertEquals(MoodTagCategory.PLACES, seaside.category)
        assertEquals(1.0, seaside.share, 1e-9)
        assertEquals(0.2, seaside.otherShare, 1e-9)
        assertEquals(Verdict.HIGHER, seaside.comparison.verdict)
        // Only a lean towards a quadrant is kept: Seaside's days are less often Charged, which says nothing.
        assertTrue(result.byQuadrant.filter { it.quadrant != MoodQuadrant.CALM }.all { it.leans.isEmpty() })
        assertEquals(MoodQuadrant.entries, result.byQuadrant.map { it.quadrant })
    }

    @Test
    fun `a lean seen on a few busy days only isn't read as clear, its days resampled whole`() {
        // 14.1 review: Seaside on 5 days of 3 check-ins each (15, enough to compare), 3 of those days Calm,
        // against one check-in a day on 55 days, a quarter Calm. One check-in at a time, the bootstrap read
        // 60 % against 25 % as clear; a day's check-ins share their mood, so it is 3 days in 5.
        val dates = spreadDays(60)
        val seasideDays = mapOf(2 to MoodQuadrant.CALM, 10 to MoodQuadrant.CALM, 40 to MoodQuadrant.CALM, 20 to MoodQuadrant.CHARGED, 50 to MoodQuadrant.CHARGED)
        val days = daysOf(
            dates.mapIndexed { i, date ->
                val busy = seasideDays[i]
                if (busy != null) {
                    day(date, point(9, 4, tags = setOf("Seaside")), point(13, 4, tags = setOf("Seaside")), point(19, 4, tags = setOf("Seaside")), quadrant = busy)
                } else {
                    day(date, point(9, 3), quadrant = MoodQuadrant.entries[i % 4])
                }
            }
        )

        val result = MoodMeterPatterns.tags(days, book, from, to)

        assertEquals(1, result.compared)
        assertTrue(result.byQuadrant.all { it.leans.isEmpty() })
    }

    @Test
    fun `people are never compared, a tag without a category waits outside, a tag with few days waits`() {
        val result = MoodMeterPatterns.tags(tagDays(), book, from, to)
        val named = result.byQuadrant.flatMap { q -> q.leans.map { it.tag } }
        assertTrue("Cousins" !in named && "Choir" !in named)
        // Seaside compared; Baking, on twelve days, waits for 14 on each side.
        assertEquals(1, result.compared)
        assertEquals(1, result.waiting)
    }

    @Test
    fun `check-ins without a quadrant take no part in the tags by quadrant`() {
        val unplaced = tagDays().mapValues { (_, day) -> day.copy(checkIns = day.checkIns.map { it.copy(quadrant = null) }) }
        val result = MoodMeterPatterns.tags(unplaced, book, from, to)
        assertEquals(0, result.compared)
        assertTrue(result.byQuadrant.all { it.leans.isEmpty() })
    }

    @Test
    fun `a side at 0 percent is no lean on its own`() {
        // Sixty days with a quadrant: Seaside on 46, the 14 others spread over the window. Two Seaside days
        // are Drained, one in each half, and none of the others: 4 % against 0 %, a side with no spread.
        val days = daysOf(
            spreadDays(60).mapIndexed { i, date ->
                val seaside = !(i % 4 == 1 && i < 56)
                val quadrant = if (i == 2 || i == 58) MoodQuadrant.DRAINED else MoodQuadrant.CHARGED
                day(date, point(9, 4, MoodEnergy.HIGH, if (seaside) setOf("Seaside") else emptySet()), quadrant = quadrant)
            }
        )
        val result = MoodMeterPatterns.tags(days, book, from, to)
        assertEquals(1, result.compared)
        val drained = result.byQuadrant.single { it.quadrant == MoodQuadrant.DRAINED }
        assertTrue(drained.leans.isEmpty())
        assertEquals(0, drained.oneHalf)
    }

    @Test
    fun `a lean whose days fill only one half of the window waits, and says why`() {
        // The Mood Meter's first sixty days, all after the 6-month window's middle: Seaside's days are all Calm.
        val days = daysOf(
            (1..60).map { back ->
                val date = today.minusDays(back.toLong())
                val seaside = back % 2 == 0
                val tags = if (seaside) setOf("Seaside") else emptySet()
                day(date, point(9, 4, MoodEnergy.LOW, tags), quadrant = if (seaside) MoodQuadrant.CALM else MoodQuadrant.CHARGED)
            }
        )
        val calm = MoodMeterPatterns.tags(days, book, from, to).byQuadrant.single { it.quadrant == MoodQuadrant.CALM }
        assertTrue(calm.leans.isEmpty())
        assertEquals(1, calm.oneHalf)
        // Over the last three months the same days fill both halves (its middle is ~45 days back): the lean shows.
        val short = MoodPatterns.window(today, 3)
        val inShort = MoodMeterPatterns.tags(days, book, short.start, short.endInclusive).byQuadrant.single { it.quadrant == MoodQuadrant.CALM }
        assertEquals(listOf("Seaside"), inShort.leans.map { it.tag })
        assertEquals(0, inShort.oneHalf)
    }

    // --- The words named most ---

    @Test
    fun `the words are counted by check-in, most first, a tie to the word named latest`() {
        val days = daysOf(
            listOf(
                day(
                    LocalDate.of(2026, 11, 20),
                    point(9, 4, MoodEnergy.LOW, words = setOf("grateful", "relaxed")),
                    point(20, 4, MoodEnergy.LOW, words = setOf("grateful"))
                ),
                day(LocalDate.of(2026, 11, 22), point(9, 4, MoodEnergy.LOW, words = setOf("grateful"))),
                day(LocalDate.of(2026, 11, 24), point(9, 5, MoodEnergy.HIGH, words = setOf("proud"))),
                day(LocalDate.of(2026, 11, 25), point(9, 3)),
                // Today is outside the window.
                day(today, point(9, 5, MoodEnergy.HIGH, words = setOf("relaxed")))
            )
        )
        val words = MoodMeterPatterns.words(days, from, to)
        // Grateful named by three check-ins (twice on the 20th); Proud, named after Relaxed, leads the tie.
        assertEquals(listOf(WordCount("grateful", 3), WordCount("proud", 1), WordCount("relaxed", 1)), words.words)
        assertEquals(4, words.checkIns)
        assertEquals(listOf(WordCount("grateful", 3)), MoodMeterPatterns.words(days, from, to, max = 1).words)
    }

    // --- All of it ---

    @Test
    fun `the patterns carry the Mood Meter's, and a window without it reads as empty`() {
        val days = tagDays()
        val result = MoodPatterns.of(days, book, today, 6)
        assertEquals(MoodMeterPatterns.of(days, book, today, from, to), result.meter)
        assertEquals(40, result.meter.placedCheckIns)

        val before14 = MoodPatterns.of(daysOf(spreadDays(20).map { day(it, point(9, 4)) }), book, today, 6).meter
        assertEquals(0, before14.placedCheckIns)
        assertEquals(0, before14.words.checkIns)
        assertTrue(before14.energyParts.all { it.comparison.n == 0 })
    }
}
