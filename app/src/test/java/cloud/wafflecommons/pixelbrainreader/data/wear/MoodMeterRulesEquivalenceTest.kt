package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The watch asks the Mood Meter's steps with the bridge's copy of the rules (v14, WO3): it must point
 * where the phone's `MoodMeter` points for every face and energy, or the watch would ask "which is
 * closer?" when the phone derives a quadrant, and send picks the phone's writer drops.
 */
class MoodMeterRulesEquivalenceTest {

    private val scores = 1..5

    /** None (skipped), then every energy. */
    private val energies: List<MoodEnergy?> = listOf(null) + MoodEnergy.entries

    /** None, then every quadrant. */
    private val picks: List<MoodQuadrant?> = listOf(null) + MoodQuadrant.entries

    @Test
    fun `the bridge's keys are the phone's, in its order`() {
        assertEquals(MoodEnergy.entries.map { it.key }, MoodMeterRules.ENERGIES)
        assertEquals(MoodQuadrant.entries.map { it.key }, MoodMeterRules.QUADRANTS)
    }

    @Test
    fun `every face and energy names the quadrant the phone names`() {
        for (score in scores) {
            for (energy in energies) {
                assertEquals("$score $energy", MoodMeter.quadrantFor(score, energy)?.key, MoodMeterRules.quadrantFor(score, energy?.key))
            }
        }
    }

    @Test
    fun `every face and energy offers the quadrants the phone offers, in its order`() {
        for (score in scores) {
            for (energy in energies) {
                assertEquals(
                    "$score $energy",
                    MoodMeter.candidates(score, energy).map { it.key },
                    MoodMeterRules.candidates(score, energy?.key)
                )
            }
        }
    }

    @Test
    fun `every pick shows and is written as the phone shows and writes it`() {
        for (score in scores) {
            for (energy in energies) {
                for (pick in picks) {
                    val case = "$score $energy $pick"
                    assertEquals(case, MoodMeter.quadrantOf(score, energy, pick)?.key, MoodMeterRules.quadrantOf(score, energy?.key, pick?.key))
                    assertEquals(case, MoodMeter.storedQuadrant(score, energy, pick)?.key, MoodMeterRules.storedQuadrant(score, energy?.key, pick?.key))
                }
            }
        }
    }

    @Test
    fun `a key is read as the phone reads it`() {
        for (key in listOf("low", " Medium ", "HIGH", "", "intense", "calm", " Drained", "serene")) {
            assertEquals(key, MoodEnergy.fromKey(key)?.key, MoodMeterRules.energyKey(key))
            assertEquals(key, MoodQuadrant.fromKey(key)?.key, MoodMeterRules.quadrantKey(key))
        }
    }
}
