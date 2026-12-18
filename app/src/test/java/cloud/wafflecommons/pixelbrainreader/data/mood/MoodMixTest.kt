package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodMixTest {

    private fun entry(
        time: String,
        score: Int,
        energy: String? = null,
        quadrant: String? = null,
        feelings: List<String> = emptyList(),
        position: Int = -1
    ) = MoodEntry(
        time = time, score = score, label = "", activities = emptyList(),
        position = position, energy = energy, quadrant = quadrant, feelings = feelings
    )

    @Test
    fun `the mix counts each check-in's quadrant and energy, and the rest only in the total`() {
        val mix = MoodMix.of(
            listOf(
                entry("08:00", 5, energy = "high"), // charged
                entry("09:00", 4, energy = "low"), // calm
                entry("10:00", 4, energy = "low"), // calm
                entry("11:00", 2, energy = "high"), // tense
                entry("12:00", 3), // nothing
                entry("13:00", 3, energy = "medium"), // an energy, no quadrant
                entry("14:00", 3, energy = "medium", quadrant = "drained") // a pick among the four
            )
        )
        assertEquals(mapOf(MoodQuadrant.CHARGED to 1, MoodQuadrant.CALM to 2, MoodQuadrant.TENSE to 1, MoodQuadrant.DRAINED to 1), mix.quadrants)
        assertEquals(mapOf(MoodEnergy.HIGH to 2, MoodEnergy.LOW to 2, MoodEnergy.MEDIUM to 2), mix.energies)
        assertEquals(7, mix.checkIns)
        assertEquals(5, mix.placed)
        assertEquals(6, mix.withEnergy)
    }

    @Test
    fun `keys this version doesn't know, and a pick that is no longer a candidate, count as none`() {
        val mix = MoodMix.of(
            listOf(
                entry("08:00", 3, energy = "sideways"),
                entry("09:00", 3, quadrant = "elated"),
                // A 5 with low energy is Calm whatever was picked.
                entry("10:00", 5, energy = "low", quadrant = "tense")
            )
        )
        assertEquals(mapOf(MoodQuadrant.CALM to 1), mix.quadrants)
        assertEquals(mapOf(MoodEnergy.LOW to 1), mix.energies)
        assertEquals(3, mix.checkIns)
    }

    @Test
    fun `ranked is most first, a tie in the Meter's order, and the energies low to high`() {
        val mix = MoodMix.of(
            listOf(
                entry("08:00", 1, energy = "low"), // drained
                entry("09:00", 2, energy = "high"), // tense
                entry("10:00", 1, energy = "low"), // drained
                entry("11:00", 5, energy = "high"), // charged
                entry("12:00", 2, energy = "high") // tense
            )
        )
        assertEquals(
            listOf(MoodQuadrant.TENSE to 2, MoodQuadrant.DRAINED to 2, MoodQuadrant.CHARGED to 1),
            mix.ranked
        )
        assertEquals(listOf(MoodEnergy.LOW to 2, MoodEnergy.HIGH to 3), mix.energyRanked)
    }

    @Test
    fun `no check-in is the empty mix`() {
        assertEquals(MoodMix.Mix.EMPTY, MoodMix.of(emptyList()))
        assertTrue(MoodMix.Mix.EMPTY.ranked.isEmpty())
        assertEquals(0, MoodMix.Mix.EMPTY.placed)
    }

    @Test
    fun `the day's quadrant is the one most check-ins fall in`() {
        val day = listOf(
            entry("08:00", 4, energy = "low"), // calm
            entry("12:00", 2, energy = "high"), // tense
            entry("18:00", 4, energy = "low") // calm
        )
        assertEquals(MoodQuadrant.CALM, MoodMix.dominant(day))
    }

    @Test
    fun `a tie goes to the latest of the tied check-ins, whatever the list's order (Q19)`() {
        val day = listOf(
            entry("21:00", 2, energy = "high"), // tense, latest
            entry("19:00", 4, energy = "low"), // calm
            entry("08:00", 2, energy = "high"), // tense
            entry("07:00", 4, energy = "low") // calm
        )
        assertEquals(MoodQuadrant.TENSE, MoodMix.dominant(day))
        assertEquals(MoodQuadrant.TENSE, MoodMix.dominant(day.reversed()))
        // A later check-in with no quadrant settles nothing.
        assertEquals(MoodQuadrant.TENSE, MoodMix.dominant(day + entry("23:00", 3)))
    }

    @Test
    fun `at the same minute the later place in the day file is the latest`() {
        val day = listOf(
            entry("10:00", 5, energy = "high", position = 1), // charged, written second
            entry("10:00", 1, energy = "low", position = 0) // drained, written first
        )
        assertEquals(MoodQuadrant.CHARGED, MoodMix.dominant(day))
    }

    @Test
    fun `a day without a quadrant has none`() {
        assertNull(MoodMix.dominant(emptyList()))
        assertNull(MoodMix.dominant(listOf(entry("08:00", 3), entry("09:00", 4))))
    }

    @Test
    fun `the top words are most named first, once per check-in, a tie to the one named latest`() {
        val day = listOf(
            entry("08:00", 4, energy = "low", feelings = listOf("relaxed", "grateful", "relaxed")),
            entry("12:00", 4, energy = "low", feelings = listOf("grateful", "content")),
            entry("18:00", 5, energy = "high", feelings = listOf("Proud ", "excited"))
        )
        // grateful twice; then proud and excited (18:00, in that check-in's order) before content (12:00)
        // and relaxed (08:00).
        assertEquals(listOf("grateful", "proud", "excited"), MoodMix.topWords(day))
        assertEquals(listOf("grateful", "proud", "excited", "content", "relaxed"), MoodMix.topWords(day, max = 10))
    }

    @Test
    fun `every word named counts, a typed one's key included (15_0's MW)`() {
        val day = listOf(entry("08:00", 4, energy = "low", feelings = listOf(" Serene", "relaxed", " ")))
        assertEquals(listOf("serene", "relaxed"), MoodMix.topWords(day))
        assertTrue(MoodMix.topWords(day, max = 0).isEmpty())
        assertTrue(MoodMix.topWords(emptyList()).isEmpty())
    }

    @Test
    fun `chronological is by time, then place in the file, a new check-in last`() {
        val a = entry("09:00", 3, position = 2)
        val b = entry("08:00", 3, position = 5)
        val c = entry("09:00", 3, position = -1)
        val d = entry("09:00", 3, position = 0)
        assertEquals(listOf(b, d, a, c), MoodMix.chronological(listOf(a, b, c, d)))
    }
}
