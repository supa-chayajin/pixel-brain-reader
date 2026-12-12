package cloud.wafflecommons.pixelbrainreader.data.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Mood Meter's vocabulary (v14, MM2; the owner's Q3, Q4 and Q12 of 12 December 2026). */
class MoodFeelingsTest {

    @Test
    fun `six words a quadrant, in the owner's order, keys never renamed`() {
        assertEquals(listOf("excited", "motivated", "proud", "happy", "focused", "inspired"), MoodFeelings.of(MoodQuadrant.CHARGED).map { it.key })
        assertEquals(listOf("relaxed", "content", "grateful", "peaceful", "cozy", "relieved"), MoodFeelings.of(MoodQuadrant.CALM).map { it.key })
        assertEquals(listOf("anxious", "stressed", "frustrated", "angry", "overwhelmed", "worried"), MoodFeelings.of(MoodQuadrant.TENSE).map { it.key })
        assertEquals(listOf("exhausted", "down", "disappointed", "empty", "unmotivated", "melancholic"), MoodFeelings.of(MoodQuadrant.DRAINED).map { it.key })
        assertEquals(MoodQuadrant.entries.size * MoodFeelings.PER_QUADRANT, MoodFeelings.ALL.size)
    }

    @Test
    fun `keys are unique lowercase words, labels their English word`() {
        val keys = MoodFeelings.ALL.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        MoodFeelings.ALL.forEach { word ->
            assertTrue(word.key, word.key.all { it in 'a'..'z' })
            assertEquals(word.key, word.key.replaceFirstChar { it.uppercaseChar() }, word.label)
        }
    }

    @Test
    fun `each word has the French noun the owner chose`() {
        assertEquals(
            listOf(
                "enthousiasme", "motivation", "fierté", "bonheur", "concentration", "inspiration",
                "détente", "contentement", "gratitude", "paix", "bien-être", "soulagement",
                "anxiété", "stress", "frustration", "colère", "surcharge", "inquiétude",
                "épuisement", "déprime", "déception", "vide", "démotivation", "mélancolie"
            ),
            MoodFeelings.ALL.map { it.noun }
        )
    }

    @Test
    fun `a key reads back with case and spaces aside, an unknown one is none`() {
        assertEquals("cozy", MoodFeelings.byKey(" Cozy ")?.key)
        assertNull(MoodFeelings.byKey("zesty"))
        assertNull(MoodFeelings.byKey(null))
    }

    @Test
    fun `a check-in offers its quadrant's words, none without a quadrant`() {
        assertEquals(MoodFeelings.of(MoodQuadrant.TENSE), MoodFeelings.offered(MoodQuadrant.TENSE))
        assertEquals(emptyList<MoodFeeling>(), MoodFeelings.offered(null))
    }

    @Test
    fun `labels show an unknown key as written, nouns leave it out`() {
        val keys = listOf("anxious", " zesty ", "", "Relieved")
        assertEquals(listOf("Anxious", "zesty", "Relieved"), MoodFeelings.labels(keys))
        assertEquals(listOf("anxiété", "soulagement"), MoodFeelings.nouns(keys))
    }

    @Test
    fun `the energies and quadrants have their English names`() {
        assertEquals(listOf("Low", "Medium", "High"), MoodEnergy.entries.map { MoodFeelings.label(it) })
        assertEquals(listOf("Charged", "Calm", "Tense", "Drained"), MoodQuadrant.entries.map { MoodFeelings.label(it) })
    }
}
