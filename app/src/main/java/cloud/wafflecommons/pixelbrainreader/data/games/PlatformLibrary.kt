package cloud.wafflecommons.pixelbrainreader.data.games

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a platform has in the library (15.1, PL), for its settings page and its dialog. [leaving]: the pages
 * only it has, which go with it; [staying]: those another platform has too, which lose it alone; [ownWork]:
 * the names of the leaving pages that hold something the owner added ([OwnWork]), A to Z; [listed]: the titles
 * its last sync listed, a page or not (the Games tab folds those without one). [left]: it has left already,
 * nothing of it shows. [unreadable]: links.json can't be read, so nothing is counted, nor removed.
 */
data class PlatformGames(
    val leaving: Int = 0,
    val staying: Int = 0,
    val ownWork: List<String> = emptyList(),
    val listed: Int = 0,
    val left: Boolean = false,
    val unreadable: Boolean = false
) {
    /** Something of it still shows: there is something to remove. */
    val inLibrary: Boolean get() = !left && leaving + staying + listed > 0
}

/** What a platform's leaving did (15.1, PL): [PlatformLibrary.leave]. Anything but [Done] removed nothing. */
sealed interface LeaveResult {
    /** [removed] pages gone, [stayed] kept by another platform, [failed] that couldn't be written: asked again, they follow. */
    data class Done(val removed: Int, val stayed: Int, val failed: Int = 0) : LeaveResult

    /** A read-only or a second device: the library is the phone's. */
    data object ReadOnly : LeaveResult

    data object LinksUnreadable : LeaveResult

    /** A session of [title], one of the leaving games, is running. */
    data class Playing(val title: String) : LeaveResult

    /** GitHub has a newer version of one of its pages, of a picture that goes, or of links.json: a sync brings it first. */
    data object Behind : LeaveResult

    /** GitHub couldn't be asked whether it has one. */
    data object Unreachable : LeaveResult

    /** What the pages hold couldn't be kept, or git couldn't say what GitHub has. */
    data object Failed : LeaveResult
}

/** What a platform's coming back did (15.1, PL): [PlatformLibrary.comeBack]. */
sealed interface ComeBack {
    /** The platform is in the library: [pages] were written back. */
    data class Done(val pages: Int) : ComeBack

    /** A page or links.json couldn't be written: what is back stays, asked again the rest follows. */
    data object Failed : ComeBack
}

/**
 * A platform leaves the library with its games, and comes back with them (15.1, PL, the owner's answers of
 * 2026-12-29). A game several platforms have loses only this one: its section, its hours, its picture. A game
 * it alone has loses its page, whatever it holds. The hours already played go on counting
 * ([GamesRepository.past]), the notes beside a page stay, and only a tap asks for any of it: a sign-in that
 * expires, a sync that fails or a log-out never does.
 *
 * A page that goes waits in the vault ([LeftPlatform.pages]): its text and its picture in files of their own,
 * written before anything is taken out, so neither a commit, a pull nor a fresh copy of the vault can lose
 * them. It comes back with its platform, or with another one that has its game.
 */
@Singleton
class PlatformLibrary @Inject constructor(
    private val games: GamesRepository,
    private val git: JGitProvider,
    private val gitSyncCoordinator: GitSyncCoordinator,
    private val sessions: GameSessionController
) {
    /** A page there, with its text as read. */
    private class Page(val page: GamePage, val content: String) {
        /** Its own picture, which goes with it; null when it has none, or one the owner named by hand. */
        val ownPicture: String? get() = page.cover?.takeIf { GameCovers.namesOwnFile(page, it) }?.let { GameCovers.ownPath(page) }
    }

    /** What [console] has in the library now; the pages are read from the disk. */
    suspend fun gamesOf(console: GameConsole): PlatformGames = withContext(Dispatchers.IO) {
        val read = games.linksRead()
        if (!read.readable) return@withContext PlatformGames(unreadable = true)
        if (hasLeft(read.links, console)) return@withContext PlatformGames(left = true)
        val (leaving, staying) = pagesOf(console, read.links)
        val template = if (leaving.isEmpty()) null else games.otherTemplate()
        PlatformGames(
            leaving = leaving.size,
            staying = staying.size,
            ownWork = leaving.filter { OwnWork.isOn(it.page, it.content, template) }.map { it.page.title }.sortedBy { it.lowercase() },
            listed = when (console) {
                GameConsole.PSN -> games.snapshot()?.titles?.count { it.playSeconds > 0 }
                GameConsole.XBOX -> games.xboxSnapshot()?.titles?.size
                GameConsole.STEAM -> games.steamSnapshot()?.titles?.size
            } ?: 0
        )
    }

    /**
     * Takes [console]'s games out. Under the git lock, to its end whatever cancels the caller: what the pages
     * that go hold is kept first, then links.json says what leaves, then the pages go. Stopped half-way by the
     * app's end, it is finished by asking again: links.json tells the pages it was taking out from the ones the
     * owner deleted. The caller has ended the platform's sync before.
     */
    suspend fun leave(console: GameConsole): LeaveResult {
        if (VaultWriteGate.refuses()) return LeaveResult.ReadOnly
        return withContext(NonCancellable + Dispatchers.IO) {
            try {
                gitSyncCoordinator.mutex.withLock { takeOut(console) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "${console.label} couldn't leave the library: ${e.javaClass.simpleName}")
                LeaveResult.Failed
            }
        }
    }

    private suspend fun takeOut(console: GameConsole): LeaveResult {
        val read = games.linksRead()
        if (!read.readable) return LeaveResult.LinksUnreadable
        if (hasLeft(read.links, console)) return LeaveResult.Done(removed = 0, stayed = 0)
        val (leaving, staying) = pagesOf(console, read.links)
        sessions.current()?.let { running ->
            leaving.firstOrNull { it.page.path == running.page }?.let { return LeaveResult.Playing(it.page.title) }
        }
        val there = (leaving + staying).mapTo(HashSet()) { it.page.path }
        if (there.isNotEmpty()) {
            if (git.fetchOnly().isFailure) return LeaveResult.Unreachable
            if (newerOnGitHub(there + leaving.mapNotNull { it.ownPicture } + GameFiles.LINKS)) return LeaveResult.Behind
        }
        if (!games.setAside(console, there, leaving.map { it.page to it.content })) return LeaveResult.Failed
        val stayed = staying.count { shared -> games.editPage(shared.page.path) { console.without(it) } }
        // One written in since it was kept stays: asked again, it goes with its new text.
        val stuck = games.removePages(leaving.map { it.page }, asRead = leaving.associate { it.page.path to it.content })
        // Asked again half-way: what the first time left of the pages it had taken out.
        if (read.links.leftOf(console) != null) games.clearBehind(console)
        val removed = leaving.size - stuck.size
        val failed = leaving.size + staying.size - removed - stayed
        games.updateLinks { it.gone(console, stayed = stuck, whole = failed == 0) }
        Log.i(TAG, "${console.label} left the library: $removed pages out, $stayed kept, $failed not written")
        return LeaveResult.Done(removed, stayed, failed)
    }

    /**
     * True when GitHub, just asked, has a newer version of one of [paths] than this phone: taken out over it, the
     * sync would stop on a file deleted here and changed there. Two histories that share nothing count as newer.
     * Throws when git can't say.
     */
    private suspend fun newerOnGitHub(paths: Set<String>): Boolean {
        val here = git.headId() ?: return false
        val there = git.trackedHead() ?: return false
        if (here == there) return false
        val shared = git.mergeBase(here, there) ?: return true
        return shared != there && git.changesBetween(shared, there, strict = true).any { it.path in paths || it.oldPath in paths }
    }

    /**
     * The pages that wait for [console], connected and about to sync: those of its own titles if it had left,
     * back where they were (or beside their notes, moved since) with their links; and one another platform took
     * along when [console] has its game too, linked with it: [played] gives its played titles without a page. A
     * page the owner deleted meanwhile stays deleted.
     */
    suspend fun comeBack(console: GameConsole, played: (GameLinks) -> List<PageCandidate>): ComeBack {
        if (VaultWriteGate.readOnly || !waitsFor(console, games.links())) return ComeBack.Done(0)
        return withContext(Dispatchers.IO) {
            gitSyncCoordinator.mutex.withLock {
                val links = games.linksRead().takeIf { it.readable }?.links
                if (links == null || !waitsFor(console, links)) return@withLock ComeBack.Done(0)
                val titles = played(links.back(console))
                val others = games.waitingFor(titles.map { it.name }, links, games.pages())
                // To the end from here, whatever cancels the sync: a page back without its link would lose its platform.
                withContext(NonCancellable) { bringBack(console, links.leftOf(console), titles.mapNotNull { title -> others[title.name]?.let { title.titleId to it } }) }
            }
        }
    }

    /** [left]'s pages and those [others] (title id → the path it waits for) name, back with their links. */
    private suspend fun bringBack(console: GameConsole, left: LeftPlatform?, others: List<Pair<String, String>>): ComeBack {
        if (left == null && others.isEmpty()) return ComeBack.Done(0)
        val own = left?.links?.values.orEmpty() + left?.pages?.keys.orEmpty()
        val back = games.bringBack(console, (own + others.map { it.second }).toSet())
        if (!back.whole) return ComeBack.Failed
        games.updateLinks { links ->
            others.fold(links.back(console)) { acc, (title, path) ->
                val place = back.places[path]
                if (place == null || acc.consolePage(console, title) != null || acc.isHidden(console, title)) acc else acc.linkConsole(console, title, place)
            }
        } ?: return ComeBack.Failed
        Log.i(TAG, "${console.label} is in the library: ${back.written} pages brought back")
        return ComeBack.Done(back.written)
    }

    /** Something may be [console]'s to bring back: it had left, or a page waits that its games may name. */
    private fun waitsFor(console: GameConsole, links: GameLinks): Boolean = links.leftOf(console) != null || links.waiting.isNotEmpty()

    /** True once [console]'s pages are out; one whose pages are still on their way, out or back, isn't. */
    private fun hasLeft(links: GameLinks, console: GameConsole): Boolean = links.leftOf(console)?.unfinished == false

    /**
     * The pages of [console] that are there: those it alone has, then those another platform has too. What stands
     * where a page of its own that is out was isn't its.
     */
    private suspend fun pagesOf(console: GameConsole, links: GameLinks): Pair<List<Page>, List<Page>> {
        val left = links.leftOf(console)
        val out = left?.pages.orEmpty().filterValues { !it.moving }.keys
        val paths = links.linksOf(console).values + (left?.links?.values.orEmpty() - out)
        val elsewhere = GameConsole.entries.filter { it != console }.flatMapTo(HashSet()) { links.linksOf(it).values }
        return paths.distinct()
            .mapNotNull { path -> games.pageContent(path)?.let { content -> GamePages.parse(path, content)?.let { Page(it, content) } } }
            .partition { it.page.path !in elsewhere }
    }

    companion object {
        private const val TAG = "PlatformLibrary"

        /** The status line of a sync whose pages couldn't all be written back. */
        const val NOT_BACK_MESSAGE = "some of its pages couldn't be written back. The next sync tries again."
    }
}

/** A game page's text without this platform's own section (15.1, PL); the lines the owner wrote in it stay. */
internal fun GameConsole.without(content: String): String = when (this) {
    GameConsole.PSN -> TrophySection.apply(content, emptyList())
    GameConsole.XBOX -> AchievementSection.apply(content, emptyList())
    GameConsole.STEAM -> SteamSection.apply(content, emptyList())
}

/**
 * Whether a game page holds something the owner added (15.1, PL, pure): the dialog names those pages before
 * they go. What a sync or the vault's template writes isn't theirs: the headings, the template's own lines,
 * the trophies and the achievements.
 */
internal object OwnWork {

    fun isOn(page: GamePage, content: String, template: String?): Boolean {
        val untouched = GameState.fromKey(template?.let { FrontmatterLines.get(it, GamePages.STATE_KEY) })
        if (page.state != untouched || page.favorite || page.cover != null || page.build != null) return true
        if (page.maps.isNotEmpty() || page.playedBefore != null || page.finished != null) return true
        val fromTemplate = template?.let(::body).orEmpty().toSet()
        return body(content).any { it !in fromTemplate && !isPlatformLine(it) }
    }

    /** The text's lines under its frontmatter, trimmed, without the blank ones and the headings. */
    private fun body(content: String): List<String> =
        content.split("\n").drop(FrontmatterLines.bodyStart(content)).filterNot { isHeadingLine(it) }.map { it.trim() }.filter { it.isNotEmpty() }
}
