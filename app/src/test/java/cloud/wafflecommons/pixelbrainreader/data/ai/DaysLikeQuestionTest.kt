package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.days.DayGame
import cloud.wafflecommons.pixelbrainreader.data.days.DayNote
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DaysLikeQuestionTest {

    @Test
    fun `French questions about days like today are found`() {
        listOf(
            "Quels jours comme aujourd'hui ai-je vécus ?",
            "Des journées semblables à celle-ci ?",
            "Montre-moi les journées similaires a aujourd’hui",
            "Quelles journées ressemblent à aujourd'hui ?",
            "Les jours qui ressemblaient à celui-ci",
            "Une JOURNÉE PAREILLE À AUJOURD'HUI ?"
        ).forEach { assertTrue(it, DaysLikeQuestion.matches(it)) }
    }

    @Test
    fun `English questions about days like today are found`() {
        listOf(
            "Show me days like today",
            "Was there a day like this one before?",
            "Days similar to today?",
            "Find similar days to today",
            "Days like this?",
            "DAYS LIKE THIS"
        ).forEach { assertTrue(it, DaysLikeQuestion.matches(it)) }
    }

    @Test
    fun `other questions are left to the notes' search`() {
        listOf(
            "Qu'ai-je fait aujourd'hui ?",
            "Combien de jours avant les vacances ?",
            "What did I write about holidays like Easter?",
            "il y a trois jours",
            "birthdays like today's party",
            "Today I'd like a summary of my days",
            // A bare "this" before a word of time is a period, never today (time travel or the notes answer it).
            "What was my day like this time last year?",
            "What were my days like this week?",
            "Were there other days like this weekend?",
            "My days like this past month"
        ).forEach { assertFalse(it, DaysLikeQuestion.matches(it)) }
    }

    private val today = DayFacts(
        day = LocalDate.of(2026, 12, 2),
        note = DayNote(moments = listOf("Jardin")),
        moodAverage = 4.0,
        moodTags = listOf("garden"),
        sleepMinutes = 420
    )
    private val past = DayFacts(
        day = LocalDate.of(2026, 11, 12),
        note = DayNote(moments = listOf("Jardin et soupe")),
        moodAverage = 4.4,
        sleepMinutes = 500,
        steps = 11_000,
        games = listOf(DayGame("Pixel Farm", 30))
    )

    @Test
    fun `the context reads today then each day, in French, with its date`() {
        val context = DaysLikeQuestion.context(today, listOf(past), hideHealth = false)
        assertTrue(context.startsWith("[Aujourd'hui]\nHumeur de la journée : bonne."))
        assertTrue(context.contains("[Journée du jeudi 12 novembre 2026]\nHumeur de la journée : excellente."))
        assertTrue(context.contains("Moments : Jardin et soupe"))
        assertTrue(context.contains("Jeu vidéo : Pixel Farm."))
    }

    @Test
    fun `screen-share safe keeps the mood and health out of the context`() {
        val context = DaysLikeQuestion.context(today, listOf(past), hideHealth = true)
        assertFalse(context.contains("Humeur"))
        assertFalse(context.contains("Sommeil"))
        assertFalse(context.contains("Activité"))
        assertFalse(context.contains("garden"))
        assertTrue(context.contains("Moments : Jardin et soupe"))
    }

    @Test
    fun `the Mood Meter reaches the context, and screen-share safe keeps it out too (MM5)`() {
        val onMeter = today.copy(moodQuadrant = MoodQuadrant.CALM, moodEnergies = listOf(MoodEnergy.LOW), moodWords = listOf("gratitude"))
        val shown = DaysLikeQuestion.context(onMeter, listOf(past), hideHealth = false)
        assertTrue(shown, shown.contains("Quadrant : Calme. Énergie : basse. Ressentis : gratitude."))

        val hidden = DaysLikeQuestion.context(onMeter, listOf(past), hideHealth = true)
        for (word in listOf("Quadrant", "Calme", "Énergie", "Ressentis", "gratitude")) assertFalse(word, hidden.contains(word))
        assertTrue(hidden.contains("Moments : Jardin"))
    }

    @Test
    fun `the context fits its budget, shared between the days`() {
        val long = DayFacts(day = LocalDate.of(2026, 10, 1), note = DayNote(notes = "mot ".repeat(2_000)))
        val context = DaysLikeQuestion.context(today, List(5) { long }, hideHealth = false)
        assertTrue(context.length <= DaysLikeQuestion.BUDGET_CHARS + 6 * 40)
    }

    @Test
    fun `a day with nothing to tell says so`() {
        assertEquals("(rien d'écrit ce jour-là)", DaysLikeQuestion.describe(DayFacts(day = LocalDate.of(2026, 1, 5)), hideHealth = false))
    }

    @Test
    fun `the prompt is French and ends with the directive`() {
        val asked = DaysLikeQuestion.ask("days like today?")
        assertTrue(asked.startsWith("days like today?\n\nVoici aujourd'hui"))
        assertTrue(asked.endsWith(AiLanguage.DIRECTIVE))
    }
}
