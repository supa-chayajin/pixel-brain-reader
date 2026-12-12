package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Mood Meter's rules (v14, MM1; the owner's A13 and Q2 of 12 December 2026). */
class MoodMeterTest {

    @Test
    fun `the keys written in the day files never change`() {
        assertEquals(listOf("low", "medium", "high"), MoodEnergy.entries.map { it.key })
        assertEquals(listOf("charged", "calm", "tense", "drained"), MoodQuadrant.entries.map { it.key })
    }

    @Test
    fun `keys read back with case and spaces aside, and an unknown one is none`() {
        MoodEnergy.entries.forEach { assertEquals(it, MoodEnergy.fromKey(it.key)) }
        MoodQuadrant.entries.forEach { assertEquals(it, MoodQuadrant.fromKey(it.key)) }
        assertEquals(MoodEnergy.HIGH, MoodEnergy.fromKey(" High "))
        assertEquals(MoodQuadrant.CALM, MoodQuadrant.fromKey("CALM"))
        listOf(null, "", " ", "very high", "2").forEach { assertNull(it, MoodEnergy.fromKey(it)) }
        listOf(null, "", "zesty").forEach { assertNull(it, MoodQuadrant.fromKey(it)) }
    }

    @Test
    fun `each quadrant is one side of the face and one side of the energy`() {
        assertEquals(listOf(true, true, false, false), MoodQuadrant.entries.map { it.pleasant })
        assertEquals(
            listOf(MoodEnergy.HIGH, MoodEnergy.LOW, MoodEnergy.HIGH, MoodEnergy.LOW),
            MoodQuadrant.entries.map { it.energy }
        )
    }

    @Test
    fun `a face and an energy on one side name one quadrant`() {
        assertEquals(MoodQuadrant.CHARGED, MoodMeter.quadrantFor(5, MoodEnergy.HIGH))
        assertEquals(MoodQuadrant.CHARGED, MoodMeter.quadrantFor(4, MoodEnergy.HIGH))
        assertEquals(MoodQuadrant.CALM, MoodMeter.quadrantFor(4, MoodEnergy.LOW))
        assertEquals(MoodQuadrant.TENSE, MoodMeter.quadrantFor(1, MoodEnergy.HIGH))
        assertEquals(MoodQuadrant.TENSE, MoodMeter.quadrantFor(2, MoodEnergy.HIGH))
        assertEquals(MoodQuadrant.DRAINED, MoodMeter.quadrantFor(2, MoodEnergy.LOW))
        // In between: the neutral face, a medium energy, a skipped one.
        assertNull(MoodMeter.quadrantFor(3, MoodEnergy.HIGH))
        assertNull(MoodMeter.quadrantFor(5, MoodEnergy.MEDIUM))
        assertNull(MoodMeter.quadrantFor(1, null))
    }

    @Test
    fun `in between, the quadrants on offer are the ones it sits between`() {
        // Q2: the two neighbours; the four for the neutral face with a medium energy. A skipped energy counts as medium.
        assertEquals(listOf(MoodQuadrant.CHARGED, MoodQuadrant.CALM), MoodMeter.candidates(5, MoodEnergy.MEDIUM))
        assertEquals(listOf(MoodQuadrant.CHARGED, MoodQuadrant.CALM), MoodMeter.candidates(4, null))
        assertEquals(listOf(MoodQuadrant.TENSE, MoodQuadrant.DRAINED), MoodMeter.candidates(2, MoodEnergy.MEDIUM))
        assertEquals(listOf(MoodQuadrant.CHARGED, MoodQuadrant.TENSE), MoodMeter.candidates(3, MoodEnergy.HIGH))
        assertEquals(listOf(MoodQuadrant.CALM, MoodQuadrant.DRAINED), MoodMeter.candidates(3, MoodEnergy.LOW))
        assertEquals(MoodQuadrant.entries, MoodMeter.candidates(3, MoodEnergy.MEDIUM))
        assertEquals(MoodQuadrant.entries, MoodMeter.candidates(3, null))
        // On one side: that quadrant alone.
        assertEquals(listOf(MoodQuadrant.DRAINED), MoodMeter.candidates(1, MoodEnergy.LOW))
    }

    @Test
    fun `every face and energy offers one, two or four quadrants, and one only when it names it`() {
        val energies = listOf(null) + MoodEnergy.entries
        for (score in 1..5) for (energy in energies) {
            val sided = score != 3
            val strong = energy == MoodEnergy.LOW || energy == MoodEnergy.HIGH
            val expected = when {
                sided && strong -> 1
                sided || strong -> 2
                else -> 4
            }
            val offered = MoodMeter.candidates(score, energy)
            assertEquals("$score $energy", expected, offered.size)
            assertEquals("$score $energy", offered.singleOrNull(), MoodMeter.quadrantFor(score, energy))
        }
    }

    @Test
    fun `a check-in shows its derived quadrant, else its pick while that is a candidate`() {
        // The face and the energy win over any pick.
        assertEquals(MoodQuadrant.CALM, MoodMeter.quadrantOf(5, MoodEnergy.LOW, MoodQuadrant.TENSE))
        // In between: the pick, while it is one of the quadrants on offer.
        assertEquals(MoodQuadrant.CALM, MoodMeter.quadrantOf(3, MoodEnergy.LOW, MoodQuadrant.CALM))
        assertNull(MoodMeter.quadrantOf(3, MoodEnergy.LOW, MoodQuadrant.CHARGED))
        assertNull(MoodMeter.quadrantOf(3, MoodEnergy.LOW, null))
        // As the screens read a check-in: a key this version doesn't know counts as none.
        val entry = MoodEntry("09:00", 3, "😐", emptyList(), energy = "low", quadrant = "drained")
        assertEquals(MoodQuadrant.DRAINED, MoodMeter.quadrantOf(entry))
        assertNull(MoodMeter.quadrantOf(entry.copy(quadrant = "zesty")))
        assertEquals(MoodQuadrant.CHARGED, MoodMeter.quadrantOf(entry.copy(score = 5, energy = "HIGH", quadrant = null)))
    }

    @Test
    fun `only a pick between quadrants is written`() {
        // Derivable: never written.
        assertNull(MoodMeter.storedQuadrant(5, MoodEnergy.HIGH, MoodQuadrant.CHARGED))
        assertEquals(MoodQuadrant.CHARGED, MoodMeter.storedQuadrant(3, MoodEnergy.HIGH, MoodQuadrant.CHARGED))
        // Not on offer for that face and energy.
        assertNull(MoodMeter.storedQuadrant(3, MoodEnergy.HIGH, MoodQuadrant.CALM))
        assertNull(MoodMeter.storedQuadrant(4, MoodEnergy.MEDIUM, null))
    }

    @Test
    fun `feelings are written trimmed, without blanks, each once, in their order`() {
        assertEquals(listOf("excited", "proud"), MoodMeter.cleanFeelings(listOf(" excited", "", "proud", "excited ", "  ")))
        assertEquals(emptyList<String>(), MoodMeter.cleanFeelings(emptyList()))
    }

    @Test
    fun `a face out of the usual range keeps its side`() {
        // A hand-edited score: below 1 counts as unpleasant, above 5 as pleasant.
        assertEquals(false, MoodMeter.pleasantness(0))
        assertEquals(true, MoodMeter.pleasantness(7))
        assertNull(MoodMeter.pleasantness(3))
    }
}
