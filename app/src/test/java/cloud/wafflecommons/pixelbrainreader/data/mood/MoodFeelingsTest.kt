package cloud.wafflecommons.pixelbrainreader.data.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Mood Meter's vocabulary (v14, MM2; the owner's Q3, Q4 and Q12 of 12 December 2026). */
class MoodFeelingsTest {

    @Test
    fun `six words a quadrant, in the owner's order, keys never renamed`() {
        assertEquals(listOf("excited", "motivated", "proud", "happy", "focused", "inspired"), MeterWords.BUILT_IN.of(MoodQuadrant.CHARGED).map { it.key })
        assertEquals(listOf("relaxed", "content", "grateful", "peaceful", "cozy", "relieved"), MeterWords.BUILT_IN.of(MoodQuadrant.CALM).map { it.key })
        assertEquals(listOf("anxious", "stressed", "frustrated", "angry", "overwhelmed", "worried"), MeterWords.BUILT_IN.of(MoodQuadrant.TENSE).map { it.key })
        assertEquals(listOf("exhausted", "down", "disappointed", "empty", "unmotivated", "melancholic"), MeterWords.BUILT_IN.of(MoodQuadrant.DRAINED).map { it.key })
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
        assertEquals("cozy", MeterWords.BUILT_IN.byKey(" Cozy ")?.key)
        assertNull(MeterWords.BUILT_IN.byKey("zesty"))
        assertNull(MeterWords.BUILT_IN.byKey(null))
    }

    @Test
    fun `a check-in offers its quadrant's words, none without a quadrant`() {
        assertEquals(MeterWords.BUILT_IN.of(MoodQuadrant.TENSE), MeterWords.BUILT_IN.offered(MoodQuadrant.TENSE))
        assertEquals(emptyList<MoodFeeling>(), MeterWords.BUILT_IN.offered(null))
    }

    @Test
    fun `labels show an unknown key as written, nouns leave it out`() {
        val keys = listOf("anxious", " zesty ", "", "Relieved")
        assertEquals(listOf("Anxious", "zesty", "Relieved"), MeterWords.BUILT_IN.labels(keys))
        assertEquals(listOf("anxiété", "soulagement"), MeterWords.BUILT_IN.nouns(keys))
    }

    @Test
    fun `a word written twice shows once`() {
        // A desktop edit: the same word in two spellings, and an unknown one with a trailing space.
        assertEquals(listOf("Cozy", "zesty"), MeterWords.BUILT_IN.labels(listOf("cozy", "Cozy", "zesty", "zesty ")))
    }

    @Test
    fun `the energies and quadrants have their English names`() {
        assertEquals(listOf("Low", "Medium", "High"), MoodEnergy.entries.map { MoodFeelings.label(it) })
        assertEquals(listOf("Charged", "Calm", "Tense", "Drained"), MoodQuadrant.entries.map { MoodFeelings.label(it) })
    }

    @Test
    fun `the quadrants and energies have the owner's French names (Q18)`() {
        assertEquals(listOf("Élan", "Calme", "Tension", "Fatigue"), MoodQuadrant.entries.map { MoodFeelings.noun(it) })
        assertEquals(listOf("énergie basse", "énergie moyenne", "énergie haute"), MoodEnergy.entries.map { MoodFeelings.noun(it) })
        assertEquals(listOf("basse", "moyenne", "haute"), MoodEnergy.entries.map { MoodFeelings.level(it) })
    }

    @Test
    fun `no quadrant's French name repeats one of the 24 words`() {
        val words = MoodFeelings.ALL.map { it.noun.lowercase() }.toSet()
        MoodQuadrant.entries.forEach { assertTrue(MoodFeelings.noun(it), MoodFeelings.noun(it).lowercase() !in words) }
    }
}
