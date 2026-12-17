package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.utils.TemplateEngine
import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import java.time.Instant
import java.time.LocalDate

/** A console title that may get a page: [siblings] are other ids of the same game. */
data class PageCandidate(val titleId: String, val name: String, val siblings: List<String> = emptyList(), val lastPlayed: Instant? = null)

/** Where new pages go, learned from the existing ones. */
data class GamePageLayout(val root: String, val ownFolder: Boolean, val separator: Char)

/**
 * A page to create, before its text. [console] and [titleIds] are the console title's; a page the
 * owner adds from the Games tab (13.7, NG: New game) has neither.
 */
data class PagePlan(val path: String, val title: String, val aliases: List<String>, val titleIds: List<String>, val console: GameConsole?)

/** A page to create, with its text. */
data class NewGamePage(val plan: PagePlan, val content: String)

/** What a title typed in New game would get (13.7, NG): [GamePageCreation.checkNew]. */
sealed interface NewGameCheck {
    /** The page to write. */
    data class Ready(val plan: PagePlan) : NewGameCheck

    /** Why no page is written. */
    sealed interface Refusal : NewGameCheck

    /** A page is named exactly like the title ([GameNames.namedExactly]): [page] is offered instead. */
    data class Answered(val page: GamePage?) : Refusal

    /**
     * A note is already where the page would go, or its folder is there with another case:
     * [existing] is that note's path when it is known, [page] the game page it is, if it is one.
     */
    data class Taken(val existing: String?, val page: GamePage?) : Refusal

    /** Nothing of the title makes a file name. */
    data object NoTitle : Refusal

    /**
     * The title looks like [page]'s (13.7, the owner's A15): that page answers it by its first words
     * ("<game> 2" beside "<game>": a sequel). Asked, not refused: Create anyway writes [plan].
     */
    data class LooksLike(val page: GamePage, val plan: PagePlan) : NewGameCheck
}

/**
 * Pages for played games (13.3, XB4, pure): a played console title that no page claims gets a page
 * with the Other template, where the owner's game pages already are and named the way they are. A
 * page is never planned over a note, one created for a short name answers to its exact names only
 * (`game_match: exact`), and a sync creates at most [MAX_PER_SYNC] per console, the games played
 * most recently first. 13.7 (NG): New game writes the owner's typed title the same way
 * ([checkNew]), from the template of the kind chosen ([templatePath]).
 */
object GamePageCreation {

    /** The folder of the vault's templates. */
    private const val TEMPLATES = "99_System/Templates/"

    const val TEMPLATE_PATH = "${TEMPLATES}T_Game_Other.md"
    const val MAX_PER_SYNC = 50

    private const val MAX_KEY = 80
    private const val OTHER_TEMPLATE = "other"

    /**
     * What a page of [kind] holds in `game_template`: the kind's key, the vault's `other` for
     * [GameTemplate.OTHER] (whose key is empty).
     */
    fun templateKey(kind: GameTemplate): String = kind.key.ifEmpty { OTHER_TEMPLATE }

    /**
     * The vault's template for [kind] (13.7): `99_System/Templates/T_Game_<Words>.md`, Words being
     * [templateKey]'s parts between hyphens, each capitalised, joined by `_` (`souls-like` →
     * `T_Game_Souls_Like.md`, `co-op-roguelike` → `T_Game_Co_Op_Roguelike.md`, Other →
     * [TEMPLATE_PATH]).
     */
    fun templatePath(kind: GameTemplate): String {
        val words = templateKey(kind).split('-').filter { it.isNotEmpty() }
            .joinToString("_") { part -> part.replaceFirstChar { it.uppercaseChar() } }
        return "${TEMPLATES}T_Game_$words.md"
    }

    /** Characters a file name can't hold on one of the desktops (or that Obsidian's links refuse). */
    private const val FORBIDDEN = "\\/:*?\"<>|#^[]"
    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

    /** Most recently played first; a title never played comes last, in the order given. */
    private val recentFirst: Comparator<PageCandidate> = compareBy(nullsLast(reverseOrder<Instant>())) { it.lastPlayed }

    /**
     * Where the existing pages are: when at least half of them sit in a folder named like their file
     * (`<root>/<Key>/<Key>.md`), a new page goes the same way under the parent folder holding the most
     * of them; otherwise next to the others, in the folder holding the most pages (ties: the
     * alphabetically first). Keys keep the separator most of the existing keys use (`_` unless more
     * use spaces than underscores). Null without a game page: nothing to learn from.
     */
    fun layout(pages: List<GamePage>): GamePageLayout? {
        if (pages.isEmpty()) return null
        val own = pages.filter { it.folder.isNotEmpty() && it.folder.substringAfterLast('/') == it.key }
        val ownFolder = own.size * 2 >= pages.size
        val root = if (ownFolder) mostCommon(own.map { it.folder.substringBeforeLast('/', "") }) else mostCommon(pages.map { it.folder })
        val keys = pages.map { it.key }
        val separator = if (keys.count { ' ' in it } > keys.count { '_' in it }) ' ' else '_'
        return GamePageLayout(root, ownFolder, separator)
    }

    /**
     * A console's name as a page title: ™ ® © dropped, then made [oneLine] (whitespace runs one
     * space, trimmed, no control character).
     */
    fun pageTitle(consoleName: String): String = oneLine(consoleName.filterNot { it == '™' || it == '®' || it == '©' })

    /**
     * A title as a file name every clone of the vault takes: the invisible formatting characters of
     * [isInvisibleFormat] dropped (13.4), the characters a file system or a link refuses and control
     * characters made spaces, runs collapsed, dots and spaces dropped at the ends, spaces turned into
     * [separator], at most 80 characters; a Windows reserved name (CON, NUL, COM1…) gets a trailing
     * `_`. Empty when nothing is left.
     */
    fun keyOf(title: String, separator: Char): String {
        val words = StringBuilder()
        var space = false
        for (ch in title) {
            if (isInvisibleFormat(ch)) continue
            if (ch.isWhitespace() || ch.isISOControl() || ch in FORBIDDEN) {
                space = true
                continue
            }
            if (space && words.isNotEmpty()) words.append(' ')
            space = false
            words.append(ch)
        }
        var key = words.toString().trimEnd('.', ' ').trimStart('.', ' ').replace(' ', separator)
        if (key.length > MAX_KEY) {
            key = key.substring(0, MAX_KEY)
            if (key.last().isHighSurrogate()) key = key.dropLast(1)
            key = key.trimEnd('.', ' ', separator)
        }
        if (key.uppercase() in RESERVED) key += "_"
        return key
    }

    /**
     * The pages to create for [candidates]: one per game (candidates sharing a sibling id or the same
     * name make one page, all their ids linked to it), the most recently played first, at most
     * [limit]. A game some page already answers to gets none, nor one whose path is a note of
     * [takenPaths] (the notes under the layout's root, compared ignoring case: the desktop clones are
     * case-insensitive), or whose folder exists with another case, or that another plan of this call
     * takes. With [holdLookalikes] (13.4), a title that looks like a page ([GameNames.lookalike]: the
     * first words of its name or, since 14.1 (Q90), the other way round, or the same name with a
     * platform mark) is held back for the owner's call in the fold, and doesn't count toward [limit];
     * so is (14.1) one that looks like a title this call already planned, which keeps the page. Empty
     * without a layout.
     */
    fun plan(
        candidates: List<PageCandidate>,
        pages: List<GamePage>,
        takenPaths: Collection<String>,
        console: GameConsole,
        limit: Int = MAX_PER_SYNC,
        holdLookalikes: Boolean = true
    ): List<PagePlan> {
        val layout = layout(pages) ?: return emptyList()
        val taken = takenPaths.mapTo(HashSet()) { it.lowercase() }
        val planned = HashSet<String>()
        val out = mutableListOf<PagePlan>()
        for (group in groups(candidates)) {
            if (out.size >= limit) break
            val title = group.map { pageTitle(it.name) }.firstOrNull { it.isNotEmpty() } ?: continue
            if (answered(title, pages)) continue
            if (holdLookalikes && GameNames.lookalike(title, pages) != null) continue
            if (holdLookalikes && out.any { plan -> GameNames.looksAlike(title, plan.title) }) continue
            val key = keyOf(title, layout.separator)
            if (key.isEmpty()) continue
            val path = pathOf(layout, key)
            val lower = path.lowercase()
            if (lower in taken || lower in planned) continue
            if (layout.ownFolder && folderTakenWithAnotherCase(path.substringBeforeLast('/') + "/", takenPaths)) continue
            planned += lower
            // The console's own names as they read (™ ® © kept), one line each: YAML refuses a control character.
            val aliases = group.map { oneLine(it.name) }.filter { it.isNotEmpty() }.distinct().filter { it != title }
            out += PagePlan(path, title, aliases, group.map { it.titleId }.distinct(), console)
        }
        return out
    }

    /**
     * The page for one title (13.4: the fold's "Create a page"), a held-back lookalike included; null
     * when a page answers it, its path is taken, or there is no layout.
     */
    fun planOne(candidate: PageCandidate, pages: List<GamePage>, takenPaths: Collection<String>, console: GameConsole): PagePlan? =
        plan(listOf(candidate), pages, takenPaths, console, limit = 1, holdLookalikes = false).firstOrNull()

    /**
     * Where New game puts the first page of a vault that has none (13.7, the owner's A15: the empty
     * Games tab offers New game too): a `Games` folder at the vault's root, the page in a folder of
     * its own. The pages after it follow wherever the owner files it ([layout]).
     */
    val FIRST_LAYOUT = GamePageLayout(root = "Games", ownFolder = true, separator = '_')

    /** Where New game writes: the existing pages' [layout], else [FIRST_LAYOUT]. */
    fun newGameLayout(pages: List<GamePage>): GamePageLayout = layout(pages) ?: FIRST_LAYOUT

    /**
     * New game's check of a [title] the owner typed (13.7, NG): its page planned the way [plan] plans
     * a console title's (the layout learned from [pages], else [FIRST_LAYOUT]; [pageTitle], [keyOf],
     * the own folder), with no console and no alias (the owner chose the name). Refused when nothing
     * of the title makes a file name, when a page is named exactly like it ([GameNames.namedExactly]:
     * that page is offered), or when its path is a note of [takenPaths] ignoring case or its own
     * folder is there with another case (that note is offered, and the game page it is, if it is
     * one). A title a page answers only by its first words ("<game> 2" beside "<game>", the owner's
     * A15) is asked about: [NewGameCheck.LooksLike]. The first words of a page's name are planned as
     * typed: the owner chose them.
     */
    fun checkNew(title: String, pages: List<GamePage>, takenPaths: Collection<String>): NewGameCheck {
        val layout = newGameLayout(pages)
        val name = pageTitle(title)
        val key = keyOf(name, layout.separator)
        if (key.isEmpty()) return NewGameCheck.NoTitle
        GameNames.namedExactly(name, pages)?.let { return NewGameCheck.Answered(it) }
        // A page that answers it by its first words ("<game> 2" beside "<game>"): asked, then allowed (A15).
        val lookalike = if (answered(name, pages)) GameNames.answering(name, pages) else null
        val path = pathOf(layout, key)
        val lower = path.lowercase()
        takenPaths.firstOrNull { it.lowercase() == lower }?.let { existing ->
            return NewGameCheck.Taken(existing, pages.firstOrNull { it.path == existing })
        }
        val folder = path.substringBeforeLast('/') + "/"
        if (layout.ownFolder && folderTakenWithAnotherCase(folder, takenPaths)) {
            val folderLower = folder.lowercase()
            fun inThatFolder(other: String) = other.lowercase().startsWith(folderLower) && !other.startsWith(folder)
            val page = pages.filter { inThatFolder(it.path) }.minByOrNull { it.path }
            return NewGameCheck.Taken(page?.path ?: takenPaths.filter(::inThatFolder).minOrNull(), page)
        }
        val plan = PagePlan(path, name, aliases = emptyList(), titleIds = emptyList(), console = null)
        return if (lookalike != null) NewGameCheck.LooksLike(lookalike, plan) else NewGameCheck.Ready(plan)
    }

    /**
     * [newPages] checked again under the git lock (13.4), against what was read there: a page is kept
     * only when none of its titles is now linked or hidden (the owner may have linked or hidden one
     * during the sync), its path isn't a note of [takenPaths] ignoring case, its own folder isn't
     * there with another case, no page of [pages] now answers its title, and it looks like none.
     */
    fun recheck(
        newPages: List<NewGamePage>,
        links: GameLinks,
        console: GameConsole,
        pages: List<GamePage>,
        takenPaths: Collection<String>
    ): List<NewGamePage> {
        val taken = takenPaths.mapTo(HashSet()) { it.lowercase() }
        return newPages.filter { page ->
            val plan = page.plan
            plan.titleIds.none { links.consolePage(console, it) != null || links.isHidden(console, it) } &&
                plan.path.lowercase() !in taken &&
                !(inOwnFolder(plan.path) && folderTakenWithAnotherCase(plan.path.substringBeforeLast('/') + "/", takenPaths)) &&
                !answered(plan.title, pages) &&
                GameNames.lookalike(plan.title, pages) == null
        }
    }

    /**
     * The page's text: the vault's template when there is one ([template], its placeholders filled,
     * the game's keys set and everything else of it kept), else the same frontmatter built here,
     * then the title as the heading. A console sync's page is of the Other kind, in the template's
     * state (the backlog when it has none) and marked `game_match: exact`; New game (13.7, NG) passes
     * the owner's [kind] and [state], and [exactName] false: the page answers to its names as the
     * owner's own pages do.
     */
    fun render(
        plan: PagePlan,
        template: String?,
        started: LocalDate?,
        today: LocalDate,
        kind: GameTemplate = GameTemplate.OTHER,
        state: GameState? = null,
        exactName: Boolean = true
    ): NewGamePage {
        val title = plan.title
        val content = if (!template.isNullOrBlank()) {
            var text = TemplateEngine.apply(template, title, now = today.atStartOfDay())
            text = FrontmatterLines.set(text, "title", VaultSchema.doubleQuoted(title))
            text = withAliases(text, plan.aliases)
            text = FrontmatterLines.set(text, GamePages.TEMPLATE_KEY, templateKey(kind))
            if (exactName) text = FrontmatterLines.set(text, GamePages.MATCH_KEY, GamePages.MATCH_EXACT)
            if (started != null) text = FrontmatterLines.set(text, "started", VaultSchema.singleQuoted(started.toString()))
            if (state != null) {
                text = FrontmatterLines.set(text, GamePages.STATE_KEY, GamePages.stateValue(state))
            } else if (FrontmatterLines.get(text, GamePages.STATE_KEY).isNullOrBlank()) {
                text = FrontmatterLines.set(text, GamePages.STATE_KEY, GameState.BACKLOG.key)
            }
            text
        } else {
            val extra = buildList {
                add(GamePages.TEMPLATE_KEY to templateKey(kind))
                add(GamePages.STATE_KEY to GamePages.stateValue(state ?: GameState.BACKLOG))
                if (exactName) add(GamePages.MATCH_KEY to GamePages.MATCH_EXACT)
                if (started != null) add("started" to VaultSchema.singleQuoted(started.toString()))
                add(GamePages.PLAYED_BEFORE_KEY to "''")
                add(GameMaps.KEY to "[]")
            }
            withAliases(VaultSchema.frontmatter(title = title, path = plan.path, date = today, extra = extra), plan.aliases) + "\n# $title\n"
        }
        return NewGamePage(plan, content)
    }

    private fun withAliases(content: String, aliases: List<String>): String =
        if (aliases.isEmpty()) content else FrontmatterLines.setList(content, "aliases", aliases.map(VaultSchema::doubleQuoted))

    /** Some page answers to [title], by its names (the prefix rule included), a tie between two pages too. */
    private fun answered(title: String, pages: List<GamePage>): Boolean = GameNames.answered(title, pages)

    /** A plan in a folder named like its file (`<root>/<Key>/<Key>.md`), the owner's own-folder layout. */
    private fun inOwnFolder(path: String): Boolean {
        val folder = path.substringBeforeLast('/', "")
        return folder.isNotEmpty() && folder.substringAfterLast('/') == path.substringAfterLast('/').removeSuffix(".md")
    }

    private fun folderTakenWithAnotherCase(folder: String, takenPaths: Collection<String>): Boolean {
        val lower = folder.lowercase()
        return takenPaths.any { it.lowercase().startsWith(lower) && !it.startsWith(folder) }
    }

    private fun pathOf(layout: GamePageLayout, key: String): String =
        (if (layout.ownFolder) listOf(layout.root, key, "$key.md") else listOf(layout.root, "$key.md"))
            .filter { it.isNotEmpty() }
            .joinToString("/")

    private fun mostCommon(values: List<String>): String =
        values.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .first().key

    /** The candidates as games: sharing an id (either way, or a sibling) or the same name; each and all most recent first. */
    private fun groups(candidates: List<PageCandidate>): List<List<PageCandidate>> {
        val parent = IntArray(candidates.size) { it }
        fun root(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        val names = candidates.map { GameNames.normalize(pageTitle(it.name)) }
        for (i in candidates.indices) {
            for (j in i + 1 until candidates.size) {
                val a = candidates[i]
                val b = candidates[j]
                val same = a.titleId in b.siblings || b.titleId in a.siblings || a.siblings.any { it in b.siblings } ||
                    (names[i].isNotEmpty() && names[i] == names[j])
                if (!same) continue
                val ra = root(i)
                val rb = root(j)
                if (ra != rb) parent[maxOf(ra, rb)] = minOf(ra, rb)
            }
        }
        return candidates.indices.groupBy { root(it) }.values
            .map { members -> members.map { candidates[it] }.sortedWith(recentFirst) }
            .sortedWith { a, b -> recentFirst.compare(a.first(), b.first()) }
    }
}
