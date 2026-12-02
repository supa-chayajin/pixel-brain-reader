package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayDocument
import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * "Days like today" in the chat (Days like this, 13.6, SB4): the question, French or English, then
 * the French context and prompt the answer reads (settled decision #5). The question is lowercased
 * before matching and the boundaries are explicit, so the JVM's tests and Android's ICU engine agree
 * (never `\b` nor `(?U)`). Pure.
 */
object DaysLikeQuestion {

    /** The context's length at most, as the notes' retrieval budgets it: room left in Nano's window. */
    const val BUDGET_CHARS = 3_000

    private const val B = "(?<![\\p{L}\\p{N}])"
    private const val E = "(?![\\p{L}\\p{N}])"
    private const val TODAY_FR = "(?:aujourd'hui|aujourd’hui|celle-ci|celui-ci|ce jour|cette journée|celle d'aujourd'hui|celle d’aujourd’hui)"
    /** After a bare "this", a word of time makes it a period ("this time last year", "this week"), never today. */
    private const val PERIOD_EN = "(?:time|week|weekend|month|year|morning|afternoon|evening|night|past|season|summer|winter|spring|autumn|fall)"
    private const val TODAY_EN = "(?:today|this one|this day|this(?!\\s+$PERIOD_EN$E))"

    private val PATTERNS = listOf(
        // "des jours comme aujourd'hui", "une journée semblable à celle-ci", "jours pareils à aujourd'hui"
        Regex("$B(?:jours?|journées?) (?:comme|semblables? (?:à|a)|similaires? (?:à|a)|pareil(?:le)?s? (?:à|a)) $TODAY_FR"),
        // "les journées qui ressemblent à aujourd'hui", "jours ressemblant à celui-ci"
        Regex("$B(?:jours?|journées?) (?:qui )?ressembl\\p{L}* (?:à|a) $TODAY_FR"),
        // "days like today", "a day like this one", "days similar to today", "days resembling this"
        Regex("${B}days? (?:like|similar to|resembling) $TODAY_EN$E"),
        // "similar days to today", "comparable days as today"
        Regex("$B(?:similar|comparable) days? (?:to|as) today$E")
    )

    private val FRENCH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH)

    fun matches(question: String): Boolean {
        val text = question.lowercase(Locale.ROOT)
        return PATTERNS.any { it.containsMatchIn(text) }
    }

    /**
     * Today, then each similar day, as the model reads them: French, the public facts only (a day's
     * facts never hold a private note's text), the mood and health left out under screen-share safe
     * ([hideHealth]); [budget] shared between them.
     */
    fun context(today: DayFacts, days: List<DayFacts>, hideHealth: Boolean, budget: Int = BUDGET_CHARS): String {
        val share = budget / (days.size + 1)
        val parts = listOf("[Aujourd'hui]\n" + describe(today, hideHealth).take(share)) +
            days.map { "[Journée du ${frenchDay(it.day)}]\n" + describe(it, hideHealth).take(share) }
        return parts.joinToString("\n\n")
    }

    /** One day's facts and writing; the mood, its notes and the health figures left out when [hideHealth]. */
    fun describe(facts: DayFacts, hideHealth: Boolean): String {
        val shown = if (hideHealth) {
            facts.copy(moodAverage = null, moodTags = emptyList(), moodNotes = emptyList(), sleepMinutes = null, steps = null)
        } else {
            facts
        }
        return listOf(DayDocument.header(shown), DayDocument.body(shown))
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .ifBlank { "(rien d'écrit ce jour-là)" }
    }

    /** "jeudi 12 novembre 2026". */
    fun frenchDay(day: LocalDate): String =
        day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.FRENCH) + " " + FRENCH_DAY.format(day)

    /** The question as Nano gets it: what the days share with today, and what to take from them. */
    fun ask(question: String): String =
        "$question\n\nVoici aujourd'hui puis les journées passées qui lui ressemblent le plus dans mes notes. " +
            "Dis en quelques lignes ce que ces journées ont en commun avec aujourd'hui et ce qui s'y est passé, " +
            "puis ce que je peux en retenir pour aujourd'hui. Ne cite que ce que ces journées contiennent.\n\n" +
            AiLanguage.DIRECTIVE
}
