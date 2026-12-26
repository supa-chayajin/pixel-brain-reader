package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the Mood widget's sheet adds to the check-in its tap wrote (15.0). */
class MoodQuickDetailsTest {

    private val bare = MoodEntry(time = "14:05", score = 4, label = "🙂", activities = emptyList(), note = null, id = "m1")
    private val full = bare.copy(activities = listOf("Work"), note = "First", energy = "high", quadrant = "charged", feelings = listOf("joyful"))

    @Test
    fun `a bare check-in takes all the sheet picked`() {
        val meter = MoodMeterChoice(MoodEnergy.LOW, MoodQuadrant.CALM, listOf("calm"))
        assertEquals(
            MoodQuickDetails.Details(5, listOf("Sport"), "A walk", meter),
            MoodQuickDetails.of(bare, score = 5, activities = listOf("Sport"), note = " A walk ", meter = meter)
        )
    }

    @Test
    fun `a sheet left untouched changes nothing, on a bare check-in or a complete one`() {
        val untouched = MoodMeterChoice(null, null, emptyList())
        listOf(untouched, null).forEach { meter ->
            val ofBare = MoodQuickDetails.of(bare, 4, emptyList(), "", meter)
            assertEquals(MoodQuickDetails.Details(4, emptyList(), null, untouched), ofBare)
            assertNull(ofBare.note)

            val ofFull = MoodQuickDetails.of(full, 4, emptyList(), "  ", meter)
            assertEquals(listOf("Work"), ofFull.activities)
            assertEquals("First", ofFull.note)
            assertEquals(MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.CHARGED, listOf("joyful")), ofFull.meter)
        }
    }

    @Test
    fun `a second sheet on the same check-in joins what the first one left`() {
        val details = MoodQuickDetails.of(full, 4, listOf("Work", "Sport"), "Second", MoodMeterChoice(MoodEnergy.LOW, null, listOf("joyful", "calm")))
        assertEquals(listOf("Work", "Sport"), details.activities)
        assertEquals("First\nSecond", details.note)
        // A new energy takes the old one's place; the quadrant the sheet left open is the check-in's.
        assertEquals(MoodMeterChoice(MoodEnergy.LOW, MoodQuadrant.CHARGED, listOf("joyful", "calm")), details.meter)
        // The same note twice is said once.
        assertEquals("First", MoodQuickDetails.of(full, 4, emptyList(), "First", null).note)
    }
}
