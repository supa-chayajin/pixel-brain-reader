package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.vault.NoteLocation
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectFormat
import cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName
import java.text.Normalizer
import kotlin.math.ln
import kotlin.math.max

/**
 * A group's name on the brain map (15.0's BM, the owner's answer): the folder most of its notes
 * share, then the words their titles use most, weighed against the other notes on the map
 * ("Garden Planner · seeds, beds"). Worked out on the phone, no AI, the same each time.
 */
object ClusterNames {

    /** The title words a name carries. */
    const val WORDS = 2

    /** Between a group's folder and its words: "Garden · bed, raised". */
    const val SEPARATOR = " · "

    /** A word counts once it holds this many letters ("Q4" and "v14" don't). */
    private const val MIN_LETTERS = 3

    /** A word names a group only when at least this many of its titles use it. */
    private const val MIN_TITLES = 2

    /** Each group's name, in the order of [groups] (their notes' paths); a name already given gets " 2", " 3"… */
    fun names(groups: List<List<String>>, everyone: List<String>): List<String> {
        val given = HashMap<String, Int>()
        return groups.map { members ->
            val name = name(members, everyone)
            val seen = given.merge(name, 1, Int::plus) ?: 1
            if (seen == 1) name else "$name $seen"
        }
    }

    /** One group's name, [everyone] being every note on the map (the group's included). */
    fun name(members: List<String>, everyone: List<String>): String {
        val folder = folderOf(members)
        val label = if (folder.isEmpty()) NoteLocation.ROOT else projectDisplayName(folder.substringAfterLast('/'))
        val skip = tokens(label).mapTo(HashSet()) { fold(it) }
        val words = words(members, everyone, skip)
        return if (words.isEmpty()) label else "$label$SEPARATOR${words.joinToString(", ")}"
    }

    /**
     * The folder the group lives in: the top folder most of its notes sit under (even short of half),
     * then deeper while one subfolder still holds at least half the group, never past a project's own
     * folder (its "Repo" or "Bugs" says less than the project's name). "" = the vault's root.
     */
    internal fun folderOf(members: List<String>): String {
        if (members.isEmpty()) return ""
        val folders = members.map { it.substringBeforeLast('/', "") }
        val half = (members.size + 1) / 2
        var folder = mostCommon(folders.map { it.substringBefore('/') })?.first ?: return ""
        if (folder.isEmpty()) return ""
        while (!isProject(folder)) {
            val deeper = folders.filter { it.startsWith("$folder/") }
                .map { "$folder/" + it.removePrefix("$folder/").substringBefore('/') }
            val (best, count) = mostCommon(deeper) ?: break
            if (count < half) break
            folder = best
        }
        return folder
    }

    private fun isProject(folder: String): Boolean =
        folder.substringBefore('/') == ProjectFormat.PROJECTS_FOLDER && folder.count { it == '/' } == 1

    /**
     * The group's title words, best first: used by at least [MIN_TITLES] of its titles, scored by
     * how many use them against how common they are on the whole map; a word of [skip] (the
     * folder's own name, folded) or a filler word never.
     */
    internal fun words(members: List<String>, everyone: List<String>, skip: Set<String>): List<String> {
        val inGroup = HashMap<String, Int>()
        val spellings = HashMap<String, HashMap<String, Int>>()
        for (path in members) {
            val seen = HashSet<String>()
            for (word in tokens(title(path))) {
                val folded = fold(word)
                if (folded in FILLER || folded in skip) continue
                spellings.getOrPut(folded) { HashMap() }.merge(word, 1, Int::plus)
                if (seen.add(folded)) inGroup.merge(folded, 1, Int::plus)
            }
        }
        val candidates = inGroup.filterValues { it >= MIN_TITLES }
        if (candidates.isEmpty()) return emptyList()
        val everywhere = HashMap<String, Int>()
        for (path in everyone) {
            tokens(title(path)).mapTo(HashSet()) { fold(it) }.forEach { if (it in candidates) everywhere.merge(it, 1, Int::plus) }
        }
        val total = max(everyone.size, members.size).toDouble()
        return candidates.entries
            .map { (word, count) -> Scored(word, count, count * ln(1.0 + total / max(everywhere[word] ?: 0, count))) }
            .sortedWith(compareByDescending<Scored> { it.score }.thenByDescending { it.count }.thenBy { it.word })
            .take(WORDS)
            .map { scored ->
                spellings.getValue(scored.word).entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .first().key
            }
    }

    private class Scored(val word: String, val count: Int, val score: Double)

    /** A note's title: its file name without the extension. */
    fun title(path: String): String {
        val name = path.substringAfterLast('/')
        return if (name.endsWith(".md", ignoreCase = true)) name.dropLast(3) else name
    }

    /** The words of [text], lower case: runs of letters and digits holding at least [MIN_LETTERS] letters. */
    internal fun tokens(text: String): List<String> {
        val words = ArrayList<String>()
        val word = StringBuilder()
        var letters = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when {
                Character.isLetterOrDigit(cp) -> {
                    word.appendCodePoint(Character.toLowerCase(cp))
                    if (Character.isLetter(cp)) letters++
                }
                isMark(cp) && word.isNotEmpty() -> word.appendCodePoint(cp)
                else -> {
                    if (letters >= MIN_LETTERS) words += word.toString()
                    word.setLength(0)
                    letters = 0
                }
            }
            i += Character.charCount(cp)
        }
        if (letters >= MIN_LETTERS) words += word.toString()
        return words
    }

    /** [text] in lower case without its accents: "Réunion" and "reunion" read the same. */
    fun fold(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            if (!isMark(cp)) out.appendCodePoint(Character.toLowerCase(cp))
            i += Character.charCount(cp)
        }
        return out.toString()
    }

    private fun isMark(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }

    /** The most frequent value and its count; a tie goes to the first in A-to-Z order. */
    private fun mostCommon(values: List<String>): Pair<String, Int>? =
        values.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.let { it.key to it.value }

    /**
     * Words that say nothing of a group, folded (no accents): English and French fillers, and the
     * names every project's files share.
     */
    private val FILLER = setOf(
        // English
        "the", "and", "for", "with", "from", "into", "onto", "this", "that", "these", "those", "are", "was",
        "were", "has", "have", "had", "not", "but", "all", "any", "can", "will", "its", "our", "your", "their",
        "his", "her", "you", "they", "them", "what", "when", "where", "which", "who", "why", "how", "about",
        "over", "under", "after", "before", "between", "out", "off", "per", "via", "new", "old", "more",
        "most", "less", "than", "then", "too", "very", "just", "also", "some", "each", "other", "own",
        // French
        "les", "des", "une", "est", "sont", "pour", "par", "avec", "sans", "dans", "sur", "sous", "entre",
        "chez", "vers", "que", "qui", "quoi", "dont", "mais", "donc", "car", "pas", "plus", "moins", "tres",
        "tout", "tous", "toute", "toutes", "aux", "ces", "cet", "cette", "ses", "son", "leur", "leurs", "nos",
        "notre", "vos", "votre", "mes", "mon", "ton", "tes", "elle", "elles", "ils", "nous", "vous", "comme",
        "aussi", "etre", "avoir", "fait", "faire", "ete", "ont", "sera", "peut", "apres", "avant", "depuis",
        "pendant", "comment", "pourquoi", "quand", "encore", "deja", "bien", "fois", "nouveau", "nouvelle",
        // Names every folder's files share
        "note", "notes", "readme", "index", "todo", "handoff", "changelog", "untitled", "copy", "draft",
        "titre", "copie", "brouillon"
    )
}
