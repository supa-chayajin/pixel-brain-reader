package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        d2 to listOf("Lyon · Saint-Jean", "Le Mans"),
        d3 to listOf("Tokyo", "Montréal", "Paris · Le Marais")
    )

    @Test
    fun `a place the notes list, after a word that puts someone there, in English or French`() {
        assertEquals(PlaceQuestion.Match("Tokyo", listOf(d3, d1), mapOf(d3 to known.getValue(d3), d1 to known.getValue(d1))),
            PlaceQuestion.match("What was I thinking in Tokyo?", known))
        assertEquals("Lyon", PlaceQuestion.match("Qu'est-ce que j'ai fait à Lyon ?", known)?.place)
        // "à" typed without its accent, a city typed in lower case.
        assertEquals("Lyon", PlaceQuestion.match("qu'ai-je pensé a lyon", known)?.place)
        assertEquals("Montréal", PlaceQuestion.match("what did I eat in Montreal?", known)?.place)
        assertEquals(listOf(d2), PlaceQuestion.match("je suis allé où, à Lyon ?", known)?.days)
    }

    @Test
    fun `an article between, a neighbourhood, a hyphen typed as a space`() {
        assertEquals("Le Mans", PlaceQuestion.match("Mes journées au Mans ?", known)?.place)
        assertEquals("Le Mans", PlaceQuestion.match("what did I do at Le Mans?", known)?.place)
        assertEquals("Le Marais", PlaceQuestion.match("What did I do in the Marais?", known)?.place)
        assertEquals("Saint-Jean", PlaceQuestion.match("j'ai fait quoi à saint jean ?", known)?.place)
        assertEquals("Shibuya", PlaceQuestion.match("j'ai eu une idée vers Shibuya", known)?.place)
    }

    @Test
    fun `no cue, an unknown place, or a name inside a longer word is no place question`() {
        assertNull(PlaceQuestion.match("Tokyo is big", known))
        assertNull(PlaceQuestion.match("What did I do in Berlin?", known))
        assertNull(PlaceQuestion.match("what did I think in Tokyoites' words", known))
        assertNull(PlaceQuestion.match("what was I thinking?", emptyMap()))
        // A name too short to stand for a place.
        assertNull(PlaceQuestion.match("I was in a meeting", mapOf(d1 to listOf("A"))))
    }

    @Test
    fun `only a question about my own time there reads the days, any other asks the notes (R46)`() {
        listOf(
            "What did I do in Tokyo?", "when I was in Tokyo", "Have I been happy in Tokyo?", "What I've seen in Tokyo",
            "my days in Tokyo", "What did we eat in Tokyo?", "our trip to Tokyo",
            "Qu'est-ce que j'ai fait à Tokyo ?", "Qu'ai-je pensé à Tokyo ?", "Quand j'étais à Tokyo",
            "Je suis allée où, à Tokyo ?", "Comment je me sentais à Tokyo ?", "Mes journées à Tokyo", "mon séjour à Tokyo",
            "Qu'est-ce qu'on a mangé à Tokyo ?", "Nos vacances à Tokyo", "Qu'avons-nous vu à Tokyo ?"
        ).forEach { assertEquals(it, "Tokyo", PlaceQuestion.match(it, known)?.place) }

        listOf(
            "Who's my dentist in Tokyo?", "Should I book a hotel in Tokyo?", "Where can I eat in Tokyo?",
            "What's on in Tokyo this weekend?", "Should I read the guide in Tokyo?",
            "Quel est mon dentiste à Tokyo ?", "Où manger à Tokyo ?", "Quel temps fait-il à Tokyo ?"
        ).forEach {
            assertFalse(it, PlaceQuestion.aboutOwnTime(it))
            assertNull(it, PlaceQuestion.match(it, known))
        }
    }

    @Test
    fun `the longest name found wins`() {
        val cities = mapOf(d1 to listOf("York"), d2 to listOf("New York"))
        assertEquals("New York", PlaceQuestion.match("my week in New York", cities)?.place)
        assertEquals("York", PlaceQuestion.match("my week at York", cities)?.place)
    }

    @Test
    fun `the context heads each day with its places and shares the budget, the prompt is French and ends with the directive`() {
        val match = PlaceQuestion.match("what did I do in Tokyo?", known)!!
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
