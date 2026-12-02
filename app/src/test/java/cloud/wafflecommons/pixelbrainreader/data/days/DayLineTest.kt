package cloud.wafflecommons.pixelbrainreader.data.days

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class DayLineTest {

    private val day = LocalDate.of(2026, 11, 12)

    @Test
    fun `a moment, the first tags and the games make the line`() {
        val facts = DayFacts(
            day = day,
            note = DayNote(moments = listOf("- **Picnic** at [[20_Projects/Lake/Notes|the lake]]"), gratitude = listOf("Sun")),
            moodTags = listOf("outdoors", "family", "picnic", "reading"),
            games = listOf(DayGame("Starfall Odyssey", 90), DayGame("Pixel Farm", 30), DayGame("Moon Golf", 10))
        )
        assertEquals(
            "Picnic at the lake · outdoors, family, picnic · 🎮 Starfall Odyssey, Pixel Farm",
            DayLine.of(facts, hideHealth = false)
        )
    }

    @Test
    fun `the highlight falls back from moments to gratitude, mood notes, notes, ideas, scraps and tasks`() {
        val base = DayFacts(day = day)
        assertEquals("Sun", DayLine.highlight(base.copy(note = DayNote(gratitude = listOf("Sun"))), hideHealth = false))
        assertEquals("Calm", DayLine.highlight(base.copy(moodNotes = listOf("Calm")), hideHealth = false))
        assertEquals("First line", DayLine.highlight(base.copy(note = DayNote(notes = "\nFirst line\nSecond")), hideHealth = false))
        assertEquals("Bench", DayLine.highlight(base.copy(note = DayNote(ideas = "Bench")), hideHealth = false))
        assertEquals("Seeds", DayLine.highlight(base.copy(note = DayNote(scraps = listOf("Seeds"))), hideHealth = false))
        assertEquals("Water the plants", DayLine.highlight(base.copy(note = DayNote(tasks = listOf("- [ ] Water the plants"))), hideHealth = false))
        assertEquals(null, DayLine.highlight(base, hideHealth = false))
    }

    @Test
    fun `screen-share safe hides the mood's tags and notes and the health figures`() {
        val facts = DayFacts(day = day, moodTags = listOf("family"), moodNotes = listOf("Tired"), sleepMinutes = 440, steps = 9_240)
        assertEquals(DayLine.NOTHING, DayLine.of(facts, hideHealth = true))
        assertEquals("Tired · family", DayLine.of(facts, hideHealth = false))
    }

    @Test
    fun `a day with nothing written shows its sleep and steps, else says so`() {
        assertEquals("Slept 7 h 20 · 9,240 steps", DayLine.of(DayFacts(day = day, sleepMinutes = 440, steps = 9_240), hideHealth = false))
        assertEquals("Slept 6 h 05", DayLine.of(DayFacts(day = day, sleepMinutes = 365), hideHealth = false))
        assertEquals(DayLine.NOTHING, DayLine.of(DayFacts(day = day), hideHealth = false))
    }

    @Test
    fun `a long highlight is cut, and markdown is cleaned`() {
        val long = "word ".repeat(60)
        val line = DayLine.clean(long)
        assertEquals(DayLine.MAX_HIGHLIGHT_CHARS, line.length)
        assertEquals("Read Plan and the deck", DayLine.clean("* [x] Read [[Folder/Plan.md]] and [the deck](x.md)"))
    }

    @Test
    fun `the face follows the faces' thresholds`() {
        assertEquals(1, DayLine.moodScore(1.2))
        assertEquals(2, DayLine.moodScore(2.5))
        assertEquals(3, DayLine.moodScore(3.0))
        assertEquals(4, DayLine.moodScore(3.9))
        assertEquals(5, DayLine.moodScore(4.6))
    }
}
