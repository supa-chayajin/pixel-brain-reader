package cloud.wafflecommons.pixelbrainreader.data.days

import java.util.Locale

/**
 * A similar day's one line in Days like this (13.6, SB4), in the UI's English around the owner's own
 * words. Pure. It is built from [DayFacts] alone, which never hold a private note's text nor a line
 * linking a work note, so it can quote neither.
 *
 * In order: the day's highlight (a moment, else a gratitude, else a mood note, else the first line
 * of the notes, ideas, scraps or tasks), up to [MAX_TAGS] mood tags, up to [MAX_GAMES] games. A day
 * without any of them shows its sleep and steps, else [NOTHING]. Under screen-share safe
 * ([hideHealth]) the mood's tags and notes and the health figures stay out, as Daily hides the mood.
 */
object DayLine {

    const val MAX_TAGS = 3
    const val MAX_GAMES = 2

    /** The highlight's length at most: the row shows two lines. */
    const val MAX_HIGHLIGHT_CHARS = 140

    const val NOTHING = "Nothing written that day"

    private val WIKI_ALIAS = Regex("""\[\[[^\]|]*\|([^\]]+)\]\]""")
    private val WIKI = Regex("""\[\[([^\]]+)\]\]""")
    private val MD_LINK = Regex("""\[([^\]]+)\]\([^)]*\)""")
    private val BULLET = Regex("""^(?:[-*+]\s+)?(?:\[[ xX]\]\s+)?""")

    fun of(facts: DayFacts, hideHealth: Boolean): String {
        val parts = mutableListOf<String>()
        highlight(facts, hideHealth)?.let { parts += it }
        if (!hideHealth && facts.moodTags.isNotEmpty()) parts += facts.moodTags.take(MAX_TAGS).joinToString(", ")
        if (facts.games.isNotEmpty()) parts += "🎮 " + facts.games.take(MAX_GAMES).joinToString(", ") { it.title }
        if (parts.isEmpty() && !hideHealth) health(facts)?.let { parts += it }
        return parts.joinToString(" · ").ifEmpty { NOTHING }
    }

    /** The face's score (1–5) for a day's average, on the thresholds the faces use (MoodEmojiSet.forAverage). */
    fun moodScore(average: Double): Int = when {
        average.isNaN() -> 3
        average < 1.8 -> 1
        average < 2.6 -> 2
        average < 3.4 -> 3
        average < 4.2 -> 4
        else -> 5
    }

    /** The day's first written line, cleaned of its markdown; null when the day wrote nothing. */
    fun highlight(facts: DayFacts, hideHealth: Boolean): String? {
        val note = facts.note
        val candidates = sequence {
            yieldAll(note.moments)
            yieldAll(note.gratitude)
            if (!hideHealth) yieldAll(facts.moodNotes)
            yieldAll(note.notes.lines())
            yieldAll(note.ideas.lines())
            yieldAll(note.scraps)
            yieldAll(note.tasks)
        }
        return candidates.map(::clean).firstOrNull { it.isNotEmpty() }
    }

    /** One line of the owner's markdown as plain text: no bullet, box, link brackets or emphasis. */
    fun clean(raw: String): String {
        var text = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        text = BULLET.replaceFirst(text, "")
        text = WIKI_ALIAS.replace(text) { it.groupValues[1] }
        text = WIKI.replace(text) { it.groupValues[1].substringBefore('#').substringAfterLast('/').removeSuffix(".md") }
        text = MD_LINK.replace(text) { it.groupValues[1] }
        text = text.replace("**", "").replace("__", "").replace("`", "").trim()
        return if (text.length <= MAX_HIGHLIGHT_CHARS) text else text.take(MAX_HIGHLIGHT_CHARS - 1).trimEnd() + "…"
    }

    /** "Slept 7 h 20 · 9,240 steps" from what was measured; null when nothing was. */
    fun health(facts: DayFacts): String? {
        val parts = mutableListOf<String>()
        facts.sleepMinutes?.let { parts += "Slept ${it / 60} h ${(it % 60).toString().padStart(2, '0')}" }
        facts.steps?.let { parts += String.format(Locale.ENGLISH, "%,d steps", it) }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}
