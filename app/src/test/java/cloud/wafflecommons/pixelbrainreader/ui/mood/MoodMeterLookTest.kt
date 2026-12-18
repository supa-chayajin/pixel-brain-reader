package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdit
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Mood tab's rows and the day's header say of the Mood Meter (v14, MM5; the owner's Q10 and Q19). */
class MoodMeterLookTest {

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun entry(
        score: Int,
        time: String = "14:05",
        energy: String? = null,
        quadrant: String? = null,
        feelings: List<String> = emptyList(),
        activities: List<String> = emptyList(),
        note: String? = null
    ) = MoodEntry(
        time = time, score = score, label = "", activities = activities, note = note,
        energy = energy, quadrant = quadrant, feelings = feelings
    )

    @Test
    fun `a check-in with a quadrant, an energy and words shows all three, and TalkBack reads them after the score`() {
        val checkIn = entry(4, energy = "low", feelings = listOf("relaxed", "grateful"), note = "Slept well")

        assertEquals("Calm · Low energy", MoodMeterLook.line(checkIn))
        assertEquals(listOf("Relaxed", "Grateful"), MoodMeterLook.words(checkIn))
        assertEquals(
            "14:05, Good, 4 out of 5, Calm, Low energy, Relaxed, Grateful, Walk, Home, note: Slept well",
            MoodMeterLook.rowDescription(checkIn, "Good", listOf("Walk", "Home"))
        )
    }

    @Test
    fun `an energy without a quadrant shows the energy alone`() {
        // A neutral face with medium energy sits between all four quadrants, and none was picked.
        val neutral = entry(3, energy = "medium")
        assertEquals("Medium energy", MoodMeterLook.line(neutral))
        assertEquals("14:05, Okay, 3 out of 5, Medium energy", MoodMeterLook.rowDescription(neutral, "Okay", emptyList()))
        // An unpleasant face with medium energy sits between Tense and Drained.
        assertEquals("Medium energy", MoodMeterLook.line(entry(2, energy = "MEDIUM ")))
    }

    @Test
    fun `a picked quadrant with the energy skipped shows the quadrant alone`() {
        val picked = entry(4, quadrant = "charged")

        assertEquals("Charged", MoodMeterLook.line(picked))
        assertEquals("14:05, Good, 4 out of 5, Charged", MoodMeterLook.rowDescription(picked, "Good", emptyList()))
        // A pick between two, with the energy that left it between them.
        assertEquals("Tense · High energy", MoodMeterLook.line(entry(3, energy = "high", quadrant = "tense")))
    }

    @Test
    fun `a check-in without a Mood Meter part shows nothing new and reads as before`() {
        val plain = entry(3, time = "20:15", activities = listOf("Walk"), note = "Long day")

        assertNull(MoodMeterLook.line(plain))
        assertEquals(emptyList<String>(), MoodMeterLook.words(plain))
        // The row's description before v14: time, word, score, tags, note.
        assertEquals("20:15, Okay, 3 out of 5, Walk, Home, note: Long day", MoodMeterLook.rowDescription(plain, "Okay", listOf("Walk", "Home")))
        // A blank note is left out, as before.
        assertEquals("20:15, Okay, 3 out of 5", MoodMeterLook.rowDescription(plain.copy(note = " "), "Okay", emptyList()))
    }

    @Test
    fun `a word this version doesn't know shows as written, while an unknown energy or quadrant counts as none`() {
        val newer = entry(3, energy = "sideways", quadrant = "elated", feelings = listOf("relaxed", "serene"))

        assertEquals(listOf("Relaxed", "serene"), MoodMeterLook.words(newer))
        assertNull(MoodMeterLook.line(newer))
        assertEquals("14:05, Okay, 3 out of 5, Relaxed, serene", MoodMeterLook.rowDescription(newer, "Okay", emptyList()))
    }

    @Test
    fun `a pick the face and the energy rule out gives way to the quadrant they name`() {
        // A 5 with low energy is Calm whatever was picked (MoodMeter.quadrantOf).
        assertEquals("Calm · Low energy", MoodMeterLook.line(entry(5, energy = "low", quadrant = "tense")))
    }

    @Test
    fun `a day's look is the quadrant most check-ins fall in and the words named most, by their labels`() {
        val entries = listOf(
            entry(5, time = "08:00", energy = "high", feelings = listOf("excited")), // charged
            entry(4, time = "12:00", energy = "low", feelings = listOf("relaxed", "grateful")), // calm
            entry(4, time = "18:00", energy = "low", feelings = listOf("relaxed", "serene")) // calm
        )
        val day = MoodMeterLook.day(entries)

        assertEquals(MoodQuadrant.CALM, day.quadrant)
        // Relaxed twice; the others once each, the one named later first. A word no word answers counts
        // and shows as written (15.0's MW: a typed word is a key like any other).
        assertEquals(listOf("Relaxed", "serene", "Grateful"), day.topWords)
        // The owner's typed word shows by its label.
        val serene = (MeterWordEdits.replace(MeterWords.BUILT_IN, "content", "Serene") as MeterWordEdit.Done).words
        assertEquals(listOf("Relaxed", "Serene", "Grateful"), MoodMeterLook.day(entries, serene).topWords)
    }

    @Test
    fun `a day without a quadrant or a word keeps the header as it was`() {
        assertEquals(MoodMeterLook.DayLook(null, emptyList()), MoodMeterLook.day(emptyList()))
        assertEquals(MoodMeterLook.DayLook(null, emptyList()), MoodMeterLook.day(listOf(entry(3), entry(4, time = "16:00"))))
    }

    @Test
    fun `on a toned row the tag line's neutral text stays readable, the dark theme's blended tone included`() {
        // MoodTagLine writes a name no tag answers to in onSurfaceVariant, whatever the row's colour.
        val schemes = listOf(
            lightColorScheme(),
            darkColorScheme(),
            // The API 37 emulator's light tertiary container in a dark theme: Charged takes the blended tone.
            darkColorScheme(tertiaryContainer = Color(0xFFEADDFF), onTertiaryContainer = Color(0xFF21005D))
        )
        for (scheme in schemes) {
            MoodQuadrant.entries.forEach { quadrant ->
                val tone = MoodQuadrantTones.of(quadrant, scheme)
                assertTrue("$quadrant", contrast(tone.container, scheme.onSurfaceVariant) >= 4.5f)
            }
        }
    }

    @Test
    fun `the header's heading names what it shows`() {
        assertEquals("Today's top tags", MoodMeterLook.topHeading(hasTags = true, hasWords = false))
        assertEquals("Today's top words", MoodMeterLook.topHeading(hasTags = false, hasWords = true))
        assertEquals("Today's top tags and words", MoodMeterLook.topHeading(hasTags = true, hasWords = true))
        assertNull(MoodMeterLook.topHeading(hasTags = false, hasWords = false))
        // A past daily note in the reader: no "Today's".
        assertEquals("Top tags", MoodMeterLook.topHeading(hasTags = true, hasWords = false, isToday = false))
        assertEquals("Top words", MoodMeterLook.topHeading(hasTags = false, hasWords = true, isToday = false))
        assertEquals("Top tags and words", MoodMeterLook.topHeading(hasTags = true, hasWords = true, isToday = false))
        assertNull(MoodMeterLook.topHeading(hasTags = false, hasWords = false, isToday = false))
    }
}
