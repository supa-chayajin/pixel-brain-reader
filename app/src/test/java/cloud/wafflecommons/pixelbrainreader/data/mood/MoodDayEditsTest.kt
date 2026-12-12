package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Finding a shown check-in in its day file, and the pure edits (13.5, MD4, MD5). */
class MoodDayEditsTest {

    private val day = LocalDate.of(2026, 11, 29)

    private fun dto(time: String, score: Int = 4, id: String? = null, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntryDto(time, score, "🙂", activities, note, id)

    /** A check-in as the tab shows it from Room. */
    private fun shown(time: String, score: Int = 4, id: String = "", position: Int = -1, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntry(time, score, "🙂", activities, note, id, key = id.ifEmpty { "#$position" }, position = position)

    @Test
    fun `an entry with an id is found by its id`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"))
        // Whatever its content and its place: the file's entry holding that id.
        assertEquals(1, MoodEntryMatch.indexIn(entries, shown("10:30", score = 1, id = "bbbbbbbb", position = 0)))
        assertNull(MoodEntryMatch.indexIn(entries, shown("08:00", id = "cccccccc", position = 0)))
    }

    @Test
    fun `an id-less entry is found at its position, or alone by its content`() {
        val entries = listOf(dto("08:00"), dto("09:00", score = 2), dto("10:00", activities = listOf("Baking")))
        assertEquals(1, MoodEntryMatch.indexIn(entries, shown("09:00", score = 2, position = 1)))
        // Moved since (an earlier check-in went): the only one with its content.
        assertEquals(2, MoodEntryMatch.indexIn(entries, shown("10:00", activities = listOf("Baking"), position = 0)))
        // Compared as Room keeps it: the time normalized, blanks dropped, a blank note as none.
        val written = listOf(dto("08:00:00", activities = listOf("", "Baking"), note = " "))
        assertEquals(0, MoodEntryMatch.indexIn(written, shown("08:00", activities = listOf("Baking"), position = 0)))
        assertNull(MoodEntryMatch.indexIn(entries, shown("11:00", position = 0)))
    }

    @Test
    fun `an id-less entry is found after a write gave the day its ids`() {
        val before = listOf(dto("08:00"), dto("09:00", score = 2))
        val second = MoodRows.toEntry(MoodRows.of(day, before)[1])
        // The widget added a check-in since the tab read Room: every entry of the day now has an id.
        val after = MoodEntryIds.assign(before + dto("12:00", score = 5))
        assertEquals(1, MoodEntryMatch.indexIn(after, second))
    }

    @Test
    fun `two identical id-less twins away from their places are not guessed`() {
        val entries = listOf(dto("08:00", score = 5), dto("08:40"), dto("08:40"))
        assertNull(MoodEntryMatch.indexIn(entries, shown("08:40", position = 0)))
        assertEquals(2, MoodEntryMatch.indexIn(entries, shown("08:40", position = 2)))
    }

    @Test
    fun `the second of two entries sharing an id is fixed by its place, never as the first`() {
        val entries = listOf(dto("08:40", score = 4, id = "a1b2c3d4"), dto("08:40", score = 2, id = "a1b2c3d4"))
        val rows = MoodRows.of(day, entries)
        assertEquals(0, MoodEntryMatch.indexIn(entries, MoodRows.toEntry(rows[0])))
        assertEquals(1, MoodEntryMatch.indexIn(entries, MoodRows.toEntry(rows[1])))
        // Twins of the same content too: by place.
        val same = listOf(dto("08:40", id = "a1b2c3d4"), dto("08:40", id = "a1b2c3d4"))
        assertEquals(1, MoodEntryMatch.indexIn(same, MoodRows.toEntry(MoodRows.of(day, same)[1])))
    }

    @Test
    fun `an update keeps the time and the id`() {
        val entries = listOf(
            dto("08:00", id = "aaaaaaaa"),
            dto("09:15", score = 2, id = "bbbbbbbb", activities = listOf("Choir"), note = "late")
        )
        val updated = MoodDayEdits.updated(entries, 1, score = 4, label = "Good", activities = listOf("Library"), note = null)
        assertEquals(MoodEntryDto("09:15", 4, "Good", listOf("Library"), null, "bbbbbbbb"), updated[1])
        assertEquals(entries[0], updated[0])
    }

    @Test
    fun `a removed entry comes back at its place with its id`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"), dto("10:00", id = "cccccccc"))
        val removed = MoodDayEdits.removed(entries, 1)
        assertEquals(listOf("aaaaaaaa", "cccccccc"), removed.map { it.id })
        assertEquals(entries, MoodDayEdits.restored(removed, entries[1], 1))
        // A place past the end lands last, a negative one first.
        assertEquals(listOf("aaaaaaaa", "cccccccc", "bbbbbbbb"), MoodDayEdits.restored(removed, entries[1], 9).map { it.id })
        assertEquals(listOf("bbbbbbbb", "aaaaaaaa", "cccccccc"), MoodDayEdits.restored(removed, entries[1], -3).map { it.id })
    }

    @Test
    fun `a second restore changes nothing`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"))
        assertSame(entries, MoodDayEdits.restored(entries, entries[1], 0))
    }

    @Test
    fun `an empty day has no summary`() {
        assertNull(MoodDayEdits.summaryOf(emptyList(), MoodEmojiSets.CLASSIC))
        val summary = MoodDayEdits.summaryOf(listOf(dto("08:00", score = 5), dto("09:00", score = 4)), MoodEmojiSets.CLASSIC)
        assertEquals(4.5, summary!!.averageScore, 1e-9)
        assertEquals("🤩", summary.mainEmoji)
        // A new check-in is appended, never replacing one of the same minute.
        assertEquals(listOf(4, 2), MoodDayEdits.added(listOf(dto("08:00")), dto("08:00", score = 2)).map { it.score })
    }

    @Test
    fun `an update without the Mood Meter keeps its part as written`() {
        val entries = listOf(dto("08:00", score = 3).copy(energy = " High", quadrant = "zesty", feelings = listOf("anxious", "")))

        val updated = MoodDayEdits.updated(entries, 0, score = 1, label = "😞", activities = listOf("Work"), note = null).single()

        assertEquals(" High", updated.energy)
        assertEquals("zesty", updated.quadrant)
        assertEquals(listOf("anxious", ""), updated.feelings)
    }

    @Test
    fun `the quadrant a fix keeps reads the same from a check-in's fields, as the sheet shows it`() {
        // The review of MM3: the sheet shows an untouched fix's pick from the check-in as written.
        val energies = listOf(null, "low", "medium", "high", "turbo")
        val quadrants = listOf(null, "charged", "calm", "tense", "drained", "zesty")
        for (written in 1..5) for (energy in energies) for (quadrant in quadrants) for (score in 1..5) {
            val entry = dto("08:00", score = written).copy(energy = energy, quadrant = quadrant)
            assertEquals(
                "written $written, energy $energy, quadrant $quadrant, fixed to $score",
                MoodDayEdits.keptQuadrant(entry, score),
                MoodDayEdits.keptQuadrant(written, energy, quadrant, score)
            )
        }
        // The review's case: 5 + high showed Charged; fixed to 3, Charged stays as the pick.
        assertEquals("charged", MoodDayEdits.keptQuadrant(5, "high", null, 3))
    }

    @Test
    fun `a fix without the Mood Meter keeps the quadrant only while the new face leaves it a pick`() {
        fun fixedTo(entry: MoodEntryDto, score: Int) = MoodDayEdits.updated(listOf(entry), 0, score, "x", emptyList(), null).single().quadrant
        val picked = dto("08:00", score = 3).copy(energy = "high", quadrant = "tense")

        // The same face: as written.
        assertEquals("tense", fixedTo(picked, 3))
        // A face that derives it, or another quadrant: not written.
        assertNull(fixedTo(picked, 2))
        assertNull(fixedTo(picked, 5))
        // A medium energy: kept while the new face leaves it a pick, gone when the face rules it out.
        val medium = picked.copy(energy = "medium")
        assertEquals("tense", fixedTo(medium, 2))
        assertNull(fixedTo(medium, 4))
        // A derived quadrant carries over as the pick when the new face sits between: 5 + high (charged), then 3.
        assertEquals("charged", fixedTo(dto("08:00", score = 5).copy(energy = "high"), 3))
        // A key this version doesn't know stays as written.
        assertEquals("zesty", fixedTo(picked.copy(quadrant = "zesty"), 1))
        // Without an energy or a quadrant, a face fix makes none.
        assertNull(fixedTo(dto("08:00", score = 3), 5))
    }

    @Test
    fun `an update with the Mood Meter writes it by the rules`() {
        val entries = listOf(dto("08:00", score = 3))
        val choice = MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.TENSE, listOf(" anxious", "anxious", "worried"))

        val updated = MoodDayEdits.updated(entries, 0, 3, "😐", emptyList(), null, choice).single()
        assertEquals("high", updated.energy)
        assertEquals("tense", updated.quadrant)
        assertEquals(listOf("anxious", "worried"), updated.feelings)
        // A face that names the quadrant writes no pick.
        assertNull(MoodDayEdits.updated(entries, 0, 1, "😞", emptyList(), null, choice).single().quadrant)
        // Skipped steps leave nothing behind.
        val skipped = MoodDayEdits.updated(listOf(updated), 0, 3, "😐", emptyList(), null, MoodMeterChoice()).single()
        assertEquals(dto("08:00", score = 3).copy(label = "😐"), skipped)
    }

    @Test
    fun `a new check-in writes its Mood Meter part, and nothing of it when skipped`() {
        val plain = MoodDayEdits.newEntry(MoodEntry("09:00", 4, "🙂", listOf("Walk")), note = null)
        assertEquals(MoodEntryDto("09:00", 4, "🙂", listOf("Walk")), plain)

        val full = MoodDayEdits.newEntry(
            MoodEntry("09:00", 4, "🙂", emptyList(), energy = "Medium", quadrant = "calm", feelings = listOf("cozy", " ")),
            note = "tea"
        )
        assertEquals(MoodEntryDto("09:00", 4, "🙂", note = "tea", energy = "medium", quadrant = "calm", feelings = listOf("cozy")), full)

        // An energy this version doesn't know isn't written, nor a pick the face and energy don't sit between.
        val odd = MoodDayEdits.newEntry(MoodEntry("09:00", 5, "🤩", emptyList(), energy = "turbo", quadrant = "tense"), note = null)
        assertNull(odd.energy)
        assertNull(odd.quadrant)
    }

    @Test
    fun `a fix keeps an energy and a quadrant this version can't show, unless it picks known ones in their place`() {
        // A later version wrote keys this one doesn't know; the sheet starts without them.
        val later = dto("08:00", score = 3).copy(energy = "very_high", quadrant = "zesty", feelings = listOf("proud", "happy"))

        // Only the words page touched: the words change, the energy and the quadrant stay as written.
        val words = MoodDayEdits.updated(listOf(later), 0, 3, "😐", emptyList(), null, MoodMeterChoice(feelings = listOf("proud"))).single()
        assertEquals("very_high", words.energy)
        assertEquals("zesty", words.quadrant)
        assertEquals(listOf("proud"), words.feelings)
        assertTrue(MoodDayEdits.meterUnchanged(later, 3, MoodMeterChoice(feelings = listOf("proud", "happy"))))

        // A known energy takes the unknown one's place; the unknown quadrant stays while no pick replaces it.
        val energy = MoodDayEdits.updated(listOf(later), 0, 3, "😐", emptyList(), null, MoodMeterChoice(MoodEnergy.LOW)).single()
        assertEquals("low", energy.energy)
        assertEquals("zesty", energy.quadrant)

        // A known pick between the new candidates replaces the unknown quadrant.
        val picked = MoodDayEdits.updated(listOf(later), 0, 3, "😐", emptyList(), null, MoodMeterChoice(MoodEnergy.LOW, MoodQuadrant.DRAINED)).single()
        assertEquals("drained", picked.quadrant)

        // A known key the choice leaves out goes, as before: the sheet showed it.
        val known = dto("08:00", score = 3).copy(energy = "high", quadrant = "tense")
        val cleared = MoodDayEdits.updated(listOf(known), 0, 3, "😐", emptyList(), null, MoodMeterChoice()).single()
        assertNull(cleared.energy)
        assertNull(cleared.quadrant)
    }

    @Test
    fun `the Mood Meter is unchanged only when it would write what the entry holds`() {
        val current = dto("08:00", score = 3).copy(energy = "high", quadrant = "tense", feelings = listOf("anxious"))

        assertTrue(MoodDayEdits.meterUnchanged(current, 3, null))
        assertTrue(MoodDayEdits.meterUnchanged(current, 3, MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.TENSE, listOf("anxious"))))
        assertFalse(MoodDayEdits.meterUnchanged(current, 3, MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.CHARGED, listOf("anxious"))))
        assertFalse(MoodDayEdits.meterUnchanged(current, 3, MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.TENSE, emptyList())))
        // The face moved to a side: the pick would go.
        assertFalse(MoodDayEdits.meterUnchanged(current, 1, MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.TENSE, listOf("anxious"))))
    }

    @Test
    fun `an id-less entry is matched with its Mood Meter part too`() {
        val entries = listOf(
            dto("08:00", score = 3).copy(energy = "high", feelings = listOf("anxious")),
            dto("08:00", score = 3).copy(energy = "low", feelings = listOf("empty"))
        )
        // The second one, shown away from its place: alike but for its Mood Meter part, it is still found alone.
        val second = shown("08:00", score = 3, position = 0).copy(energy = "low", feelings = listOf("empty"))

        assertEquals(1, MoodEntryMatch.indexIn(entries, second))
    }

    // --- The energy a quick log gives (v14, MM4) ---

    @Test
    fun `a quick log's energy changes the energy only`() {
        val written = MoodEntryDto("21:00", 4, "Good", listOf("walk"), "a line", "4b763afe", feelings = listOf("cozy"))

        val changed = MoodDayEdits.withEnergy(written, MoodEnergy.LOW)

        assertEquals(written.copy(energy = "low"), changed)
    }

    @Test
    fun `a pick carries over while it is still one, and goes once the energy decides`() {
        val okay = MoodEntryDto("21:00", 3, "Okay", energy = "medium", quadrant = "tense", id = "4b763afe")
        assertEquals("tense", MoodDayEdits.withEnergy(okay, MoodEnergy.HIGH).quadrant)
        assertNull(MoodDayEdits.withEnergy(okay, MoodEnergy.LOW).quadrant)

        val good = MoodEntryDto("21:00", 4, "Good", energy = "medium", quadrant = "calm", id = "4b763afe")
        assertNull(MoodDayEdits.withEnergy(good, MoodEnergy.HIGH).quadrant)
        assertEquals("calm", MoodDayEdits.withEnergy(good, MoodEnergy.MEDIUM).quadrant)
    }

    @Test
    fun `a quadrant key this version doesn't know stays as written`() {
        val written = MoodEntryDto("21:00", 4, "Good", energy = "medium", quadrant = "zesty", id = "4b763afe")

        assertEquals(written.copy(energy = "low"), MoodDayEdits.withEnergy(written, MoodEnergy.LOW))
    }

    @Test
    fun `the energy a check-in already has leaves it as written`() {
        val written = MoodEntryDto("21:00", 2, "Bad", energy = "high", quadrant = null, id = "4b763afe")

        assertSame(written, MoodDayEdits.withEnergy(written, MoodEnergy.HIGH))
    }

    @Test
    fun `a quick log's energy carries the quadrant as the sheet carries it on an energy change`() {
        val energies = listOf(null, "low", "medium", "high", "turbo")
        val quadrants = listOf(null, "charged", "calm", "tense", "drained")
        for (score in 1..5) for (before in energies) for (quadrant in quadrants) for (energy in MoodEnergy.entries) {
            val written = MoodEntryDto("21:00", score, "x", listOf("walk"), "a line", "4b763afe", before, quadrant, listOf("cozy"))
            val changed = MoodDayEdits.withEnergy(written, energy)
            val case = "score $score, $before → ${energy.key}, $quadrant"
            if (before == energy.key) {
                assertSame(case, written, changed)
                continue
            }
            // The quadrant the sheet shows for that check-in, carried as its energy page carries it (MM3).
            val shown = MoodMeter.quadrantOf(score, MoodEnergy.fromKey(before), MoodQuadrant.fromKey(quadrant))
            assertEquals(case, MoodSheetSteps.carriedPick(score, energy, shown)?.key, changed.quadrant)
            assertEquals(case, written.copy(energy = energy.key, quadrant = changed.quadrant), changed)
        }
    }
}
