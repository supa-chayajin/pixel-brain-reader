package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.vault.MovedPaths
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.time.Instant

/**
 * The files Games keeps in the vault (RFC-009 §6), all under [GameFiles.FOLDER] and written by the
 * app only. Each change starts from the file on disk (settled decision 8).
 */
object GameFiles {
    const val FOLDER = "10_Journal/data/games"
    const val SNAPSHOT = "$FOLDER/psn.json"

    /** The last Xbox sync (13.3), written whole by each one. */
    const val XBOX_SNAPSHOT = "$FOLDER/xbox.json"

    /** The last Steam sync (15.1), written whole by each one. */
    const val STEAM_SNAPSHOT = "$FOLDER/steam.json"
    const val LINKS = "$FOLDER/links.json"
    const val CONFIG = "$FOLDER/config.json"

    fun sessions(month: String): String = "$FOLDER/sessions/$month.json"

    /** One PlayStation trophy list; unearned names stay there. */
    fun trophies(set: String): String = achievements(GameConsole.PSN, set)

    /** The folder of what was earned on [console], under the platform's own name (15.1, the owner's call). */
    fun achievementsFolder(console: GameConsole): String = when (console) {
        GameConsole.PSN -> "playstation"
        GameConsole.XBOX -> "xbox"
        GameConsole.STEAM -> "steam"
    }

    /** The folder 12.17 to 15.0 kept it in: read until a sync has moved it (`GamesRepository.moveOldAchievements`). */
    fun oldAchievementsFolder(console: GameConsole): String? = when (console) {
        GameConsole.PSN -> "trophies"
        GameConsole.XBOX -> "achievements"
        GameConsole.STEAM -> null
    }

    /** One title's achievements (or trophy list), in its platform's folder; unearned names stay there. */
    fun achievements(console: GameConsole, titleId: String): String = achievementsIn(achievementsFolder(console), titleId)

    /** Where 15.0 kept that file; null for a platform it didn't have. */
    fun oldAchievements(console: GameConsole, titleId: String): String? = oldAchievementsFolder(console)?.let { achievementsIn(it, titleId) }

    private fun achievementsIn(folder: String, id: String): String =
        "$FOLDER/$folder/${id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }}.json"

    /**
     * What the pages that left with a console hold until they come back (15.1, PL): each one's text, as a text
     * file (no note: no search, no library) that the confidentiality guard reads as it is, and its own picture.
     */
    const val WAITING = "$FOLDER/waiting"

    /** Where [content] of the page at [path] waits: a name of its own by path and content, so nothing that waits is written over. */
    fun waiting(path: String, content: ByteArray, extension: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply { update("$path\n".toByteArray()) }.digest(content)
        val name = path.substringAfterLast('/').removeSuffix(".md").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(MAX_NAME)
        return "$WAITING/$name-" + digest.take(8).joinToString("") { "%02x".format(it) } + ".$extension"
    }

    private const val MAX_NAME = 60
}

/** The platforms a sync reads (13.3; Steam since 15.1). [source] is the sessions' persisted `source` value. */
enum class GameConsole(val source: String, val label: String) {
    PSN(GameSessionRecord.SOURCE_PSN, "PlayStation"),
    XBOX(GameSessionRecord.SOURCE_XBOX, "Xbox"),
    STEAM(GameSessionRecord.SOURCE_STEAM, "Steam");

    companion object {
        /** The platform that measured a session of this [source]; null for a typed one. */
        fun of(source: String): GameConsole? = entries.firstOrNull { it.source == source }
    }
}

/** One console's links (13.3, Xbox; 15.1, Steam): title id → page path, the titles the owner hid from the fold, and those that left with it. */
@Serializable
data class ConsoleLinks(
    val links: Map<String, String> = emptyMap(),
    val hidden: List<String> = emptyList(),
    val left: LeftPlatform? = null
)

/**
 * A console whose games left the library (15.1, PL): there from the moment they leave until it is
 * connected again, even with no game in it. [links]: its titles then, and their pages; [pages]: those that
 * went with it, by the path they had. [unfinished]: not all of it is out yet, or back; stopped half-way (the
 * app killed, a page that couldn't be written) it is finished by Remove its games, or by the next sync once it
 * is connected. Persisted: never rename a field.
 */
@Serializable
data class LeftPlatform(
    val links: Map<String, String> = emptyMap(),
    val pages: Map<String, WaitingPage> = emptyMap(),
    val unfinished: Boolean = false
)

/**
 * A page that left with its console (15.1, PL), until a console brings its game back. [title]: its name, which
 * its past play keeps; [text] and [picture]: the files that hold all of its text and its own picture, when it
 * had one ([GameFiles.waiting]). [moving]: it is on its way, out or back, so a page standing at its path is
 * itself; once out, what stands there is another one. Persisted: never rename a field.
 */
@Serializable
data class WaitingPage(val title: String, val text: String, val picture: String? = null, val moving: Boolean = false)

/** One page that waits (15.1, PL): the console it left with, the path it had, and what is kept of it. */
data class Waiting(val console: GameConsole, val path: String, val page: WaitingPage)

/** The last PSN sync: one entry per played title. */
@Serializable
data class PsnSnapshot(
    val syncedAt: String = "",
    val titles: List<PsnTitleState> = emptyList()
)

@Serializable
data class PsnTitleState(
    val titleId: String,
    val name: String,
    val category: String = "",
    val playSeconds: Long = 0,
    val playCount: Int = 0,
    val firstPlayed: String? = null,
    val lastPlayed: String? = null,
    val imageUrl: String? = null,
    /** Every title id of the same game (its PS4 and PS5 versions), from PSN's concept. */
    val conceptTitleIds: List<String> = emptyList(),
    val trophySet: String? = null,
    val trophyService: String? = null,
    val trophySetVersion: String? = null,
    val trophiesUpdated: String? = null,
    val progress: Int? = null,
    val earned: Int? = null,
    val defined: Int? = null,
    /** Its trophy set was asked for: a title without trophies isn't asked again at every sync. */
    val trophyLookedUp: Boolean = false,
    /**
     * Every trophy list of the title (13.4: a collection's one title id can carry several), PSN's
     * order, the first one [trophySet] too (what an older app reads). Empty for a title kept before
     * 13.4: [allTrophySets] then falls back to [trophySet].
     */
    val trophySets: List<String> = emptyList()
) {
    /** The title's trophy lists: [trophySets], else its one [trophySet], else none. */
    val allTrophySets: List<String> get() = trophySets.ifEmpty { listOfNotNull(trophySet) }
}

/**
 * PSN title → page path. [hidden] titles stay out of the "not in your library" fold; hiding a title
 * keeps its link (13.4), so a hide made while the notes' mirror was empty can't delete a real one,
 * and Unhide gives it back as it was. The Xbox titles (13.3) sit apart in [xbox] and Steam's (15.1) in
 * [steam], so PSN's keys read and write exactly as 12.17 wrote them; the file leaves each out while it is
 * empty. A console that
 * left the library (15.1, PL) has its titles in its `left` instead of its links, so nothing that reads
 * the links shows it any more; the pages it took along wait there too ([waiting]).
 */
@Serializable
data class GameLinks(
    val links: Map<String, String> = emptyMap(),
    val hidden: List<String> = emptyList(),
    /** 13.3: the Xbox titles, apart from PSN's keys. */
    val xbox: ConsoleLinks = ConsoleLinks(),
    /** 15.1: what left with PlayStation; the others' is in their own. */
    val left: LeftPlatform? = null,
    /** 15.1: the Steam titles, kept as Xbox's. */
    val steam: ConsoleLinks = ConsoleLinks()
) {
    /** What the file says of [console]: a new platform is one line here, and one in [withConsoleLinks]. */
    private fun consoleLinks(console: GameConsole): ConsoleLinks = when (console) {
        GameConsole.PSN -> ConsoleLinks(links, hidden, left)
        GameConsole.XBOX -> xbox
        GameConsole.STEAM -> steam
    }

    private fun withConsoleLinks(console: GameConsole, its: ConsoleLinks): GameLinks = when (console) {
        GameConsole.PSN -> copy(links = its.links, hidden = its.hidden, left = its.left)
        GameConsole.XBOX -> copy(xbox = its)
        GameConsole.STEAM -> copy(steam = its)
    }

    fun pageOf(titleId: String): String? = links[titleId]
    fun titlesOf(page: String): List<String> = links.filterValues { it == page }.keys.sorted()
    fun link(titleId: String, page: String): GameLinks = copy(links = links + (titleId to page), hidden = hidden - titleId)
    fun unlink(titleId: String): GameLinks = copy(links = links - titleId)
    /** [titleId] hidden from the fold; its link, if any, is kept (13.4). */
    fun hide(titleId: String): GameLinks = copy(hidden = (hidden + titleId).distinct())

    /** [titleId] back in the fold (13.4); its link, if any, untouched. */
    fun unhide(titleId: String): GameLinks = copy(hidden = hidden.filterNot { it == titleId })

    /** The page [console]'s title [titleId] is linked to; [GameConsole.PSN] is [pageOf]. */
    fun consolePage(console: GameConsole, titleId: String): String? = consoleLinks(console).links[titleId]

    /** [console]'s titles linked to [page], sorted. */
    fun consoleTitles(console: GameConsole, page: String): List<String> = consoleLinks(console).links.filterValues { it == page }.keys.sorted()

    fun isHidden(console: GameConsole, titleId: String): Boolean = titleId in consoleLinks(console).hidden

    /** [titleId] of [console] linked to [page]; a hidden title comes back to the library. */
    fun linkConsole(console: GameConsole, titleId: String, page: String): GameLinks =
        consoleLinks(console).let { withConsoleLinks(console, it.copy(links = it.links + (titleId to page), hidden = it.hidden - titleId)) }

    /** [titleId] of [console] linked to nothing. */
    fun unlinkConsole(console: GameConsole, titleId: String): GameLinks = withLink(console, titleId, null)

    /** [titleId] of [console] linked to [page] (null: to nothing), hidden or not as it was. */
    fun withLink(console: GameConsole, titleId: String, page: String?): GameLinks = consoleLinks(console).let {
        withConsoleLinks(console, it.copy(links = if (page == null) it.links - titleId else it.links + (titleId to page)))
    }

    /** [titleId] of [console] hidden from the fold; its link, if any, is kept (13.4). */
    fun hideConsole(console: GameConsole, titleId: String): GameLinks =
        consoleLinks(console).let { withConsoleLinks(console, it.copy(hidden = (it.hidden + titleId).distinct())) }

    /** [titleId] of [console] back in the fold (13.4); its link, if any, untouched. */
    fun unhideConsole(console: GameConsole, titleId: String): GameLinks =
        consoleLinks(console).let { withConsoleLinks(console, it.copy(hidden = it.hidden.filterNot { id -> id == titleId })) }

    /** A session's page: its own (manual), else its console title's link (by its `source`). */
    fun pageFor(record: GameSessionRecord): String? =
        record.page ?: record.titleId?.let { id -> consolePage(GameConsole.of(record.source) ?: GameConsole.PSN, id) }

    // --- A console that left with its games (15.1, PL) ------------------------------------------

    /** [console]'s titles and their pages. */
    fun linksOf(console: GameConsole): Map<String, String> = consoleLinks(console).links

    /** What left with [console]; null while it is in the library. */
    fun leftOf(console: GameConsole): LeftPlatform? = consoleLinks(console).left

    /** The pages that wait for their game, by the path they had, whichever console they left with. */
    val waiting: Map<String, WaitingPage>
        get() = GameConsole.entries.fold(emptyMap()) { all, console -> leftOf(console)?.pages.orEmpty() + all }

    /** The page that waits for [path]: the one [console] took along when two do. */
    fun waitingAt(path: String, console: GameConsole? = null): Waiting? = (listOfNotNull(console) + GameConsole.entries)
        .firstNotNullOfOrNull { each -> leftOf(each)?.pages?.get(path)?.let { Waiting(each, path, it) } }

    /** Every file a page that waits is kept in. */
    val kept: Set<String>
        get() = GameConsole.entries.flatMap { leftOf(it)?.pages?.values.orEmpty() }.flatMapTo(HashSet()) { listOfNotNull(it.text, it.picture) }

    /**
     * [console] leaving with the titles of the pages in [there], its pages still on their way out ([gone] ends
     * it). [taken]: those that go with it, which wait from here on. A title linked to a page that isn't there
     * keeps its link: the owner deleted that page, and a link to a deleted page is what stops a sync from
     * making it again. Asked again half-way, what is there now counts, not what was kept of it then; one that
     * isn't there any more is out.
     */
    fun leaving(console: GameConsole, there: Set<String>, taken: Map<String, WaitingPage>): GameLinks {
        val moved = linksOf(console).filterValues { it in there }
        val left = leftOf(console) ?: LeftPlatform()
        val pages = (left.pages - there).mapValues { it.value.copy(moving = false) } + taken.mapValues { it.value.copy(moving = true) }
        return withConsole(console, linksOf(console) - moved.keys, LeftPlatform(left.links + moved, pages, unfinished = true))
    }

    /** [console]'s pages are out, but those of [stayed]; [whole]: nothing of it is left to take out. */
    fun gone(console: GameConsole, stayed: Set<String> = emptySet(), whole: Boolean = stayed.isEmpty()): GameLinks {
        val left = leftOf(console) ?: return this
        return withConsole(console, linksOf(console), left.copy(pages = left.pages.mapValues { (path, page) -> page.copy(moving = path in stayed) }, unfinished = !whole))
    }

    /**
     * The pages of [places] on their way back, each to its place there, and the titles that left with them:
     * said before any is written, so that one stopped half-way is found where it went. [console]'s own can still
     * be taken out by Remove its games.
     */
    fun returning(console: GameConsole?, places: Map<Waiting, String>): GameLinks = GameConsole.entries.fold(this) { acc, each ->
        val left = leftOf(each) ?: return@fold acc
        acc.withConsole(
            each,
            linksOf(each),
            LeftPlatform(
                links = left.links.mapValues { (_, path) -> waitingAt(path, each)?.let(places::get) ?: path },
                pages = left.pages.entries.associate { (path, page) ->
                    places[Waiting(each, path, page)]?.let { it to page.copy(moving = true) } ?: (path to page)
                },
                unfinished = left.unfinished || each == console
            )
        )
    }

    /** [pages] are in the library again: they wait no more. Those of [out] couldn't be written: they are out as before. */
    fun brought(pages: Collection<Waiting>, out: Collection<Waiting> = emptyList()): GameLinks = GameConsole.entries.fold(this) { acc, console ->
        val left = leftOf(console) ?: return@fold acc
        val waiting = left.pages.filterNot { (path, page) -> Waiting(console, path, page) in pages }
            .mapValues { (path, page) -> if (Waiting(console, path, page) in out) page.copy(moving = false) else page }
        acc.withConsole(console, linksOf(console), left.copy(pages = waiting))
    }

    /**
     * [console] in the library again, its pages written back ([brought]). Its titles are linked again, to a page
     * the owner deleted meanwhile too: it stays deleted. What the owner hid stays hidden, and a link made
     * meanwhile stays.
     */
    fun back(console: GameConsole): GameLinks = withConsole(console, leftOf(console)?.links.orEmpty() + linksOf(console), left = null)

    /** The page [record]'s title had when it left with its console; null for any other session. */
    fun leftPageFor(record: GameSessionRecord): String? = record.titleId?.let { id ->
        leftOf(GameConsole.of(record.source) ?: GameConsole.PSN)?.links?.get(id)
    }

    /**
     * [path] isn't a game's (14.1's Q90): every title of it hidden from the fold, whichever console lists it or
     * left with it (15.1), and no page comes back there. When [another] page waits for that place, that one and
     * its titles go on waiting.
     */
    fun notAGame(path: String, another: Boolean = false): GameLinks = GameConsole.entries.fold(this) { acc, console ->
        val left = leftOf(console)?.takeUnless { another }
        val titles = consoleTitles(console, path) + left?.links.orEmpty().filterValues { it == path }.keys
        val hidden = titles.fold(acc) { next, id -> next.hideConsole(console, id) }
        if (left == null) hidden else hidden.withConsole(console, linksOf(console), left.copy(pages = left.pages - path))
    }

    /**
     * Every link, every title that left and every page that waits, once a note or folder moved [from] … [to]
     * (15.0's MV), a page that waits by [waitingAfter]'s rule.
     */
    fun followed(from: String, to: String): GameLinks = GameConsole.entries.fold(this) { acc, console ->
        fun left(path: String): String = waitingAfter(path, from, to, console) ?: MovedPaths.follow(path, from, to)
        val gone = leftOf(console)
        acc.withConsole(
            console,
            linksOf(console).mapValues { MovedPaths.follow(it.value, from, to) },
            gone?.copy(links = gone.links.mapValues { left(it.value) }, pages = gone.pages.mapKeys { left(it.key) })
        )
    }

    /**
     * Where the page that waits for [path] waits once a note or folder moved [from] … [to]; null when none waits
     * there. It isn't there: a note moved from its place is another one, so only its folder takes it along (one on
     * its way may be there still), and never onto a path another one waits for.
     */
    fun waitingAfter(path: String, from: String, to: String, console: GameConsole? = null): String? {
        val waits = waitingAt(path, console) ?: return null
        val there = MovedPaths.follow(path, from, to)
        return if (there in waiting || (path == from && !waits.page.moving)) path else there
    }

    private fun withConsole(console: GameConsole, links: Map<String, String>, left: LeftPlatform?): GameLinks =
        withConsoleLinks(console, consoleLinks(console).copy(links = links, left = left))
}

/** One month of sessions. */
@Serializable
data class GameSessionsMonth(val sessions: List<GameSessionRecord> = emptyList())

/**
 * A session: [SOURCE_PSN] from the play time PSN measured between two syncs, [SOURCE_XBOX] (13.3) and
 * [SOURCE_STEAM] (15.1) from the minutes Xbox and Steam did (each carries the console's title, and the page
 * is found through that console's links when shown), or [SOURCE_MANUAL] from a start and a stop on the
 * phone (it carries the page). The `source` values are persisted: never rename one. [since] (13.4,
 * G1; persisted, never rename it): the earlier sync's instant (ISO) when the two syncs were more than
 * [SessionDiff.UNDATED_GAP_SECONDS] apart, so no console said which day the play was. Such a record
 * has no [start], its [date] is the title's last played day, it counts in the game's hours and
 * writes no Timeline line.
 */
@Serializable
data class GameSessionRecord(
    val id: String,
    /** The day it started, `yyyy-MM-dd` (D11). */
    val date: String,
    /** `HH:mm`, local time. */
    val start: String? = null,
    val minutes: Int,
    val source: String,
    val titleId: String? = null,
    val page: String? = null,
    val since: String? = null
) {
    /** Measured by a console (XB5), not typed. */
    val measured: Boolean get() = GameConsole.of(source) != null

    companion object {
        const val SOURCE_PSN = "psn"
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_XBOX = "xbox"
        const val SOURCE_STEAM = "steam"
    }
}

/** A trophy set, as PSN lists it, with the owner's earned dates. Unearned names stay in this file. */
@Serializable
data class TrophySetFile(
    val set: String,
    val service: String,
    val version: String? = null,
    val title: String = "",
    val trophies: List<TrophyRecord> = emptyList()
) {
    val earnedCount: Int get() = trophies.count { it.earnedAt != null }
}

@Serializable
data class TrophyRecord(
    val id: Int,
    val name: String = "",
    val detail: String = "",
    /** `bronze`, `silver`, `gold` or `platinum`. */
    val grade: String = "",
    val hidden: Boolean = false,
    val group: String = "default",
    /** ISO instant, or null while not earned. */
    val earnedAt: String? = null
)

/**
 * The last Xbox sync (13.3): one entry per title of the title history, written whole by each sync.
 * [complete] is false when the history came back full (older titles may be missing). Never the
 * account's ids or tokens.
 */
@Serializable
data class XboxSnapshot(
    val syncedAt: String = "",
    val complete: Boolean = true,
    val titles: List<XboxTitleState> = emptyList()
)

/**
 * One Xbox title as the last sync saw it. [minutesPlayed]: the cumulative `MinutesPlayed` stat,
 * null when unknown (never 0 for unknown). [lastPlayed] is an `Instant` string. [achievementSource]:
 * 2 for Xbox One and Series, 1 for Xbox 360, 0 without achievements. [visible] is false when the
 * owner hid the game on their Xbox profile. [newcomerSince] (13.4; persisted, never rename it): a
 * title first seen without its minutes while the previous list was complete keeps the previous
 * sync's `syncedAt` here, read once at the next sync, so its first play still counts.
 */
@Serializable
data class XboxTitleState(
    val titleId: String,
    val name: String,
    val mediaItemType: String = "",
    val achievementSource: Int = 0,
    val modernTitleId: String? = null,
    val minutesPlayed: Long? = null,
    val lastPlayed: String? = null,
    val imageUrl: String? = null,
    val currentAchievements: Int? = null,
    val currentGamerscore: Int? = null,
    val totalAchievements: Int? = null,
    val totalGamerscore: Int? = null,
    val progress: Int? = null,
    val visible: Boolean = true,
    val newcomerSince: String? = null
)

/**
 * The last Steam sync (15.1): one entry per game the owner has there, played or not, written whole by each
 * sync. Never the key nor the profile's number.
 */
@Serializable
data class SteamSnapshot(val syncedAt: String = "", val titles: List<SteamTitleState> = emptyList())

/**
 * One Steam game as the last sync saw it. [minutesPlayed]: its whole play time, 0 for one never opened.
 * [lastPlayed]: when its last session ended, an `Instant` string. [hasAchievements]: Steam keeps some for it.
 * [achievementsAt]: the [lastPlayed] its achievements were read at (one played since is read again), and
 * [earned] of [total] what was read then.
 */
@Serializable
data class SteamTitleState(
    val titleId: String,
    val name: String,
    val minutesPlayed: Long = 0,
    val lastPlayed: String? = null,
    val imageUrl: String? = null,
    val hasAchievements: Boolean = false,
    val achievementsAt: String? = null,
    val earned: Int? = null,
    val total: Int? = null
) {
    val lastPlayedAt: Instant? get() = lastPlayed?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

/** One title's achievements, Xbox's (13.3) or Steam's (15.1, without gamerscore), with the owner's earned dates. Unearned names stay in this file. */
@Serializable
data class AchievementSetFile(
    val titleId: String,
    val title: String = "",
    /** Xbox's contract: 2 for the One and the Series, 1 for the 360. */
    val sourceVersion: Int = CURRENT_SOURCE,
    val achievements: List<AchievementRecord> = emptyList()
) {
    val earnedCount: Int get() = achievements.count { it.earnedAt != null }
    val totalGamerscore: Int get() = achievements.sumOf { it.gamerscore }
    val earnedGamerscore: Int get() = achievements.filter { it.earnedAt != null }.sumOf { it.gamerscore }

    companion object {
        const val CURRENT_SOURCE = 2
    }
}

@Serializable
data class AchievementRecord(
    /** Microsoft's id, or Steam's name for it, as a string. */
    val id: String,
    val name: String = "",
    val description: String = "",
    val gamerscore: Int = 0,
    val secret: Boolean = false,
    /** ISO instant, or null while not earned. */
    val earnedAt: String? = null
)

/** The owner's Games settings, seeded in the vault by the home session; the app only reads them. */
@Serializable
data class GamesConfig(
    /** The project whose `Handoff.md` "Ask Claude" writes to (RFC-009 §4.4). */
    @SerialName("ask_project") val askProject: String? = null
)
