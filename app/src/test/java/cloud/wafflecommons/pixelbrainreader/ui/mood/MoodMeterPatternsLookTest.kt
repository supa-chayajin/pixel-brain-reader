package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.Comparison
import cloud.wafflecommons.pixelbrainreader.data.mood.DayPart
import cloud.wafflecommons.pixelbrainreader.data.mood.Halves
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterPatternsResult
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.PartPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantCounts
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantMonth
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantTags
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantWeek
import cloud.wafflecommons.pixelbrainreader.data.mood.TagLean
import cloud.wafflecommons.pixelbrainreader.data.mood.TagQuadrantPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.WordCount
import cloud.wafflecommons.pixelbrainreader.data.mood.WordPatterns
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.data.wrapped.Wrapped
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodMeterPatternsLook.Segment
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodMeterPatternsLook.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** What the Mood Meter's patterns say on the Mood tab (v14, MM6, the owner's Q11): made-up figures, never the owner's. */
class MoodMeterPatternsLookTest {

    /** A Saturday. */
    private val today = LocalDate.of(2026, 12, 12)
    private val english = Locale.ENGLISH

    private fun counts(vararg quadrants: Pair<MoodQuadrant, Int>, checkIns: Int) = QuadrantCounts(mapOf(*quadrants), checkIns)

    /** A clear comparison: its interval leaves out zero and its halves agree; energy's own "a little" unless told. */
    private fun clear(n: Int, difference: Double, little: Double = MoodMeterPatterns.ENERGY_A_LITTLE) =
        Comparison(n, null, difference, difference - 0.2, difference + 0.2, Halves.SAME, little = little)

    private fun notEnough(n: Int) = Comparison(n, null, null, null, null)

    private fun lean(tag: String, share: Double, otherShare: Double) =
        TagLean(tag, MoodTagCategory.PLACES, share, otherShare, clear(20, share - otherShare, little = MoodPatterns.A_LITTLE))

    private fun meter(
        parts: List<PartPattern> = DayPart.entries.map { PartPattern(it, notEnough(0)) },
        placedCheckIns: Int = 0,
        words: WordPatterns = WordPatterns(emptyList(), 0)
    ) = MoodMeterPatternsResult(parts, emptyList(), emptyList(), TagQuadrantPatterns(emptyList(), 0, 0), words, placedCheckIns)

    // --- Nothing on the Mood Meter yet ---

    @Test
    fun `a window with nothing on the Mood Meter shows one small card, anything on it the four`() {
        assertTrue(MoodMeterPatternsLook.isEmpty(MoodMeterPatternsResult.EMPTY))
        // 14.0's first day: four parts without a day, no day with a quadrant, no word.
        assertTrue(MoodMeterPatternsLook.isEmpty(meter()))
        // One part with a day to compare, one day with a quadrant or one day with a word is enough.
        val morning = DayPart.entries.map { PartPattern(it, notEnough(if (it == DayPart.MORNING) 2 else 0)) }
        assertFalse(MoodMeterPatternsLook.isEmpty(meter(parts = morning)))
        assertFalse(MoodMeterPatternsLook.isEmpty(meter(placedCheckIns = 1)))
        assertFalse(MoodMeterPatternsLook.isEmpty(meter(words = WordPatterns(listOf(WordCount("grateful", 1)), 1))))
    }

    // --- Energy through the day ---

    @Test
    fun `an energy tile reads as the mood's, in energy steps`() {
        assertEquals(
            Tile("+0.3", "A little higher · 15 days", "Morning energy, A little higher, +0.3 steps, 15 days"),
            MoodMeterPatternsLook.energyTile(PartPattern(DayPart.MORNING, clear(15, 0.3)))
        )
        assertEquals(
            Tile("−0.6", "Lower · 20 days", "Evening energy, Lower, −0.6 steps, 20 days"),
            MoodMeterPatternsLook.energyTile(PartPattern(DayPart.EVENING, clear(20, -0.6)))
        )
    }

    @Test
    fun `the words follow energy's own a little`() {
        // A third of a step is "a little" for energy, where the mood's 0.3 would call it higher.
        assertEquals("A little higher · 15 days", MoodMeterPatternsLook.energyTile(PartPattern(DayPart.MORNING, clear(15, 0.34))).note)
        assertEquals(
            "Higher · 15 days",
            MoodMeterPatternsLook.energyTile(PartPattern(DayPart.MORNING, clear(15, 0.34, little = MoodPatterns.A_LITTLE))).note
        )
    }

    @Test
    fun `the printed figure and the words never disagree at energy's a little`() {
        val justUnder = MoodMeterPatternsLook.energyTile(PartPattern(DayPart.MORNING, clear(15, 0.34)))
        assertEquals("+0.3", justUnder.value)
        assertEquals("A little higher · 15 days", justUnder.note)
        val atIt = MoodMeterPatternsLook.energyTile(PartPattern(DayPart.MORNING, clear(15, 0.35)))
        assertEquals("+0.4", atIt.value)
        assertEquals("Higher · 15 days", atIt.note)
        assertEquals("−0.4", MoodMeterPatternsLook.energyTile(PartPattern(DayPart.EVENING, clear(15, -0.35))).value)
        assertEquals("Lower · 15 days", MoodMeterPatternsLook.energyTile(PartPattern(DayPart.EVENING, clear(15, -0.35))).note)
    }

    @Test
    fun `under 14 days an energy tile counts them, and one that can't tell shows no figure`() {
        assertEquals(
            Tile("—", "3 of 14 days", "Night energy, Not enough days yet, 3 days"),
            MoodMeterPatternsLook.energyTile(PartPattern(DayPart.NIGHT, notEnough(3)))
        )
        assertEquals("1 of 14 days", MoodMeterPatternsLook.energyTile(PartPattern(DayPart.NIGHT, notEnough(1))).note)
        // Its interval holds zero: "≈", and no steps read out.
        val holdsZero = Comparison(16, null, 0.2, -0.1, 0.5, Halves.SAME, little = MoodMeterPatterns.ENERGY_A_LITTLE)
        assertEquals(
            Tile("≈", "Can't tell · 16 days", "Afternoon energy, Can't tell, 16 days"),
            MoodMeterPatternsLook.energyTile(PartPattern(DayPart.AFTERNOON, holdsZero))
        )
    }

    @Test
    fun `an energy difference is signed with a true minus and one decimal, two when it is tiny`() {
        assertEquals("+0.3", MoodMeterPatternsLook.energyAmount(0.31))
        assertEquals("−0.5", MoodMeterPatternsLook.energyAmount(-0.5))
        assertEquals("+1.0", MoodMeterPatternsLook.energyAmount(1.0))
        assertEquals("+0.1", MoodMeterPatternsLook.energyAmount(0.05))
        // A clear difference too small for one decimal never reads as zero.
        assertEquals("+0.04", MoodMeterPatternsLook.energyAmount(0.04))
        assertEquals("−0.02", MoodMeterPatternsLook.energyAmount(-0.02))
    }

    // --- Tags by quadrant ---

    @Test
    fun `a share is a whole percent rounded down, as Wrapped writes its shares`() {
        assertEquals("72%", MoodMeterPatternsLook.percent(0.72))
        // 29 of 100 is 28.999… as a double: still 29 %.
        assertEquals("29%", MoodMeterPatternsLook.percent(29.0 / 100))
        assertEquals("66%", MoodMeterPatternsLook.percent(2.0 / 3))
        assertEquals("99%", MoodMeterPatternsLook.percent(199.0 / 200))
        assertEquals("100%", MoodMeterPatternsLook.percent(1.0))
        assertEquals("<1%", MoodMeterPatternsLook.percent(1.0 / 300))
        assertEquals("0%", MoodMeterPatternsLook.percent(0.0))
    }

    @Test
    fun `every share of a tag's days reads as Wrapped's percent of the same days`() {
        // A share is its days' 1s and 0s averaged: part / whole as a double.
        for (whole in 1..400) {
            for (part in 0..whole) {
                val percent = Wrapped.percentDown(part, whole)
                val expected = if (part > 0 && percent == 0) "<1%" else "$percent%"
                assertEquals("$part of $whole", expected, MoodMeterPatternsLook.percent(part.toDouble() / whole))
            }
        }
    }

    @Test
    fun `a leaning tag reads its days in the quadrant against the others'`() {
        // Both shares count the check-ins with a quadrant only, and say so.
        assertEquals("72% of its check-ins with a quadrant · 40% of the others", MoodMeterPatternsLook.shares(lean("Seaside", 0.72, 0.4)))
    }

    @Test
    fun `a quadrant's row reads as one item, its tags or nothing standing out`() {
        val calm = QuadrantTags(MoodQuadrant.CALM, listOf(lean("Seaside", 1.0, 0.2), lean("Baking", 0.5, 0.25)))
        assertEquals(
            "Calm: Seaside, 100% of its check-ins with a quadrant, 20% of the others; " +
                "Baking, 50% of its check-ins with a quadrant, 25% of the others",
            MoodMeterPatternsLook.quadrantDescription(calm)
        )
        val tense = QuadrantTags(MoodQuadrant.TENSE, emptyList())
        assertEquals("Tense: nothing stands out", MoodMeterPatternsLook.quadrantDescription(tense))
        assertEquals("Nothing stands out", MoodMeterPatternsLook.quadrantEmptyLine(tense))
    }

    @Test
    fun `a quadrant whose lean waits for the window's first half says so, as the energy tiles do`() {
        val waiting = QuadrantTags(MoodQuadrant.CALM, emptyList(), oneHalf = 1)
        assertEquals("Can't tell: only in one half of the window", MoodMeterPatternsLook.quadrantEmptyLine(waiting))
        assertEquals("Calm: can't tell yet, only in one half of the window", MoodMeterPatternsLook.quadrantDescription(waiting))
        // A clear lean beside it is what the row shows.
        val both = waiting.copy(leans = listOf(lean("Seaside", 1.0, 0.2)))
        assertEquals("Calm: Seaside, 100% of its check-ins with a quadrant, 20% of the others", MoodMeterPatternsLook.quadrantDescription(both))
    }

    @Test
    fun `the rows follow the Meter's order, each quadrant once`() {
        val seaside = lean("Seaside", 1.0, 0.2)
        val tags = TagQuadrantPatterns(
            listOf(QuadrantTags(MoodQuadrant.DRAINED, emptyList()), QuadrantTags(MoodQuadrant.CALM, listOf(seaside))),
            compared = 1,
            waiting = 0
        )
        val rows = MoodMeterPatternsLook.quadrantRows(tags)
        assertEquals(MoodQuadrant.entries, rows.map { it.quadrant })
        assertEquals(listOf(seaside), rows.single { it.quadrant == MoodQuadrant.CALM }.leans)
        // A quadrant the result leaves out still gets its row, with nothing standing out.
        assertTrue(rows.filter { it.quadrant != MoodQuadrant.CALM }.all { it.leans.isEmpty() })
    }

    @Test
    fun `the tags' counts and the line without any get their plurals right`() {
        assertEquals("1 tag compared", MoodMeterPatternsLook.tagCounts(1, 0))
        assertEquals("1 tag compared · 1 waiting for 14 check-ins on each side", MoodMeterPatternsLook.tagCounts(1, 1))
        assertEquals("3 tags compared · 2 waiting for 14 check-ins on each side", MoodMeterPatternsLook.tagCounts(3, 2))
        val rule = "Not enough check-ins yet: a tag needs 14 check-ins with a quadrant that have it, and 14 that don't."
        // No tag waiting: more check-ins won't change it, so it says what is missing.
        assertEquals("No activity or place tags on your check-ins with a quadrant yet.", MoodMeterPatternsLook.noTagsLine(0))
        assertEquals("$rule 1 tag is waiting.", MoodMeterPatternsLook.noTagsLine(1))
        assertEquals("$rule 4 tags are waiting.", MoodMeterPatternsLook.noTagsLine(4))
    }

    // --- The quadrant mix ---

    @Test
    fun `a bar stacks the quadrants in the Meter's order, then the check-ins without one`() {
        assertEquals(
            listOf(Segment(MoodQuadrant.CHARGED, 1), Segment(MoodQuadrant.CALM, 3), Segment(null, 2)),
            MoodMeterPatternsLook.segments(counts(MoodQuadrant.CALM to 3, MoodQuadrant.CHARGED to 1, checkIns = 6))
        )
        // A quadrant without a day draws nothing; with every day placed there is no track.
        assertEquals(
            listOf(Segment(MoodQuadrant.TENSE, 1), Segment(MoodQuadrant.DRAINED, 2)),
            MoodMeterPatternsLook.segments(counts(MoodQuadrant.DRAINED to 2, MoodQuadrant.CALM to 0, MoodQuadrant.TENSE to 1, checkIns = 3))
        )
        // No day with a quadrant: all track. No check-in: no bar.
        assertEquals(listOf(Segment(null, 3)), MoodMeterPatternsLook.segments(counts(checkIns = 3)))
        assertEquals(emptyList<Segment>(), MoodMeterPatternsLook.segments(QuadrantCounts.EMPTY))
    }

    @Test
    fun `a bar's count is its check-ins with a quadrant of its check-ins`() {
        assertEquals("5 of 7 check-ins", MoodMeterPatternsLook.checkInsLine(counts(MoodQuadrant.CALM to 5, checkIns = 7)))
        assertEquals("1 of 1 check-in", MoodMeterPatternsLook.checkInsLine(counts(MoodQuadrant.CALM to 1, checkIns = 1)))
        assertEquals("0 of 1 check-in", MoodMeterPatternsLook.checkInsLine(counts(checkIns = 1)))
        assertEquals("No check-in", MoodMeterPatternsLook.checkInsLine(QuadrantCounts.EMPTY))
    }

    @Test
    fun `the weeks are labelled by their Monday and each reads as one item`() {
        val bars = MoodMeterPatternsLook.weekBars(
            listOf(
                QuadrantWeek(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6), QuadrantCounts.EMPTY),
                QuadrantWeek(
                    LocalDate.of(2026, 12, 7),
                    LocalDate.of(2026, 12, 11),
                    counts(MoodQuadrant.CALM to 3, MoodQuadrant.CHARGED to 1, checkIns = 6)
                )
            ),
            today,
            english
        )
        assertEquals(listOf("30 Nov", "7 Dec"), bars.map { it.label })
        val empty = bars.first()
        assertEquals(emptyList<Segment>(), empty.segments)
        assertEquals("No check-in", empty.line)
        assertEquals("Week of 30 November: no check-in", empty.description)
        val underWay = bars.last()
        assertEquals("4 of 6 check-ins", underWay.line)
        assertEquals("Week of 7 December: Calm 3 check-ins, Charged 1 check-in, 2 check-ins without a quadrant", underWay.description)
    }

    @Test
    fun `a week of last year tells TalkBack its year`() {
        val bar = MoodMeterPatternsLook.weekBars(
            listOf(QuadrantWeek(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3), counts(MoodQuadrant.TENSE to 2, checkIns = 2))),
            LocalDate.of(2027, 1, 5),
            english
        ).single()
        assertEquals("28 Dec", bar.label)
        assertEquals("Week of 28 December 2026: Tense 2 check-ins", bar.description)
    }

    @Test
    fun `the months are labelled by name, with the year outside this one`() {
        val bars = MoodMeterPatternsLook.monthBars(
            listOf(
                QuadrantMonth(YearMonth.of(2025, 12), counts(MoodQuadrant.TENSE to 1, checkIns = 1)),
                QuadrantMonth(YearMonth.of(2026, 11), counts(MoodQuadrant.DRAINED to 2, MoodQuadrant.CHARGED to 1, checkIns = 4))
            ),
            today,
            english
        )
        assertEquals(listOf("Dec 2025", "Nov"), bars.map { it.label })
        assertEquals("1 of 1 check-in", bars[0].line)
        assertEquals("December 2025: Tense 1 check-in", bars[0].description)
        assertEquals("3 of 4 check-ins", bars[1].line)
        assertEquals("November: Drained 2 check-ins, Charged 1 check-in, 1 check-in without a quadrant", bars[1].description)
    }

    @Test
    fun `TalkBack hears the quadrants most first, a tie in the Meter's order`() {
        val tied = MoodMeterPatternsLook.monthBars(
            listOf(QuadrantMonth(YearMonth.of(2026, 10), counts(MoodQuadrant.CALM to 2, MoodQuadrant.CHARGED to 2, checkIns = 4))),
            today,
            english
        ).single()
        assertEquals("October: Charged 2 check-ins, Calm 2 check-ins", tied.description)
        val unplaced = MoodMeterPatternsLook.monthBars(listOf(QuadrantMonth(YearMonth.of(2026, 10), counts(checkIns = 3))), today, english).single()
        assertEquals("0 of 3 check-ins", unplaced.line)
        assertEquals("October: 3 check-ins without a quadrant", unplaced.description)
    }

    @Test
    fun `the legend names the track only when a bar has check-ins without a quadrant`() {
        val october = QuadrantMonth(YearMonth.of(2026, 10), counts(MoodQuadrant.CALM to 2, checkIns = 2))
        val november = QuadrantMonth(YearMonth.of(2026, 11), counts(MoodQuadrant.CALM to 1, checkIns = 2))
        assertFalse(MoodMeterPatternsLook.hasUnplaced(MoodMeterPatternsLook.monthBars(listOf(october), today, english)))
        assertTrue(MoodMeterPatternsLook.hasUnplaced(MoodMeterPatternsLook.monthBars(listOf(october, november), today, english)))
        // A month without a check-in draws no bar, so no track either.
        val september = QuadrantMonth(YearMonth.of(2026, 9), QuadrantCounts.EMPTY)
        assertFalse(MoodMeterPatternsLook.hasUnplaced(MoodMeterPatternsLook.monthBars(listOf(september), today, english)))
    }

    @Test
    fun `Weeks come first, the mix's default`() {
        assertEquals(MoodMeterPatternsLook.Period.WEEKS, MoodMeterPatternsLook.Period.DEFAULT)
        assertEquals(MoodMeterPatternsLook.Period.WEEKS, MoodMeterPatternsLook.Period.entries.first())
        assertEquals(listOf("Weeks", "Months"), MoodMeterPatternsLook.Period.entries.map { it.label })
    }

    // --- The words named most ---

    @Test
    fun `a word shows its label and check-ins, and TalkBack hears the quadrant its tone stands for`() {
        val grateful = WordCount("grateful", 12)
        assertEquals("Grateful · 12 check-ins", MoodMeterPatternsLook.wordLabel(grateful))
        assertEquals("Grateful, Calm, on 12 check-ins", MoodMeterPatternsLook.wordDescription(grateful))
        assertEquals(MoodQuadrant.CALM, MoodMeterPatternsLook.wordQuadrant(grateful))
        val proud = WordCount("proud", 1)
        assertEquals("Proud · 1 check-in", MoodMeterPatternsLook.wordLabel(proud))
        assertEquals("Proud, Charged, on 1 check-in", MoodMeterPatternsLook.wordDescription(proud))
    }

    @Test
    fun `a word this version doesn't know shows as written, on no quadrant's tone`() {
        val serene = WordCount("serene", 2)
        assertEquals("serene · 2 check-ins", MoodMeterPatternsLook.wordLabel(serene))
        assertEquals("serene, on 2 check-ins", MoodMeterPatternsLook.wordDescription(serene))
        assertNull(MoodMeterPatternsLook.wordQuadrant(serene))
    }

    @Test
    fun `the words' line counts the check-ins with one`() {
        assertEquals("1 check-in with words", MoodMeterPatternsLook.wordCheckIns(1))
        assertEquals("12 check-ins with words", MoodMeterPatternsLook.wordCheckIns(12))
    }
}
