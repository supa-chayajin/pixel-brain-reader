package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.utils.TemplateEngine
import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import java.time.LocalDateTime

/**
 * A game folder's note kinds (13.6, GV1). [key]: the fallback note's tag; [folder]: the canonical
 * subfolder; [template]: its file in `99_System/Templates/`; [prefixes]: the title words a
 * hand-written note may start with. The keys, folders and templates are persisted: never rename one.
 */
enum class GuideKind(
    val key: String,
    val folder: String,
    val label: String,
    val newLabel: String,
    val template: String,
    val prefixes: List<String>
) {
    BUILD("build", "Builds", "Builds", "New build", "T_Build.md", listOf("Build")),
    BOSS("boss", "Bosses", "Bosses", "New boss", "T_Boss.md", listOf("Boss")),
    QUEST("quest", "Quests", "Quests", "New quest", "T_Quest.md", listOf("Quest", "Quête")),
    GUIDE("guide", "Guides", "Guides", "New guide", "T_Guide.md", listOf("Guide"))
}

/**
 * One note of a game folder's kinds (13.6, GV1). [title]: the frontmatter title, else the first
 * `# ` heading, else the file name (`_` → space). [label]: [title] without its leading emoji or
 * symbols and without a leading "<prefix>:" ("⚔️ Build: Ember duelist" → "Ember duelist").
 * [idea]: its one-line idea ([GameGuides.idea]); null when it has none.
 */
data class GuideNote(
    val path: String,
    val kind: GuideKind,
    val title: String,
    val label: String,
    val idea: String?,
    val pinned: Boolean = false
)

/**
 * The game page's Builds & guides card (13.6, GV1). [groups]: the kinds that hold notes, in enum
 * order, each with the pinned one first, then labels A→Z (ignoring case), then paths.
 * [otherNotes]: the folder's other notes, sorted, what the page's Notes card lists.
 */
data class GameGuidesView(
    val groups: Map<GuideKind, List<GuideNote>> = emptyMap(),
    val otherNotes: List<String> = emptyList()
) {
    val pinned: GuideNote? get() = groups[GuideKind.BUILD]?.firstOrNull { it.pinned }
    val isEmpty: Boolean get() = groups.isEmpty()

    companion object {
        val EMPTY = GameGuidesView()
    }
}

/** What writing a new guide note did (13.6, GV2). */
sealed interface GuideCreateResult {
    data class Created(val path: String, val fromTemplate: Boolean) : GuideCreateResult

    /** The name makes no file name. */
    data object NoName : GuideCreateResult

    /** The game's page is at the vault's root: it has no folder of its own. */
    data object NoFolder : GuideCreateResult

    /** A read-only device (VaultWriteGate.refuses() already said so). */
    data object Refused : GuideCreateResult

    /** 99 names taken, or the save failed. */
    data object Failed : GuideCreateResult
}

/**
 * The notes beside a game's page (13.6, GV1/GV2, pure): the game folder's `Builds/`, `Bosses/`,
 * `Quests/` and `Guides/` subfolders (any case, any depth below them), each note with its one-line
 * idea; the pinned build (`game_build` on the page); and the new notes the card writes from the
 * vault's templates (`T_Build.md` …), or in a built-in shape while a template is missing. A guide
 * note never carries `game_template`: it would become a game page. Hand-written scans, no regex.
 */
object GameGuides {

    const val IDEA_KEY = "idea"
    const val GAME_KEY = "game"
    const val IDEA_MAX = 120
    const val TEMPLATES = "99_System/Templates/"

    /** Highest " (n)" a new note's name takes before the write gives up. */
    private const val MAX_COPIES = 99

    /** Characters a wikilink can't hold in its target or its alias. */
    private const val LINK_BREAKERS = "[]|#^"

    fun templatePath(kind: GuideKind): String = TEMPLATES + kind.template

    /**
     * [path]'s kind: a `.md` under a direct child of [gameFolder] named like a kind's folder (any
     * case, any depth); null otherwise or when [gameFolder] is empty.
     */
    fun kindOf(gameFolder: String, path: String): GuideKind? {
        if (gameFolder.isEmpty() || !path.endsWith(".md")) return null
        val prefix = "$gameFolder/"
        if (!path.startsWith(prefix)) return null
        val rest = path.substring(prefix.length)
        val child = rest.substringBefore('/', "")
        // A note right in the game folder has no child folder.
        if (child.isEmpty() || rest.length <= child.length + 1) return null
        return GuideKind.entries.firstOrNull { it.folder.equals(child, ignoreCase = true) }
    }

    /** The frontmatter title, else the first `# ` heading, else the file name (`_` → space). */
    fun titleOf(path: String, content: String): String {
        FrontmatterLines.get(content, "title")?.let(::oneLine)?.takeIf { it.isNotEmpty() }?.let { return it }
        bodyLines(content).firstOrNull { it.trimEnd('\r').startsWith("# ") }
            ?.trimEnd('\r')?.removePrefix("# ")?.let(::oneLine)?.takeIf { it.isNotEmpty() }?.let { return it }
        return path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')
    }

    /**
     * [title] without its leading emoji or symbols and without a leading "<prefix>:" (any case, a
     * space before the colon allowed); [title] itself when nothing is left.
     */
    fun label(title: String, kind: GuideKind): String {
        var start = 0
        while (start < title.length) {
            val cp = title.codePointAt(start)
            if (Character.isLetterOrDigit(cp)) break
            start += Character.charCount(cp)
        }
        var rest = title.substring(start)
        for (prefix in kind.prefixes) {
            if (!rest.regionMatches(0, prefix, 0, prefix.length, ignoreCase = true)) continue
            val after = rest.substring(prefix.length).trimStart()
            if (after.startsWith(":")) {
                rest = after.substring(1)
                break
            }
        }
        val label = rest.trim()
        return if (hasLetterOrDigit(label)) label else title.trim()
    }

    /**
     * The one-line idea: the frontmatter's `idea`, else the body's first plain paragraph line
     * (headings, list and task items, tables, quotes, embeds, HTML, `%%` comments, fenced code and
     * rules skipped); links made text, emphasis and backticks removed, one line, at most [IDEA_MAX]
     * characters with `…`. A value with no letter or digit, or that starts with `{{`, is none.
     */
    fun idea(content: String): String? {
        FrontmatterLines.get(content, IDEA_KEY)?.let(::cleaned)?.let { return it }
        var fenced = false
        var comment = false
        for (raw in bodyLines(content)) {
            val line = raw.trimEnd('\r').trim()
            if (comment) {
                if (line.contains("%%")) comment = false
                continue
            }
            if (line.startsWith("```") || line.startsWith("~~~")) {
                fenced = !fenced
                continue
            }
            if (fenced || line.isEmpty()) continue
            if (line.startsWith("%%")) {
                // A comment that doesn't close on its own line runs to the next `%%`.
                if (occurrences(line, "%%") % 2 == 1) comment = true
                continue
            }
            if (!isPlainLine(line)) continue
            cleaned(line)?.let { return it }
        }
        return null
    }

    fun note(path: String, kind: GuideKind, content: String, pinned: Boolean = false): GuideNote {
        val title = titleOf(path, content)
        return GuideNote(path, kind, title, label(title, kind), idea(content), pinned)
    }

    /**
     * The card's view from [notes] (path to content: the four kinds' notes) and [others] (the
     * folder's other notes). The pin is [page]'s `game_build` resolved by [pinnedPath] among the
     * builds.
     */
    fun view(page: GamePage, notes: List<Pair<String, String>>, others: List<String>): GameGuidesView {
        val kinds = notes.mapNotNull { (path, content) -> kindOf(page.folder, path)?.let { Triple(path, it, content) } }
        val pinned = pinnedPath(page.build, kinds.filter { it.second == GuideKind.BUILD }.map { it.first })
        val order = compareBy<GuideNote>({ !it.pinned }, { it.label.lowercase() }, { it.path })
        val groups = GuideKind.entries.mapNotNull { kind ->
            val list = kinds.filter { it.second == kind }.map { (path, _, content) -> note(path, kind, content, pinned = path == pinned) }
            if (list.isEmpty()) null else kind to list.sortedWith(order)
        }.toMap()
        return GameGuidesView(groups, others.sorted())
    }

    /**
     * Whether a guide note found in [page]'s folder is the page's (13.6): always when the page has the
     * folder to itself (named like it, as [GamePageCreation] lays a page out in its own folder); in a
     * folder several pages share, only when the note's `game` key links the page (the link [render]
     * writes, or the page's bare name).
     */
    fun belongsTo(page: GamePage, content: String): Boolean {
        if (page.folder.substringAfterLast('/') == page.key) return true
        val target = pinTarget(FrontmatterLines.get(content, GAME_KEY)) ?: return false
        return target.equals(page.path.removeSuffix(".md"), ignoreCase = true) || target.equals(page.key, ignoreCase = true)
    }

    /**
     * `game_build`'s target: a `[[link]]` (or `![[embed]]`) taken out of its brackets, its `|alias`
     * and `#heading` dropped; then `./` and `.md` removed, trimmed; null when blank. A plain value is
     * a path as written ([pinValue]'s quoted form, for a path a link can't hold).
     */
    fun pinTarget(raw: String?): String? {
        var value = raw?.trim().orEmpty()
        if (value.startsWith("![[")) value = value.substring(1)
        if (value.startsWith("[[") && value.endsWith("]]") && value.length >= 4) {
            value = value.substring(2, value.length - 2).substringBefore('|').substringBefore('#')
        }
        value = value.trim().removePrefix("./").removeSuffix(".md").trim()
        return value.takeIf { it.isNotEmpty() }
    }

    /**
     * The build [raw] names among [builds] (paths with `.md`): the exact path, else a case-insensitive
     * match, else a unique `…/<target>` ending (when the target has a `/`), else a unique file name;
     * null when none or several match.
     */
    fun pinnedPath(raw: String?, builds: List<String>): String? {
        val target = pinTarget(raw) ?: return null
        val bare = builds.map { it to it.removeSuffix(".md") }
        bare.firstOrNull { it.second == target }?.let { return it.first }
        val rules: List<(String) -> Boolean> = listOfNotNull(
            { it.equals(target, ignoreCase = true) },
            if ('/' in target) { path: String -> path.endsWith("/$target", ignoreCase = true) } else null,
            { it.substringAfterLast('/').equals(target.substringAfterLast('/'), ignoreCase = true) }
        )
        for (rule in rules) {
            val found = bare.filter { rule(it.second) }
            if (found.size == 1) return found.single().first
            if (found.size > 1) return null
        }
        return null
    }

    /** The YAML value kept for a pinned [buildPath]: a quoted `[[link]]`, or the quoted path when a link can't hold it. */
    fun pinValue(buildPath: String): String {
        val bare = buildPath.removeSuffix(".md")
        return if (bare.any { it in LINK_BREAKERS }) VaultSchema.doubleQuoted(bare) else VaultSchema.doubleQuoted("[[$bare]]")
    }

    /**
     * "<gameFolder>/<the existing child named like kind.folder, any case, else kind.folder>".
     * [childFolders]: the game folder's subfolder names on disk.
     */
    fun folderFor(gameFolder: String, kind: GuideKind, childFolders: List<String>): String {
        val child = childFolders.firstOrNull { it == kind.folder }
            ?: childFolders.sorted().firstOrNull { it.equals(kind.folder, ignoreCase = true) }
            ?: kind.folder
        return "$gameFolder/$child"
    }

    /**
     * "<folder>/<key>.md", then "<folder>/<key> (2).md" … " (99)", with key =
     * [GamePageCreation.keyOf] (spaces kept); empty when the key is empty.
     */
    fun candidatePaths(folder: String, name: String): List<String> {
        val key = GamePageCreation.keyOf(name.trim(), ' ')
        if (key.isEmpty()) return emptyList()
        return listOf("$folder/$key.md") + (2..MAX_COPIES).map { "$folder/$key ($it).md" }
    }

    /**
     * "[[<path without .md>|<title made one line, without [ ] |>]]", or "[[<path without .md>]]"
     * when nothing is left of the title; null when the path holds a character a link can't hold.
     */
    fun wikiLink(path: String, title: String): String? {
        val bare = path.removeSuffix(".md")
        if (bare.isEmpty() || bare.any { it in LINK_BREAKERS }) return null
        val alias = oneLine(title.filterNot { it == '[' || it == ']' || it == '|' })
        return if (alias.isEmpty()) "[[$bare]]" else "[[$bare|$alias]]"
    }

    fun backLink(page: GamePage): String? = wikiLink(page.path, page.title)

    /** The form's fields: [IDEA_KEY] first, then the template's own variables without [IDEA_KEY] and [GAME_KEY]. */
    fun formFields(template: String?): List<String> =
        listOf(IDEA_KEY) + template?.let(TemplateEngine::variables).orEmpty().filter { it != IDEA_KEY && it != GAME_KEY }.distinct()

    /**
     * The new note: [template] filled (its `{{title}}`, the form's [values], `{{idea}}` and
     * `{{game}}` too), then `title`, `game` (the link back to [page]) and `idea` set in its
     * frontmatter; without a template, the vault's frontmatter with those keys and the tags
     * `gaming` and the kind's, then the name as the heading. A `game_template` the template carried
     * is dropped: the note would become a game page.
     */
    fun render(
        kind: GuideKind,
        page: GamePage,
        path: String,
        name: String,
        values: Map<String, String>,
        template: String?,
        /** The moment the note is written: its day for the dates, its time for `{{time}}`. */
        now: LocalDateTime
    ): String {
        val today = now.toLocalDate()
        val title = oneLine(name.trim())
        val idea = oneLine(values[IDEA_KEY].orEmpty())
        val back = backLink(page)
        val ideaValue = if (idea.isEmpty()) "''" else VaultSchema.doubleQuoted(idea)
        if (template.isNullOrBlank()) {
            val extra = listOfNotNull(back?.let { GAME_KEY to VaultSchema.doubleQuoted(it) }, IDEA_KEY to ideaValue)
            return VaultSchema.frontmatter(title = title, path = path, date = today, tags = listOf("gaming", kind.key), extra = extra) +
                "\n# $title\n"
        }
        val filled = values.filterKeys { it != GAME_KEY && it != IDEA_KEY } + (IDEA_KEY to idea) + (GAME_KEY to back.orEmpty())
        var text = TemplateEngine.apply(template, title, filled, now = now)
        text = FrontmatterLines.set(text, "title", VaultSchema.doubleQuoted(title))
        if (back != null) text = FrontmatterLines.set(text, GAME_KEY, VaultSchema.doubleQuoted(back))
        text = FrontmatterLines.set(text, IDEA_KEY, ideaValue)
        return FrontmatterLines.remove(text, GamePages.TEMPLATE_KEY)
    }

    // --- Text helpers ----------------------------------------------------------------------------

    /** A plain paragraph line: no heading, list or task item, table, quote, embed, HTML or rule. */
    private fun isPlainLine(line: String): Boolean {
        val first = line.first()
        if (first == '#' || first == '|' || first == '>' || first == '!' || first == '<') return false
        if ((first == '-' || first == '*' || first == '+') && (line.length == 1 || line[1] == ' ' || line[1] == '\t')) return false
        if (isRule(line)) return false
        val digits = line.takeWhile { it.isDigit() }.length
        if (digits > 0 && digits < line.length && (line[digits] == '.' || line[digits] == ')') &&
            (digits + 1 == line.length || line[digits + 1] == ' ')
        ) {
            return false
        }
        return true
    }

    /** `---`, `***`, `___`: three or more of one of them, spaces between allowed. */
    private fun isRule(line: String): Boolean {
        val marks = line.filterNot { it == ' ' || it == '\t' }
        return marks.length >= 3 && marks.first() in "-*_" && marks.all { it == marks.first() }
    }

    /** [raw] as the card shows it, or null when it is no idea (no letter or digit, or a `{{placeholder}}`). */
    private fun cleaned(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{{")) return null
        val text = oneLine(stripInline(trimmed))
        if (!hasLetterOrDigit(text)) return null
        return cut(text, IDEA_MAX)
    }

    /** `[[a|b]]` → b, `[[a]]` → a's last segment, `[t](u)` → t; `**`, `__` and backticks removed. */
    private fun stripInline(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (text.startsWith("[[", i)) {
                val close = text.indexOf("]]", i + 2)
                if (close > 0) {
                    val inner = text.substring(i + 2, close)
                    val alias = inner.substringAfter('|', "")
                    out.append(if (alias.isNotBlank()) alias.trim() else inner.substringBefore('#').substringAfterLast('/').trim())
                    i = close + 2
                    continue
                }
            }
            if (text[i] == '[') {
                val close = text.indexOf(']', i + 1)
                if (close > 0 && close + 1 < text.length && text[close + 1] == '(') {
                    val end = text.indexOf(')', close + 2)
                    if (end > 0) {
                        out.append(text.substring(i + 1, close))
                        i = end + 1
                        continue
                    }
                }
            }
            out.append(text[i])
            i++
        }
        return out.toString().replace("**", "").replace("__", "").replace("`", "")
    }

    /** [text] cut at [max] characters with `…`, never between the two halves of a surrogate pair. */
    private fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        var end = max - 1
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun hasLetterOrDigit(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun occurrences(text: String, part: String): Int {
        var count = 0
        var from = text.indexOf(part)
        while (from >= 0) {
            count++
            from = text.indexOf(part, from + part.length)
        }
        return count
    }

    /**
     * The note's lines after its frontmatter (all of them without one), the block found as the `idea`
     * key is ([FrontmatterLines]): leading blank lines and the legacy hollow block included.
     */
    private fun bodyLines(content: String): List<String> = content.split("\n").drop(FrontmatterLines.bodyStart(content))
}
