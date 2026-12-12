package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import java.security.MessageDigest
import java.time.LocalDate

/** Where a game stands (RFC-009 §5). The key is what the page's `game_state` holds: never rename one. */
enum class GameState(val key: String, val label: String, val group: GameGroup) {
    PLAYING("playing", "Playing", GameGroup.PLAYING),
    NEXT("next", "Next", GameGroup.NEXT),
    PAUSED("paused", "Paused", GameGroup.BACKLOG),
    BACKLOG("backlog", "Backlog", GameGroup.BACKLOG),
    DONE("done", "Done", GameGroup.DONE),
    HUNDRED("100", "100%", GameGroup.DONE);

    companion object {
        /** A missing or unknown value is the backlog; "100%" reads as [HUNDRED]. */
        fun fromKey(raw: String?): GameState {
            val key = raw?.trim()?.lowercase()?.removeSuffix("%") ?: return BACKLOG
            return entries.firstOrNull { it.key == key } ?: BACKLOG
        }
    }
}

/** The Games tab's four groups, in order (RFC-009 §4.1). */
enum class GameGroup(val label: String) { PLAYING("Playing"), NEXT("Next"), BACKLOG("Backlog"), DONE("Done") }

/**
 * The templates: the six of D5, then Platformer and Action-adventure (13.1, the owner's interview of
 * 2026-11-16). The key is the page's `game_template`; an unknown one (the vault's `other`) shows as
 * [OTHER]. Keys are persisted in the pages: never rename one. 13.7 (A4) renamed two, once, to keys
 * named by genre ([CO_OP_ROGUELIKE], [COLLECTATHON]): a page still carrying an old key reads as its
 * new kind through [RENAMED].
 */
enum class GameTemplate(val key: String, val label: String) {
    SOULS_LIKE("souls-like", "Souls-like"),
    CO_OP_ROGUELIKE("co-op-roguelike", "Co-op roguelike"),
    ROGUELITE("roguelite", "Roguelite"),
    OPEN_WORLD("open-world", "Open world"),
    SURVIVAL_HORROR("survival-horror", "Survival horror"),
    COLLECTATHON("collectathon", "Collectathon"),
    PLATFORMER("platformer", "Platformer"),
    ACTION_ADVENTURE("action-adventure", "Action-adventure"),
    OTHER("", "Other");

    companion object {
        /**
         * The keys 13.7 renamed (A4), by the SHA-256 ([sha256Hex]) of the old key, trimmed and
         * lower-cased: the old keys named a game and a brand, and this repository is public, so it
         * holds their hashes only. The owner's pages keep an old key until the vault is rewritten.
         */
        internal val RENAMED: Map<String, GameTemplate> = mapOf(
            "81d7215f19fc1cc1cc6475d9c30ddd4f3ea4fbf2315eda0cbd51791362f2ece7" to CO_OP_ROGUELIKE,
            "42ee150e0f7c475178a78cf34795a4398eb968dc28e104f857240538f860a54f" to COLLECTATHON
        )

        fun fromKey(raw: String?): GameTemplate = fromKey(raw, RENAMED)

        /**
         * [raw] trimmed and lower-cased: a current key is its kind; else a key whose hash is in
         * [renamed] is the kind it was renamed to; anything else (the vault's `other`, a blank) is
         * [OTHER].
         */
        internal fun fromKey(raw: String?, renamed: Map<String, GameTemplate>): GameTemplate {
            val key = raw?.trim()?.lowercase().orEmpty()
            if (key.isEmpty()) return OTHER
            entries.firstOrNull { it.key.isNotEmpty() && it.key == key }?.let { return it }
            return renamed[sha256Hex(key)] ?: OTHER
        }

        /** [text]'s SHA-256 (UTF-8) in lower-case hex. */
        internal fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}

/**
 * One game's page in the vault: any note whose frontmatter has [GamePages.TEMPLATE_KEY], wherever it
 * lives (the owner's are in their area for games) except `99_System/`, where the templates are.
 * [key] is the file name without `.md`: what a Timeline line's marker names. [playedBefore] is the
 * play time the owner typed from the console (hours), counted under the sessions until PSN measures
 * the game itself. [maps]: its `game_maps` (13.2), the first one the main map. [exactName] (13.3):
 * `game_match: exact`, the page answers to its exact names only (a page the sync created). [cover]
 * (13.4, P5): its `game_cover` as [GameCovers.target] reads it, the owner's own picture; null without
 * one or when it names something a picture can't be. [favorite] (13.5, FV4): `game_favorite: true`,
 * the owner's star ([GamePages.isFavorite]). [build] (13.6, GV1): its `game_build` as written, the
 * pinned build ([GameGuides.pinnedPath] resolves it among the folder's builds); null without one.
 */
data class GamePage(
    val path: String,
    val title: String,
    val aliases: List<String>,
    val template: GameTemplate,
    val state: GameState,
    val started: LocalDate?,
    val finished: LocalDate?,
    val playedBefore: Double? = null,
    val maps: List<GameMap> = emptyList(),
    val exactName: Boolean = false,
    val cover: String? = null,
    val favorite: Boolean = false,
    val build: String? = null
) {
    val key: String get() = path.substringAfterLast('/').removeSuffix(".md")
    val folder: String get() = path.substringBeforeLast('/', "")

    /** Every name the page answers to: its title, then its aliases. */
    val names: List<String> get() = (listOf(title) + aliases).filter { it.isNotBlank() }.distinct()
}

/** Reads and edits game pages (pure). */
object GamePages {

    const val TEMPLATE_KEY = "game_template"
    const val STATE_KEY = "game_state"
    const val PLAYED_BEFORE_KEY = "played_before"

    /**
     * 13.3: `game_match: exact` marks a page that answers to its exact names only, so a page the
     * sync created for "Glass Tower" never takes a later "Glass Tower Dungeons" by its first words.
     */
    const val MATCH_KEY = "game_match"
    const val MATCH_EXACT = "exact"

    /** 13.5 (FV4): a starred page carries `game_favorite: true`; unstarring removes the key. Persisted: never rename. */
    const val FAVORITE_KEY = "game_favorite"

    /** 13.6 (GV1): the pinned build, `"[[<build path without .md>]]"`; unpinning removes the key. Persisted: never rename. */
    const val BUILD_KEY = "game_build"

    /** The vault's templates live here and carry [TEMPLATE_KEY] too: a template is never a game. */
    private const val TEMPLATES_ROOT = "99_System/"

    /** The page in [content], or null when it isn't a game page. */
    fun parse(path: String, content: String): GamePage? {
        if (!path.endsWith(".md") || path.startsWith(TEMPLATES_ROOT)) return null
        val template = FrontmatterLines.get(content, TEMPLATE_KEY) ?: return null
        return GamePage(
            path = path,
            title = titleOf(path, content),
            aliases = FrontmatterLines.getList(content, "aliases").map { it.trim() }.filter { it.isNotEmpty() },
            template = GameTemplate.fromKey(template),
            state = GameState.fromKey(FrontmatterLines.get(content, STATE_KEY)),
            started = date(FrontmatterLines.get(content, "started")),
            finished = date(FrontmatterLines.get(content, "finished")),
            playedBefore = hours(FrontmatterLines.get(content, PLAYED_BEFORE_KEY)),
            maps = GameMaps.parse(FrontmatterLines.getList(content, GameMaps.KEY)),
            exactName = FrontmatterLines.get(content, MATCH_KEY)?.trim()?.lowercase() == MATCH_EXACT,
            cover = GameCovers.target(FrontmatterLines.get(content, GameCovers.KEY)),
            favorite = isFavorite(content),
            build = FrontmatterLines.get(content, BUILD_KEY)?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    /**
     * True only for a `true` value (any case, quoted or not: Obsidian's ticked checkbox writes it
     * bare). `false` (its unticked one), empty or anything else: not a favorite.
     */
    fun isFavorite(content: String): Boolean = FrontmatterLines.get(content, FAVORITE_KEY)?.trim()?.lowercase() == "true"

    /**
     * [content] starred or not (13.5, FV3/FV4). Starring writes `game_favorite: true` in place, or
     * before the closing `---` when the key is absent; unstarring removes the key, a `false` or an
     * empty value included. Already as asked (starred and starring, no key and unstarring):
     * unchanged, so no line and no date move. A change moves `date_updated` to [today] when the page
     * has it, as a state change does (default 6). Every other byte kept.
     */
    fun withFavorite(content: String, favorite: Boolean, today: LocalDate): String {
        val next = when {
            favorite && isFavorite(content) -> return content
            favorite -> FrontmatterLines.set(content, FAVORITE_KEY, "true")
            FrontmatterLines.get(content, FAVORITE_KEY) == null -> return content
            else -> FrontmatterLines.remove(content, FAVORITE_KEY)
        }
        if (next == content || FrontmatterLines.get(next, "date_updated") == null) return next
        return FrontmatterLines.set(next, "date_updated", VaultSchema.singleQuoted(today.toString()))
    }

    /**
     * [content] with [buildPath] pinned (13.6, GV1) or, null, unpinned: `game_build` set to
     * [GameGuides.pinValue], or removed. Already as asked (that build pinned, or no key and
     * unpinning): unchanged, so no line and no date move. A change moves `date_updated` to [today]
     * when the page has it. Every other byte kept.
     */
    fun withBuild(content: String, buildPath: String?, today: LocalDate): String {
        val current = FrontmatterLines.get(content, BUILD_KEY)
        val next = when {
            buildPath == null && current == null -> return content
            buildPath == null -> FrontmatterLines.remove(content, BUILD_KEY)
            GameGuides.pinTarget(current) == buildPath.removeSuffix(".md") -> return content
            else -> FrontmatterLines.set(content, BUILD_KEY, GameGuides.pinValue(buildPath))
        }
        if (next == content || FrontmatterLines.get(next, "date_updated") == null) return next
        return FrontmatterLines.set(next, "date_updated", VaultSchema.singleQuoted(today.toString()))
    }

    /**
     * Hours as the owner types them: `228`, `228.5`, `228,5`, `228 h`, `228h30` or `228:30`; null
     * when blank, negative or anything else. Hand-written matching, no regex word boundaries.
     */
    fun hours(raw: String?): Double? {
        val text = raw?.trim()?.lowercase()?.replace(" ", "")?.removeSuffix("h") ?: return null
        if (text.isEmpty()) return null
        HOURS_MINUTES.matchEntire(text)?.let { m ->
            val minutes = m.groupValues[2].toInt()
            return if (minutes < 60) m.groupValues[1].toInt() + minutes / 60.0 else null
        }
        return DECIMAL.matchEntire(text)?.value?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it >= 0 }
    }

    private val HOURS_MINUTES = Regex("^(\\d{1,5})[h:](\\d{1,2})$")
    private val DECIMAL = Regex("^\\d{1,5}(?:[.,]\\d{1,2})?$")

    /**
     * [content] with [hours] written to `played_before` (whole hours without decimals, else one
     * decimal) and today in `date_updated`; null [hours] empties the key. Every other byte kept.
     */
    fun withPlayedBefore(content: String, hours: Double?, today: LocalDate): String {
        val value = when {
            hours == null -> "''"
            hours == Math.floor(hours) -> hours.toLong().toString()
            else -> String.format(java.util.Locale.ROOT, "%.1f", hours)
        }
        var next = FrontmatterLines.set(content, PLAYED_BEFORE_KEY, value)
        if (next != content && FrontmatterLines.get(next, "date_updated") != null) {
            next = FrontmatterLines.set(next, "date_updated", VaultSchema.singleQuoted(today.toString()))
        }
        return next
    }

    /** What `game_state` holds for [state]: its key, quoted for 100% (`'100'`, so YAML keeps a string). */
    fun stateValue(state: GameState): String = state.key.let { if (it == GameState.HUNDRED.key) VaultSchema.singleQuoted(it) else it }

    /** [content] with [state] written to `game_state` and today in `date_updated`; every other byte kept. */
    fun withState(content: String, state: GameState, today: LocalDate): String {
        var next = FrontmatterLines.set(content, STATE_KEY, stateValue(state))
        if (FrontmatterLines.get(next, "date_updated") != null) {
            next = FrontmatterLines.set(next, "date_updated", VaultSchema.singleQuoted(today.toString()))
        }
        if (state == GameState.PLAYING && FrontmatterLines.get(next, "started").isNullOrBlank()) {
            next = FrontmatterLines.set(next, "started", VaultSchema.singleQuoted(today.toString()))
        }
        if ((state == GameState.DONE || state == GameState.HUNDRED) && FrontmatterLines.get(next, "finished").isNullOrBlank()) {
            next = FrontmatterLines.set(next, "finished", VaultSchema.singleQuoted(today.toString()))
        }
        return next
    }

    /**
     * A sync's correction of a page's `started` (13.4): [start] written (`'yyyy-MM-dd'`) when the key
     * is missing or blank, or when it reads exactly [sameAs] (what the page's creation wrote, the
     * title's last played day) and [start] is earlier; any other date is the owner's and stays.
     * `date_updated` doesn't move: the owner changed nothing.
     */
    fun withEarlierStart(content: String, start: LocalDate, sameAs: LocalDate?): String {
        val current = FrontmatterLines.get(content, "started")?.trim()
        val write = current.isNullOrEmpty() || (sameAs != null && current == sameAs.toString() && start.isBefore(sameAs))
        return if (write) FrontmatterLines.set(content, "started", VaultSchema.singleQuoted(start.toString())) else content
    }

    /**
     * The page's own text for the app's game page (RFC-009 §4.2): the note without its frontmatter,
     * its title, its checklists (tickable cards there) and the derived 🏆 and 🎖️ sections' own lines
     * (the trophy and achievement cards). A line the owner wrote inside a derived section is shown as
     * written (13.4: the sync keeps it too). A heading left with nothing under it goes too. Blank when
     * the page holds only checklists.
     */
    fun prose(content: String): String {
        val kept = mutableListOf<String>()
        var derived: ((String) -> Boolean)? = null
        var titleDropped = false
        bodyLines(content).forEach { raw ->
            val line = raw.trimEnd('\r')
            val trimmed = line.trim()
            if (isHeadingLine(line)) {
                derived = when {
                    trimmed == TrophySection.HEADING -> TrophySection::isDerivedLine
                    AchievementSection.isHeading(trimmed) -> AchievementSection::isDerivedLine
                    else -> null
                }
                if (derived != null) return@forEach
            }
            val owns = derived
            if (owns != null && (trimmed.isEmpty() || owns(trimmed))) return@forEach
            if (!titleDropped && trimmed.startsWith("# ")) {
                titleDropped = true
                return@forEach
            }
            if (CHECK_ITEM.matches(line)) return@forEach
            kept += line
        }
        val withoutEmptyHeadings = kept.filterIndexed { i, line ->
            val level = headingLevel(line) ?: return@filterIndexed true
            val section = kept.drop(i + 1).takeWhile { next -> headingLevel(next)?.let { it > level } ?: true }
            section.any { it.isNotBlank() && headingLevel(it) == null }
        }
        return withoutEmptyHeadings.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private val CHECK_ITEM = Regex("^\\s*[-*+]\\s+\\[[ xX]\\]\\s+.*$")

    private fun headingLevel(line: String): Int? {
        val trimmed = line.trimStart()
        val hashes = trimmed.takeWhile { it == '#' }.length
        return hashes.takeIf { it in 1..6 && trimmed.length > hashes && trimmed[hashes] == ' ' }
    }

    private fun bodyLines(content: String): List<String> {
        val lines = content.split("\n")
        if (lines.firstOrNull()?.trimEnd('\r') != "---") return lines
        val close = (1 until lines.size).firstOrNull { lines[it].trimEnd('\r') == "---" } ?: return lines
        return lines.drop(close + 1)
    }

    /** What "Ask Claude" types in the hand-off composer (D6): a question about the game, the owner finishes it. */
    fun askText(page: GamePage): String = DeskHandoffFormat.typed(QUESTION, "${page.title} —") + " "

    /** The typed hand-off kind a question carries (French, like the vault: [DeskHandoffFormat.KINDS]). */
    private const val QUESTION = "question"

    /** The library in the tab's groups: paused games first in Backlog, then by title. */
    fun grouped(pages: List<GamePage>): Map<GameGroup, List<GamePage>> =
        GameGroup.entries.associateWith { group ->
            pages.filter { it.state.group == group }
                .sortedWith(compareBy<GamePage>({ it.state != GameState.PAUSED }, { it.title.lowercase() }))
        }

    /** The frontmatter title, else the first `# ` heading, else the file name with spaces. */
    private fun titleOf(path: String, content: String): String {
        FrontmatterLines.get(content, "title")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        content.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        return path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')
    }

    private fun date(raw: String?): LocalDate? = raw?.trim()?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}
