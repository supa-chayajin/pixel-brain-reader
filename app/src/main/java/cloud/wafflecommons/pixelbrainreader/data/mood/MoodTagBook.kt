package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import java.time.LocalDate

/** Two names are one name when they differ only by case (the tag list's own rule). */
private fun fold(name: String): String = name.lowercase()

/**
 * The tag list and the mapping of old names (MD13): every read of a check-in's tags goes through
 * it. `aliases` maps an old name to a name, which can lead on to another (chains resolve); its
 * keys and values are names as written in the day files and the list. Lookups try the exact name
 * first, then ignore case. The day files stay as written.
 */
data class MoodTagBook(val tags: List<MoodTag> = emptyList(), val aliases: Map<String, String> = emptyMap()) {

    private val tagsByName: Map<String, MoodTag> = HashMap<String, MoodTag>().also { map -> tags.forEach { map.putIfAbsent(it.name, it) } }
    private val tagsByFold: Map<String, MoodTag> = HashMap<String, MoodTag>().also { map -> tags.forEach { map.putIfAbsent(fold(it.name), it) } }
    private val aliasesByFold: Map<String, String> = HashMap<String, String>().also { map ->
        aliases.forEach { (key, value) -> if (value.isNotBlank()) map.putIfAbsent(fold(key), value) }
    }

    /**
     * The name [name] stands for.
     * - A current tag (exact, then ignoring case) gives that tag's own name.
     * - Else its alias (exact key, then ignoring case) is followed, step by step, until a tag or a
     *   name with no alias (an unmapped old name, or a tag removed since).
     * - A loop (only a hand-edited file can hold one) gives [name] itself.
     */
    fun resolve(name: String): String {
        var current = name
        val visited = HashSet<String>()
        while (true) {
            tagNamed(current)?.let { return it.name }
            val next = aliasOf(current) ?: return current
            if (!visited.add(fold(current))) return name
            current = next
        }
    }

    /** The current tag [name] stands for, or null. */
    fun tagFor(name: String): MoodTag? = tagNamed(resolve(name))

    /** A history name no current tag answers to. */
    fun isOldName(name: String): Boolean = tagFor(name) == null

    /**
     * Daily's and the reader's top tags: the names the day's check-ins resolve to, counted once
     * per check-in, most first (then A to Z), at most [max].
     */
    fun topOf(entries: List<MoodEntry>, max: Int = 5): List<String> =
        entries.flatMap { entry -> entry.activities.filter { it.isNotBlank() }.map(::resolve).distinct() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { fold(it.key) }.thenBy { it.key })
            .take(max)
            .map { it.key }

    /** The current tag named [name] itself (exact, then ignoring case), without following any alias. */
    private fun tagNamed(name: String): MoodTag? = tagsByName[name] ?: tagsByFold[fold(name)]

    private fun aliasOf(name: String): String? = aliases[name]?.takeIf { it.isNotBlank() } ?: aliasesByFold[fold(name)]
}

enum class MoodTagNameProblem { BLANK, TOO_LONG, TAKEN }

/** The mapping's edits (MD13). Each returns the new book, or null when refused (nothing written). */
object MoodTagAliases {

    const val MAX_NAME = 40

    /** [name] trimmed: blank, longer than MAX_NAME, or another current tag's name ignoring case (except [except]). */
    fun nameProblem(book: MoodTagBook, name: String, except: String? = null): MoodTagNameProblem? {
        val wanted = name.trim()
        return when {
            wanted.isEmpty() -> MoodTagNameProblem.BLANK
            wanted.length > MAX_NAME -> MoodTagNameProblem.TOO_LONG
            book.tags.any { it.name != except && fold(it.name) == fold(wanted) } -> MoodTagNameProblem.TAKEN
            else -> null
        }
    }

    /** True when following the aliases from one of their names comes back to a name already passed. */
    fun hasLoop(aliases: Map<String, String>): Boolean {
        val byFold = HashMap<String, String>().also { map ->
            aliases.forEach { (key, value) -> if (value.isNotBlank()) map.putIfAbsent(fold(key), value) }
        }
        fun next(name: String): String? = aliases[name]?.takeIf { it.isNotBlank() } ?: byFold[fold(name)]
        return aliases.keys.any { start ->
            val visited = HashSet<String>()
            var current: String? = start
            var looped = false
            while (current != null && !looped) {
                looped = !visited.add(fold(current))
                current = next(current)
            }
            looped
        }
    }

    /**
     * Rename. [name] is a current tag, renamed to [newName] (trimmed) in its place, its category key
     * carried as stored. Its icon: the stored key, or [shownIconKey] when it has none. A tag with
     * no icon of its own shows its NAME's default (`MoodTagIcons.defaultKeyFor`), which a new name
     * would lose, and its shown category is the guess from that icon; storing the icon it showed
     * keeps both. [name] → [newName] joins the aliases. Aliases pointing at [name] now point at
     * [newName]. An alias KEYED [newName] goes, because a name can't be both a tag and an old name.
     * Refused on a name problem or a loop; an exact same name is no change.
     *
     * A rename that only changes the case adds no alias: the old spelling already reaches the tag
     * through the lookup that ignores case.
     */
    fun renamed(book: MoodTagBook, name: String, newName: String, shownIconKey: String?): MoodTagBook? {
        val index = indexOfTag(book, name) ?: return null
        val tag = book.tags[index]
        val wanted = newName.trim()
        if (wanted == tag.name) return book
        if (nameProblem(book, wanted, except = tag.name) != null) return null
        val caseOnly = fold(wanted) == fold(tag.name)
        val aliases = LinkedHashMap<String, String>()
        book.aliases.forEach { (key, value) ->
            if (fold(key) == fold(wanted) || fold(key) == fold(tag.name)) return@forEach
            aliases[key] = if (fold(value) == fold(tag.name)) wanted else value
        }
        if (!caseOnly) aliases[tag.name] = wanted
        val renamedTag = tag.copy(name = wanted, icon = tag.icon ?: shownIconKey?.trim()?.takeIf { it.isNotEmpty() })
        val next = MoodTagBook(book.tags.toMutableList().also { it[index] = renamedTag }, aliases)
        return next.takeUnless { makesLoop(book, next) }
    }

    /**
     * Merge. [name] leaves the list (its icon and category go); [name] → [into] joins the aliases,
     * and aliases pointing at [name] now point at [into]. Both must be current tags and differ.
     */
    fun merged(book: MoodTagBook, name: String, into: String): MoodTagBook? {
        val from = indexOfTag(book, name) ?: return null
        val target = indexOfTag(book, into) ?: return null
        if (from == target) return null
        val gone = book.tags[from]
        val kept = book.tags[target]
        val aliases = LinkedHashMap<String, String>()
        book.aliases.forEach { (key, value) ->
            if (fold(key) == fold(gone.name)) return@forEach
            aliases[key] = if (fold(value) == fold(gone.name)) kept.name else value
        }
        aliases[gone.name] = kept.name
        val next = MoodTagBook(book.tags.filterIndexed { i, _ -> i != from }, aliases)
        return next.takeUnless { makesLoop(book, next) }
    }

    /** Map an old name. [oldName], not a current tag, maps to [into], a current tag; a second map replaces the first. */
    fun mapped(book: MoodTagBook, oldName: String, into: String): MoodTagBook? {
        if (oldName.isBlank() || indexOfTag(book, oldName) != null) return null
        val target = indexOfTag(book, into) ?: return null
        val aliases = LinkedHashMap<String, String>()
        book.aliases.forEach { (key, value) -> if (fold(key) != fold(oldName)) aliases[key] = value }
        aliases[oldName] = book.tags[target].name
        val next = book.copy(aliases = aliases)
        return next.takeUnless { makesLoop(book, next) }
    }

    /**
     * Bring back. [oldName] (not a current tag) joins the list at its end with [category]; its own
     * alias goes. Names mapped to it now resolve to it. Refused on TAKEN.
     */
    fun broughtBack(book: MoodTagBook, oldName: String, category: String?): MoodTagBook? {
        val problem = nameProblem(book, oldName)
        if (problem == MoodTagNameProblem.TAKEN || problem == MoodTagNameProblem.BLANK) return null
        val aliases = book.aliases.filterKeys { fold(it) != fold(oldName) }
        val next = MoodTagBook(book.tags + MoodTag(oldName, null, category?.trim()?.takeIf { it.isNotEmpty() }), aliases)
        return next.takeUnless { makesLoop(book, next) }
    }

    /**
     * The add row. A name already a tag (ignoring case) is no change. A name that is an alias key
     * is brought back: its alias goes and the tag is appended.
     */
    fun added(book: MoodTagBook, tag: MoodTag): MoodTagBook {
        val name = tag.name.trim()
        if (name.isEmpty() || indexOfTag(book, name) != null) return book
        val aliases = book.aliases.filterKeys { fold(it) != fold(name) }
        return MoodTagBook(book.tags + tag.copy(name = name), aliases)
    }

    /** The tag's index: its exact name first, then ignoring case. */
    private fun indexOfTag(book: MoodTagBook, name: String): Int? =
        book.tags.indexOfFirst { it.name == name }.takeIf { it >= 0 }
            ?: book.tags.indexOfFirst { fold(it.name) == fold(name) }.takeIf { it >= 0 }

    /** A loop the edit would make: one a hand-edited file already held doesn't block other edits. */
    private fun makesLoop(before: MoodTagBook, after: MoodTagBook): Boolean =
        hasLoop(after.aliases) && !hasLoop(before.aliases)
}

/** An edit of a check-in's tags keeps the names it was saved with (the day files stay as written). */
object MoodTagEdits {

    /**
     * Writes back the names a check-in was saved with. [picked] holds current tag names and the
     * old names the sheet kept.
     * - Each name of [original] whose tag (or, for an old name, the name itself) is still picked is
     *   kept as written.
     * - Newly picked names are appended in pick order.
     * - Unpicked names go.
     */
    fun written(original: List<String>, picked: List<String>, book: MoodTagBook): List<String> {
        fun keyOf(name: String): String = fold(book.tagFor(name)?.name ?: name)
        val pickedKeys = picked.filter { it.isNotBlank() }.mapTo(HashSet(), ::keyOf)
        val result = mutableListOf<String>()
        val covered = HashSet<String>()
        original.filter { it.isNotBlank() }.forEach { name ->
            val key = keyOf(name)
            if (key in pickedKeys) {
                result += name
                covered += key
            }
        }
        picked.filter { it.isNotBlank() }.forEach { name ->
            if (covered.add(keyOf(name))) result += name
        }
        return result
    }
}

/** A tag's uses (check-ins), the days it was used on, and the last of them. */
data class TagUse(val uses: Int, val days: Int, val lastDay: LocalDate?)

/** Each tag's uses and days (MD14), through the mapping. [byName] counts each name as written. */
data class MoodTagUsage(val byTag: Map<String, TagUse>, val byName: Map<String, TagUse>) {
    companion object {
        /** A check-in counts once per resolved name; days are distinct dates. */
        fun of(rows: List<MoodEntity>, book: MoodTagBook): MoodTagUsage {
            val byTag = Tally()
            val byName = Tally()
            rows.forEach { row ->
                val date = runCatching { LocalDate.parse(row.date) }.getOrNull() ?: return@forEach
                val names = MoodRows.tagsOf(row).distinct()
                names.forEach { byName.add(it, date) }
                names.map(book::resolve).distinct().forEach { byTag.add(it, date) }
            }
            return MoodTagUsage(byTag.uses(), byName.uses())
        }
    }

    private class Tally {
        private val uses = HashMap<String, Int>()
        private val days = HashMap<String, MutableSet<LocalDate>>()

        fun add(name: String, date: LocalDate) {
            uses[name] = (uses[name] ?: 0) + 1
            days.getOrPut(name) { HashSet() } += date
        }

        fun uses(): Map<String, TagUse> = uses.mapValues { (name, count) ->
            val dates = days[name].orEmpty()
            TagUse(count, dates.size, dates.maxOrNull())
        }
    }
}
