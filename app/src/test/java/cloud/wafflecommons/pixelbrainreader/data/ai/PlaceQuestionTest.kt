package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Chat's place questions (15.0's EC, the owner's R44): which questions name a place, and what Nano reads. */
class PlaceQuestionTest {

    private val d1 = LocalDate.of(2026, 3, 1)
    private val d2 = LocalDate.of(2026, 4, 2)
    private val d3 = LocalDate.of(2026, 5, 3)
    private val known = mapOf(
        d1 to listOf("Tokyo · Shibuya"),
        d2 to listOf("Rouen · Saint-Sever", "Le Havre"),
        d3 to listOf("Tokyo", "Montréal", "Paris · Le Marais")
    )

    @Test
    fun `a place the notes list, after a word that puts someone there, in English or French`() {
        assertEquals(PlaceQuestion.Match("Tokyo", listOf(d3, d1), mapOf(d3 to known.getValue(d3), d1 to known.getValue(d1))),
            PlaceQuestion.match("What was I thinking in Tokyo?", known))
        assertEquals("Rouen", PlaceQuestion.match("Qu'est-ce que j'ai fait à Rouen ?", known)?.place)
        // "à" typed without its accent, a city typed without its accent.
        assertEquals("Rouen", PlaceQuestion.match("qu'ai-je pensé a rouen", known)?.place)
        assertEquals("Montréal", PlaceQuestion.match("what did I eat in Montreal?", known)?.place)
        assertEquals(listOf(d2), PlaceQuestion.match("je suis allé où, à Rouen ?", known)?.days)
    }

    @Test
    fun `an article between, a neighbourhood, a hyphen typed as a space`() {
        assertEquals("Le Havre", PlaceQuestion.match("Mes journées au Havre ?", known)?.place)
        assertEquals("Le Havre", PlaceQuestion.match("anything at Le Havre?", known)?.place)
        assertEquals("Le Marais", PlaceQuestion.match("What did I do in the Marais?", known)?.place)
        assertEquals("Saint-Sever", PlaceQuestion.match("et à saint sever ?", known)?.place)
        assertEquals("Shibuya", PlaceQuestion.match("une idée vers Shibuya", known)?.place)
    }

    @Test
    fun `no cue, an unknown place, or a name inside a longer word is no place question`() {
        assertNull(PlaceQuestion.match("Tokyo is big", known))
        assertNull(PlaceQuestion.match("What did I do in Berlin?", known))
        assertNull(PlaceQuestion.match("in Tokyoites' words", known))
        assertNull(PlaceQuestion.match("what was I thinking?", emptyMap()))
        // A name too short to stand for a place.
        assertNull(PlaceQuestion.match("I was in a meeting", mapOf(d1 to listOf("A"))))
    }

    @Test
    fun `the longest name found wins`() {
        val cities = mapOf(d1 to listOf("York"), d2 to listOf("New York"))
        assertEquals("New York", PlaceQuestion.match("a week in New York", cities)?.place)
        assertEquals("York", PlaceQuestion.match("a week at York", cities)?.place)
    }

    @Test
    fun `the context heads each day with its places and shares the budget, the prompt is French and ends with the directive`() {
        val match = PlaceQuestion.match("in Tokyo", known)!!
        val days = listOf(DayFacts(d3), DayFacts(d1))
        val context = PlaceQuestion.context(match, days, hideHealth = false, budget = 200)!!

        assertTrue(context, context.startsWith("[Journée du dimanche 3 mai 2026 — Tokyo, Montréal, Paris · Le Marais]"))
        assertTrue(context, context.contains("[Journée du dimanche 1 mars 2026 — Tokyo · Shibuya]"))
        assertTrue(context.length <= 200 + 2)
        assertNull(PlaceQuestion.context(match, emptyList(), hideHealth = false))

        val ask = PlaceQuestion.ask("What was I thinking in Tokyo?", "Tokyo")
        assertTrue(ask.startsWith("What was I thinking in Tokyo?"))
        assertTrue(ask.contains("passées à Tokyo"))
        assertTrue(ask.endsWith(AiLanguage.DIRECTIVE))
    }
}
