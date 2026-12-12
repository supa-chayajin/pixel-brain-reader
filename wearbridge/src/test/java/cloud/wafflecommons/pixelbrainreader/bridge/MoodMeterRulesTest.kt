package cloud.wafflecommons.pixelbrainreader.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.CALM
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.CHARGED
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.DRAINED
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.HIGH
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.LOW
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.MEDIUM
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules.TENSE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoodMeterRulesTest {

    @Test
    fun `a face and an energy on a side name one quadrant`() {
        for (score in 4..5) {
            assertEquals(CHARGED, MoodMeterRules.quadrantFor(score, HIGH))
            assertEquals(CALM, MoodMeterRules.quadrantFor(score, LOW))
        }
        for (score in 1..2) {
            assertEquals(TENSE, MoodMeterRules.quadrantFor(score, HIGH))
            assertEquals(DRAINED, MoodMeterRules.quadrantFor(score, LOW))
        }
    }

    @Test
    fun `in between, the plan's table says which quadrants are offered`() {
        assertEquals(listOf(CHARGED, CALM), MoodMeterRules.candidates(4, MEDIUM))
        assertEquals(listOf(TENSE, DRAINED), MoodMeterRules.candidates(2, MEDIUM))
        assertEquals(listOf(CHARGED, TENSE), MoodMeterRules.candidates(3, HIGH))
        assertEquals(listOf(CALM, DRAINED), MoodMeterRules.candidates(3, LOW))
        assertEquals(listOf(CHARGED, CALM, TENSE, DRAINED), MoodMeterRules.candidates(3, MEDIUM))
        assertNull(MoodMeterRules.quadrantFor(3, HIGH))
        assertNull(MoodMeterRules.quadrantFor(5, MEDIUM))
    }

    @Test
    fun `a skipped energy sits between, as medium does (Q14)`() {
        assertNull(MoodMeterRules.quadrantFor(5, null))
        assertEquals(listOf(CHARGED, CALM), MoodMeterRules.candidates(5, null))
        assertEquals(listOf(CHARGED, CALM, TENSE, DRAINED), MoodMeterRules.candidates(3, null))
        assertEquals(listOf(TENSE, DRAINED), MoodMeterRules.candidates(1, ""))
    }

    @Test
    fun `a derived quadrant is the only candidate`() {
        assertEquals(listOf(CALM), MoodMeterRules.candidates(4, LOW))
        assertEquals(listOf(TENSE), MoodMeterRules.candidates(1, HIGH))
    }

    @Test
    fun `keys are read whatever their case and spaces, and an unknown one is none`() {
        assertEquals(HIGH, MoodMeterRules.energyKey(" High "))
        assertEquals(CALM, MoodMeterRules.quadrantKey("CALM"))
        assertNull(MoodMeterRules.energyKey("intense"))
        assertNull(MoodMeterRules.quadrantKey("serene"))
        assertNull(MoodMeterRules.energyKey(null))
        assertEquals(CHARGED, MoodMeterRules.quadrantFor(5, "HIGH"))
        assertEquals(listOf(CHARGED, CALM), MoodMeterRules.candidates(5, "intense"))
    }

    @Test
    fun `a check-in shows its derived quadrant, else its pick while that is still a candidate`() {
        assertEquals(CALM, MoodMeterRules.quadrantOf(4, LOW, picked = CHARGED))
        assertEquals(CHARGED, MoodMeterRules.quadrantOf(4, MEDIUM, picked = CHARGED))
        assertEquals(CHARGED, MoodMeterRules.quadrantOf(4, MEDIUM, picked = " Charged"))
        assertNull(MoodMeterRules.quadrantOf(4, MEDIUM, picked = TENSE))
        assertNull(MoodMeterRules.quadrantOf(3, MEDIUM, picked = null))
        assertNull(MoodMeterRules.quadrantOf(3, MEDIUM, picked = "serene"))
    }

    @Test
    fun `only a pick between quadrants is written`() {
        assertNull(MoodMeterRules.storedQuadrant(4, LOW, picked = CALM))
        assertEquals(CALM, MoodMeterRules.storedQuadrant(4, MEDIUM, picked = CALM))
        assertEquals(DRAINED, MoodMeterRules.storedQuadrant(3, LOW, picked = DRAINED))
        assertNull(MoodMeterRules.storedQuadrant(3, LOW, picked = TENSE))
    }

    @Test
    fun `the keys are the phone's, in its order`() {
        assertEquals(listOf("low", "medium", "high"), MoodMeterRules.ENERGIES)
        assertEquals(listOf("charged", "calm", "tense", "drained"), MoodMeterRules.QUADRANTS)
    }
}
