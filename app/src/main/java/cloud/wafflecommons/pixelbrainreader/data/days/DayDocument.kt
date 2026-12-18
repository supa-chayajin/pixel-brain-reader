package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.utils.DailyMarkdownParser
import java.security.MessageDigest
import java.time.LocalDate

/**
 * A day's own writing, as its daily note holds it: the moments, tasks, gratitude, ideas, notes and
 * scraps the owner wrote. Google's rows (calendar events, tasks, and the calendar rows burned before
 * their markers existed), the game and health lines the burn derives, the mantra and every line that
 * links a work note are left out.
 */
data class DayNote(
    val moments: List<String> = emptyList(),
    val tasks: List<String> = emptyList(),
    val gratitude: List<String> = emptyList(),
    val ideas: String = "",
    val notes: String = "",
    val scraps: List<String> = emptyList()
)

/** A game played that day, from the sessions files, and its minutes. */
data class DayGame(val title: String, val minutes: Int)

/**
 * What a day held (Days like this, 13.6, SB4): its note, its mood (the day's average, the tags as
 * the tag book names them, the check-ins' notes; v14, MM5: the day's quadrant, the energies named and
 * the words named most, as keys), its measured sleep and steps (null: not measured) and the games played. Private notes are never part of it: they join only the private variant's
 * passages, while the owner lets them reach the AI.
 */
data class DayFacts(
    val day: LocalDate,
    val note: DayNote = DayNote(),
    val moodAverage: Double? = null,
    val moodTags: List<String> = emptyList(),
    val moodNotes: List<String> = emptyList(),
    val moodQuadrant: MoodQuadrant? = null,
    val moodEnergies: List<MoodEnergy> = emptyList(),
    /** The day's words as the AI reads them (15.0's MW): a built-in word's French noun, a typed one as typed. */
    val moodWords: List<String> = emptyList(),
    val sleepMinutes: Long? = null,
    val steps: Long? = null,
    val games: List<DayGame> = emptyList(),
    /** The daily note this day opens: the live one, else its archived copy (DA, 15.0). */
    val path: String = DayDocument.notePath(day)
) {
    /**
     * The day with its mood and health left out (screen-share safe): every mood field, the Mood Meter's
     * included (v14, MM5), and the measures. One place, so a mood field added later can't slip through.
     */
    fun withoutMoodAndHealth(): DayFacts = copy(
        moodAverage = null,
        moodTags = emptyList(),
        moodNotes = emptyList(),
        moodQuadrant = null,
        moodEnergies = emptyList(),
        moodWords = emptyList(),
        sleepMinutes = null,
        steps = null
    )
}

/**
 * The text a day is embedded from (Days like this, 13.6, SB4), French like every text the model
 * reads. Pure.
 *
 * The first passage is the day's facts (mood as a word, its quadrant, energies and words in French,
 * tags, a sleep band, a steps band, the games);
 * the day's writing follows in slices. No date or weekday is written: days are alike by what
 * happened in them, not by when. The day's vector is the mean of its passages' vectors
 * ([DayRanking.meanVector]); its signature changes whenever one of its passages does, so a day whose
 * note, mood, health file or play changed is embedded again.
 */
object DayDocument {

    /**
     * Bumped when the document's shape changes: every day is embedded again (the notes never are).
     * v2 (13.6): the People tags left out of the mood's tags ([DayTags]), the calendar rows burned
     * before Google's markers left out of the moments ([isPreMarkerCalendarRow]).
     * v3 (14.0, MM5): the Mood Meter in the facts, the day's quadrant, the energies and the words.
     */
    const val VERSION = "days-v3"

    /** A passage's length: under the model's 256 tokens, like a note's chunk. */
    const val SLICE_CHARS = 450

    /** A day's passages at most, its facts included: four passages cost the model under half a second. */
    const val MAX_PASSAGES = 4

    /** The words the facts name at most (v14, MM5), the day's most named first: the facts stay one passage. */
    const val MAX_WORDS = 6

    /** The private notes' passages a day adds at most (the private variant). */
    const val MAX_PRIVATE_PASSAGES = 2

    /** A day's total play from which it reads as a long session. */
    const val LONG_PLAY_MINUTES = 120

    const val JOURNAL_FOLDER = "10_Journal/"

    /**
     * The first day whose burned note surely carries Google's markers: they shipped mid-July 2026, and
     * the phone may have been updated later. Before it, a calendar row has no event id.
     */
    val MARKERS_FROM: LocalDate = LocalDate.of(2026, 8, 1)

    /** The calendar import's shape, "[<calendar>] <title>"; neither a `[[link]]` nor a `[text](url)` has it. */
    private val CALENDAR_ROW = Regex("""^\[[^\]]+\] """)
    private val WIKI_TARGET = Regex("""\[\[([^\]|#]+)""")
    private val MD_TARGET = Regex("""\]\(([^)\s]+)\)""")

    fun notePath(day: LocalDate): String = "$JOURNAL_FOLDER$day.md"

    /** The day of a daily note's path, live or archived (DA, 15.0: [DailyNotePaths]), or null for any other note. */
    fun dayOf(path: String): LocalDate? = DailyNotePaths.dayOf(path)

    /**
     * The day's writing from its parsed note: Google's rows and every line linking a work note
     * ([isWorkLink] judges a link's target) left out.
     */
    fun noteOf(parsed: DailyMarkdownParser.ParsedDaily, isWorkLink: (String) -> Boolean): DayNote {
        fun keep(text: String) = text.isNotBlank() && !linksWork(text, isWorkLink)
        return DayNote(
            moments = parsed.timeline.filter { it.googleEventId == null && !isPreMarkerCalendarRow(it) }
                .map { it.content.trim() }.filter(::keep),
            tasks = parsed.tasks.filter { it.googleTaskId == null }.map { it.label.trim() }.filter(::keep),
            gratitude = parsed.gratitude.map { it.trim() }.filter(::keep),
            ideas = keptLines(parsed.ideas, isWorkLink),
            notes = keptLines(parsed.notes, isWorkLink),
            scraps = parsed.scraps.map { it.trim() }.filter(::keep)
        )
    }

    /**
     * A calendar row burned before Google's markers existed ([MARKERS_FROM]): "[<calendar>] <title>"
     * without its event id. A later day's line of that shape is the owner's own.
     */
    fun isPreMarkerCalendarRow(entry: TimelineEntryEntity): Boolean =
        entry.googleEventId == null && entry.date.isBefore(MARKERS_FROM) && CALENDAR_ROW.containsMatchIn(entry.content.trim())

    /** The targets a line links: `[[target]]`, `[[target|alias]]`, `[[target#part]]`, `[text](target)`. */
    fun linkTargets(text: String): List<String> =
        WIKI_TARGET.findAll(text).map { it.groupValues[1].trim() }.toList() +
            MD_TARGET.findAll(text).map { it.groupValues[1].replace("%20", " ").trim() }.toList()

    private fun linksWork(text: String, isWorkLink: (String) -> Boolean): Boolean =
        linkTargets(text).any { it.isNotEmpty() && isWorkLink(it) }

    private fun keptLines(text: String, isWorkLink: (String) -> Boolean): String =
        text.lines().filterNot { linksWork(it, isWorkLink) }.joinToString("\n").trim()

    /** The facts passage; empty when the day has no mood, no measure and no game. */
    fun header(facts: DayFacts): String {
        val parts = mutableListOf<String>()
        facts.moodAverage?.let { parts += "Humeur de la journée : ${moodWord(it)}." }
        // v14 (MM5): the Mood Meter, in the owner's French names (Q18).
        facts.moodQuadrant?.let { parts += "Quadrant : ${MoodFeelings.noun(it)}." }
        if (facts.moodEnergies.isNotEmpty()) parts += "Énergie : ${facts.moodEnergies.distinct().joinToString(", ") { MoodFeelings.level(it) }}."
        facts.moodWords.distinct().take(MAX_WORDS).takeIf { it.isNotEmpty() }?.let { parts += "Ressentis : ${it.joinToString(", ")}." }
        if (facts.moodTags.isNotEmpty()) parts += "Tags : ${facts.moodTags.joinToString(", ")}."
        facts.sleepMinutes?.let { parts += "Sommeil : ${sleepWords(it)}." }
        facts.steps?.let { parts += "Activité : ${stepsWords(it)}." }
        if (facts.games.isNotEmpty()) {
            val long = if (facts.games.sumOf { it.minutes } >= LONG_PLAY_MINUTES) " (longue session)" else ""
            parts += "Jeu vidéo : ${facts.games.joinToString(", ") { it.title }}$long."
        }
        return parts.joinToString(" ")
    }

    /** The day's writing as labelled sections, one per line. */
    fun body(facts: DayFacts): String {
        val note = facts.note
        val sections = mutableListOf<String>()
        fun section(label: String, items: List<String>) {
            val kept = items.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
            if (kept.isNotEmpty()) sections += "$label : ${kept.joinToString(" ; ")}"
        }
        section("Moments", note.moments)
        section("Tâches", note.tasks)
        section("Gratitude", note.gratitude)
        section("Notes d'humeur", facts.moodNotes)
        section("Idées", note.ideas.lines())
        section("Notes", note.notes.lines())
        section("Brouillons", note.scraps)
        return sections.joinToString("\n")
    }

    /** The day holds something to compare: a check-in, a line written or a game (a night alone isn't a day). */
    fun hasSubstance(facts: DayFacts): Boolean =
        facts.moodAverage != null || body(facts).isNotBlank() || facts.games.isNotEmpty()

    /** The day's passages: its facts, then its writing in slices; empty when the day holds nothing. */
    fun passages(facts: DayFacts): List<String> {
        val header = header(facts)
        val room = if (header.isEmpty()) MAX_PASSAGES else MAX_PASSAGES - 1
        return listOfNotNull(header.takeIf { it.isNotEmpty() }) + slices(body(facts), room)
    }

    /** The private variant's own passages: the day's private notes' text, in slices. */
    fun privatePassages(texts: List<String>): List<String> {
        val text = texts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (text.isEmpty()) return emptyList()
        return slices("Notes privées : $text", MAX_PRIVATE_PASSAGES)
    }

    /**
     * A stable hash of [parts] under [VERSION] and the embedder's version: what the indexer compares
     * before it embeds a day again, so a new model embeds every day again too.
     */
    fun signature(parts: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(VERSION.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
        digest.update(VectorSearchEngine.EMBEDDER_SCHEMA_VERSION.toByteArray(Charsets.UTF_8))
        parts.forEach { part ->
            digest.update(0.toByte())
            digest.update(part.toByteArray(Charsets.UTF_8))
        }
        return java.util.HexFormat.of().formatHex(digest.digest())
    }

    /** [text] cut into at most [max] slices of about [SLICE_CHARS], between words when it can. */
    fun slices(text: String, max: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = text.trim()
        while (rest.isNotEmpty() && out.size < max) {
            if (rest.length <= SLICE_CHARS) {
                out += rest
                break
            }
            val window = rest.substring(0, SLICE_CHARS)
            val cut = maxOf(window.lastIndexOf('\n'), window.lastIndexOf(' ')).takeIf { it >= SLICE_CHARS / 2 } ?: SLICE_CHARS
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        return out.filter { it.isNotEmpty() }
    }

    /** The day's average as a word, on the faces' thresholds ([cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet.forAverage]). */
    fun moodWord(average: Double): String = when {
        average.isNaN() -> "moyenne"
        average < 1.8 -> "très mauvaise"
        average < 2.6 -> "mauvaise"
        average < 3.4 -> "moyenne"
        average < 4.2 -> "bonne"
        else -> "excellente"
    }

    /** A night's length as a band: short under 6 h, fair to 8 h, long from 8 h. */
    fun sleepWords(minutes: Long): String = when {
        minutes < 6 * 60 -> "nuit courte"
        minutes < 8 * 60 -> "nuit correcte"
        else -> "longue nuit"
    }

    /** A day's steps as a band. */
    fun stepsWords(steps: Long): String = when {
        // "peu active", never "calme": the Calm quadrant is "Calme" (v14, MM5), and a shared word would pull
        // a quiet day towards a calm one in the day vectors.
        steps < 3_000 -> "journée très peu active"
        steps < 7_500 -> "journée peu active"
        steps < 12_000 -> "journée active"
        else -> "journée très active"
    }
}
