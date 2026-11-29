package cloud.wafflecommons.pixelbrainreader.data.mood

import org.junit.Assert.assertEquals
import org.junit.Test

/** The owner's words for the five scores, kept on the device (13.5, MD14, default 15). */
class MoodScoreWordsTest {

    @Test
    fun `the defaults are Awful, Bad, Okay, Good, Great`() {
        assertEquals(listOf("Awful", "Bad", "Okay", "Good", "Great"), MoodScoreWords.DEFAULT.words)
        assertEquals("Awful", MoodScoreWords.DEFAULT.of(1))
        assertEquals("Okay", MoodScoreWords.DEFAULT.of(3))
        assertEquals("Great", MoodScoreWords.DEFAULT.of(5))
        // A score outside 1..5 is clamped.
        assertEquals("Awful", MoodScoreWords.DEFAULT.of(0))
        assertEquals("Great", MoodScoreWords.DEFAULT.of(9))
        assertEquals(MoodScoreWords.DEFAULT, MoodScoreWords.decode(null))
    }

    @Test
    fun `a blank word takes its default and a long one is cut`() {
        val typed = listOf("  Rough  ", "", "Fine", "x".repeat(30), "   ")
        val words = MoodScoreWords.cleaned(typed)
        assertEquals(listOf("Rough", "Bad", "Fine", "x".repeat(MoodScoreWords.MAX_LENGTH), "Great"), words.words)
        // A stored value is cleaned the same way.
        assertEquals(words, MoodScoreWords.decode(MoodScoreWords.encode(MoodScoreWords(typed))))
        // A face at the cut is never split in half.
        val faceAtTheCut = "a".repeat(MoodScoreWords.MAX_LENGTH - 1) + "🙂"
        assertEquals("a".repeat(MoodScoreWords.MAX_LENGTH - 1), MoodScoreWords.cleaned(listOf(faceAtTheCut, "b", "c", "d", "e")).of(1))
    }

    @Test
    fun `an unreadable or short value reads as the defaults`() {
        listOf(
            "",
            "   ",
            "not json",
            """{"words": ["a", "b", "c", "d", "e"]}""",
            """["One", "Two"]""",
            """["a", "b", "c", "d", "e", "f"]""",
            """[null, "b", "c", "d", "e"]"""
        ).forEach { assertEquals(it, MoodScoreWords.DEFAULT, MoodScoreWords.decode(it)) }
        assertEquals(MoodScoreWords.DEFAULT, MoodScoreWords.cleaned(listOf("Rough", "Fine")))
    }

    @Test
    fun `encode then decode gives the same words`() {
        val words = MoodScoreWords(listOf("Rough", "Low", "Fine", "Good \"day\"", "Great 🙂"))
        assertEquals(words, MoodScoreWords.decode(MoodScoreWords.encode(words)))
        assertEquals(MoodScoreWords.DEFAULT, MoodScoreWords.decode(MoodScoreWords.encode(MoodScoreWords.DEFAULT)))
    }
}
