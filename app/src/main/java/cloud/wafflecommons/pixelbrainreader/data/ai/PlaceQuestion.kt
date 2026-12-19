package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceName
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Chat's place questions (15.0's EC, the owner's R44): "what was I thinking in Tokyo?", "qu'est-ce
 * que j'ai fait à Lyon ?" read the days the daily notes spent in that place. A question is one when
 * it asks about my own time there (the owner's R46, [aboutOwnTime]) and names a place the notes list,
 * a city or a neighbourhood ("Marseille · Le Panier" gives both), right after a word that puts
 * someone there ("in", "at", "à", "en", "au", "dans"…), an article allowed between ("au Mans", "in
 * the Marais"), case, accents and hyphens aside; "who's my dentist in Tokyo?" asks the notes, as
 * before. The boundaries are explicit, so the JVM's tests and Android's ICU engine agree (never `\b`
 * nor `(?U)`). The context and the prompt are French (settled decision #5). Pure.
 */
object PlaceQuestion {

    /** The context's length at most, as the other branches budget it: room left in Nano's window. */
    const val BUDGET_CHARS = 3_000

    /** The days read at most, the latest first. */
    const val MAX_DAYS = 6

    /** A name shorter than this is never matched: too many words would pass for it. */
    private const val MIN_NAME = 2

    /**
     * The place a question names, as the notes write it, the days spent there (the latest first), and
     * each of those days' places.
     */
    data class Match(val place: String, val days: List<LocalDate>, val placesOf: Map<LocalDate, List<String>>)

    private const val B = "(?<![\\p{L}\\p{N}])"
    private const val E = "(?![\\p{L}\\p{N}])"

    /**
     * The words that put someone in a place, folded ("à" reads "a", "près de" "pres de"); English and
     * French share no word here but "a", which is also English's article: the place must still be one
     * the notes list.
     */
    private const val CUES =
        "(?:in|at|around|near|to|from|through|visiting|a|en|au|aux|dans|sur|vers|depuis|pres de|du cote de)"
    private const val ARTICLE = "(?:(?:the|le|la|les) |l')"
    private val ARTICLES = listOf("the ", "le ", "la ", "les ", "l'")

    /** Past forms that say I or we did, felt or thought something there; "read" is left out, being a present too. */
    private const val EN_PAST =
        "(?:was|were|did|felt|thought|wrote|spent|went|saw|met|ate|drank|visited|stayed|worked|walked|lived|slept|" +
            "bought|liked|loved|enjoyed|played|tried|had|noted|learned|learnt)"
    private const val EN_PERFECT =
        "(?:been|done|felt|seen|met|visited|written|thought|spent|eaten|drunk|had|lived|stayed|worked|noted|learned|learnt)"
    private const val EN_TIMES =
        "(?:days?|time|trips?|stays?|visits?|weekends?|weeks?|holidays?|vacations?|evenings?|mornings?|afternoons?|" +
            "nights?|journeys?|life)"
    private const val FR_DONE =
        "(?:fait|pense|ressenti|vecu|vu|ecrit|passe|mange|bu|visite|rencontre|travaille|note|aime|adore|marche|lu|" +
            "achete|eu|ete|dormi|dine|dejeune|joue|decouvert|appris|fete|retrouve)"
    private const val FR_GONE = "(?:alle|passe|reste|venu|parti|arrive|sorti|rentre)e?s?"
    private const val FR_TIMES =
        "(?:journees?|jours?|sejours?|passages?|visites?|voyages?|week ?ends?|semaines?|vacances|soirees?|matinees?|" +
            "nuits?|vie|temps)"

    /**
     * A question about my own time somewhere (the owner's R46), read on the folded question: a past "I"
     * ("what did I do", "when I was", "j'ai pensé", "qu'ai-je fait", "j'étais", "je suis allé", "je me
     * sentais"), "my days", "mes journées", "mon séjour"…, and the same with "we" ("on a fait", "nos
     * vacances"), since those days were the owner's too.
     */
    private val OWN_TIME = Regex(
        B + "(?:" + listOf(
            "(?:did|was|were|had) (?:i|we)",
            "have (?:i|we) $EN_PERFECT",
            "(?:i|we) $EN_PAST",
            "(?:i|we)(?:'ve| have) $EN_PERFECT",
            "(?:my|our) $EN_TIMES",
            "j'(?:ai|avais) $FR_DONE",
            "(?:on|nous) (?:a|avait|avons|avions) $FR_DONE",
            "(?:ai|avais|avons|avions) (?:je|nous) $FR_DONE",
            "a t on $FR_DONE",
            "j'etais|etais je|on etait|nous etions|etions nous",
            "(?:je suis|suis je|on est|nous sommes|sommes nous) $FR_GONE",
            "je me (?:sentais|suis sentie?s?)",
            "je (?:faisais|pensais|ressentais|vivais|travaillais|mangeais|dormais|habitais|logeais|sortais|passais)",
            "(?:mes|ma|mon|nos|notre) $FR_TIMES"
        ).joinToString("|") + ")" + E
    )

    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /**
     * Whether [question] asks about my own time somewhere (R46): only such a question reads the days
     * spent in a place; any other naming a place asks the notes, as before.
     */
    fun aboutOwnTime(question: String): Boolean = OWN_TIME.containsMatchIn(fold(question))

    /**
     * The place [question] names among [known] (each day's places, as the daily notes list them), or
     * null, as for any question not [aboutOwnTime]. Several names found: the longest, then the one with
     * the most days.
     */
    fun match(question: String, known: Map<LocalDate, List<String>>): Match? {
        val text = fold(question)
        if (!OWN_TIME.containsMatchIn(text)) return null
        val daysOf = HashMap<String, MutableSet<LocalDate>>()
        val shownAs = HashMap<String, String>()
        known.toSortedMap(reverseOrder()).forEach { (day, places) ->
            places.flatMap { it.split(PlaceName.SEPARATOR.trim()) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { name ->
                    val key = bare(fold(name))
                    if (key.length < MIN_NAME) return@forEach
                    daysOf.getOrPut(key) { HashSet() } += day
                    // The latest day's spelling.
                    shownAs.putIfAbsent(key, name)
                }
        }
        val named = daysOf.keys
            .filter { key -> Regex("$B$CUES (?:$ARTICLE)?${Regex.escape(key)}$E").containsMatchIn(text) }
            .maxWithOrNull(compareBy<String>({ it.length }, { daysOf.getValue(it).size }, { it }))
            ?: return null
        val days = daysOf.getValue(named).sortedDescending()
        return Match(shownAs.getValue(named), days, days.associateWith { known[it].orEmpty() })
    }

    /**
     * The days read for the answer, the latest first, as the model reads them: French, each day's
     * places in its heading, its facts and writing as Days like this describes a day (the mood and health
     * left out when [hideHealth]); [budget] shared between them. Null without a day.
     */
    fun context(match: Match, days: List<DayFacts>, hideHealth: Boolean, budget: Int = BUDGET_CHARS): String? {
        if (days.isEmpty()) return null
        val share = budget / days.size
        return days.joinToString("\n\n") { facts ->
            val places = match.placesOf[facts.day].orEmpty().joinToString(", ")
            val heading = "[Journée du ${DaysLikeQuestion.frenchDay(facts.day)}" + (if (places.isEmpty()) "" else " — $places") + "]"
            ("$heading\n" + DaysLikeQuestion.describe(facts, hideHealth)).take(share)
        }
    }

    /** The question as Nano gets it: answered from the days spent in [place] only. */
    fun ask(question: String, place: String): String =
        "$question\n\nVoici les journées de mes notes passées à $place, de la plus récente à la plus ancienne. " +
            "Réponds à la question à partir de ces journées seulement : ce que j'y ai fait, pensé et ressenti. " +
            "Ne cite que ce que ces journées contiennent.\n\n" +
            AiLanguage.DIRECTIVE

    /** Lowercased, accents, hyphens and curly apostrophes folded, spaces collapsed: how both sides compare. */
    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .replace('’', '\'')
            .replace('-', ' ')
            .replace(SPACES, " ")
            .trim()

    /** A folded name without its leading article ("le mans" → "mans"): the question may say "au Mans". */
    private fun bare(folded: String): String =
        ARTICLES.firstOrNull { folded.startsWith(it) && folded.length > it.length }?.let { folded.removePrefix(it).trim() } ?: folded
}
