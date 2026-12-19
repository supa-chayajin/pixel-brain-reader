package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import java.util.Locale

/**
 * A day's places (15.0's EC, the owner's R38–R45): the names of the places the owner wrote on Daily
 * from that day, in the order first seen, each once ("Marseille · Le Panier", then "Paris"). Room's
 * board holds them joined by a line break (a name is one line); the daily note's frontmatter holds
 * them as a block list under [KEY], which the burn writes and the parser reads back (#7). A name is
 * never a street, a number or coordinates.
 */
object DayPlaces {

    /** The daily note's frontmatter key. */
    const val KEY = "places"

    /** The longest name kept: a place's name, never a paragraph. */
    const val MAX_LENGTH = 80

    private const val SEPARATOR = "\n"
    private val SPACES = Regex("\\s+")

    /** The names Room's board [stored], in order. */
    fun of(stored: String): List<String> = clean(stored.split(SEPARATOR))

    /** [places] as Room's board stores them. */
    fun stored(places: List<String>): String = clean(places).joinToString(SEPARATOR)

    /** [places] with [name] at its end, unless the day already has it (case and spaces aside). */
    fun added(places: List<String>, name: String): List<String> {
        val kept = clean(places)
        val new = cleanName(name) ?: return kept
        return if (kept.any { same(it, new) }) kept else kept + new
    }

    /** [places] without [name] (case and spaces aside). */
    fun removed(places: List<String>, name: String): List<String> = clean(places).filterNot { same(it, name) }

    /** The places a daily note's frontmatter holds; none when it has no `places` key. */
    fun fromNote(content: String): List<String> = clean(FrontmatterLines.getList(content, KEY))

    /**
     * [note] (a whole note or its fenced frontmatter block) with its [KEY] set to [places], in the
     * key's place and every other byte kept; the key is removed when [places] is empty. A note whose
     * frontmatter can't be found is returned as it is: a second block is never written before it.
     */
    fun intoNote(note: String, places: List<String>): String {
        if (!FrontmatterLines.hasFrontmatter(note)) return note
        val names = clean(places)
        if (names.isEmpty()) return FrontmatterLines.remove(note, KEY)
        return FrontmatterLines.setListLines(note, KEY, names.map { "  - " + VaultSchema.doubleQuoted(it) })
    }

    /** The city a place names: "Marseille · Le Panier" is Marseille (the part before [PlaceName.SEPARATOR]). */
    fun cityOf(name: String): String = cleanName(name.substringBefore(PlaceName.SEPARATOR.trim())).orEmpty()

    /** The key two spellings of one place share (case and spaces aside). */
    fun keyOf(name: String): String = key(name)

    /** The key a place removed from [date] is remembered by, so the day's next look leaves it out. */
    fun removedKey(date: java.time.LocalDate, name: String): String = "$date|${key(name)}"

    /** True when [a] and [b] name the same place (case and spaces aside). */
    fun same(a: String, b: String): Boolean = key(a) == key(b)

    /** Each name on one line, trimmed and capped; blanks and repeats (case aside) left out. */
    private fun clean(names: List<String>): List<String> {
        val seen = HashSet<String>()
        return names.mapNotNull(::cleanName).filter { seen.add(key(it)) }
    }

    /** At most [MAX_LENGTH] characters, never splitting a letter or a face written as two chars. */
    fun cut(name: String): String {
        if (name.length <= MAX_LENGTH) return name
        val end = if (name[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH
        return name.substring(0, end)
    }

    private fun cleanName(name: String): String? =
        cut(name.replace(SPACES, " ").trim()).trim().takeIf { it.isNotEmpty() }

    private fun key(name: String): String = name.replace(SPACES, " ").trim().lowercase(Locale.ROOT)
}
