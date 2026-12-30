package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the platforms' syncs do alike, in one place since 15.1 (PlayStation's of 12.17, Xbox's, Steam's): which
 * played titles get a page (13.3, XB4), then every write, in one block under the git lock. The caller reads its
 * network first, and says what only it knows: how its titles find their pages, its files, its sections.
 */
internal class LibraryWriter(
    private val console: GameConsole,
    private val games: GamesRepository,
    private val git: GitSyncCoordinator,
    private val dashboard: DailyDashboardRepository
) {
    /**
     * What a sync will do to the pages. [links]: the ones there, the new ones, and those of the pages to make
     * ([pages]), so that their awards come with this sync. [readable] false: links.json couldn't be read, and is
     * never acted on (13.4): no link, no page, no section; the play is kept all the same.
     */
    class Plan(
        val readable: Boolean,
        val links: GameLinks,
        val pages: List<PagePlan>,
        internal val layout: GamePageLayout?,
        internal val autoLinked: (GameLinks, List<GamePage>) -> GameLinks
    )

    /** What [write] did; [linksUnreadable]: links.json couldn't be read, before the writes or during them. */
    class Written(val created: Int, val touched: Int, val linksUnreadable: Boolean)

    /** [autoLinked] adds the links of titles no page claims yet; [candidates] are the played ones still without a page then. */
    suspend fun plan(
        autoLinked: (GameLinks, List<GamePage>) -> GameLinks,
        candidates: (GameLinks) -> List<PageCandidate>
    ): Plan {
        val there = games.pages()
        val read = games.linksRead()
        // Where the owner's game pages already are.
        val layout = GamePageCreation.layout(there)
        if (!read.readable) return Plan(false, read.links, emptyList(), layout, autoLinked)
        val claimed = autoLinked(read.links, there)
        val pages = GamePageCreation.plan(
            candidates = candidates(claimed),
            pages = there,
            takenPaths = layout?.let { games.notePathsUnder(it.root) }.orEmpty(),
            console = console
        )
        val links = pages.fold(claimed) { acc, plan -> plan.titleIds.fold(acc) { a, id -> a.linkConsole(console, id, plan.path) } }
        return Plan(true, links, pages, layout, autoLinked)
    }

    /** The text of [plan]'s pages, [today] the sync's start day and [startedOf] each one's `started`. */
    suspend fun render(plan: Plan, today: LocalDate, startedOf: suspend (PagePlan) -> LocalDate?): List<NewGamePage> {
        val template = if (plan.pages.isEmpty()) null else games.otherTemplate()
        return plan.pages.map { GamePageCreation.render(it, template, startedOf(it), today) }
    }

    /**
     * The writes, in the vault, under the git lock: [newPages] and the links, the platform's files ([saveFiles]),
     * its [sections] in the linked pages (it says how many changed), the [sessions] with their Timeline lines,
     * and last its snapshot. Null when the sessions couldn't be saved: the snapshot isn't either then, so the next
     * run replays from the same baseline (the sessions are keyed on it), and no play is lost or counted twice.
     */
    suspend fun write(
        plan: Plan,
        newPages: List<NewGamePage>,
        sessions: List<GameSessionRecord>,
        zone: ZoneId,
        writeClock: () -> Long,
        saveFiles: suspend () -> Unit,
        sections: suspend (List<GamePage>, GameLinks) -> Int,
        saveSnapshot: suspend () -> Unit
    ): Written? = git.mutex.withLock {
        games.moveOldAchievements()
        // The day the writes happen on: a sync that waited past the 23:50 burn, or past midnight.
        val writeDay = Instant.ofEpochMilli(writeClock()).atZone(zone).toLocalDate()
        var touched = 0
        var created = emptyList<GamePage>()
        var linksUnreadable = !plan.readable
        var pagesNow: List<GamePage>? = null
        val linksNow = games.linksRead()
        if (linksNow.readable) {
            // The plans checked again against what is there now: a title linked or hidden during the sync, a
            // page made meanwhile, a path taken with another case.
            val before = games.pages()
            val taken = plan.layout?.let { games.notePathsUnder(it.root) }.orEmpty()
            val toCreate = GamePageCreation.recheck(newPages, linksNow.links, console, before, taken)
            created = games.createPages(toCreate)
            // Read again: the pages just created, and any made meanwhile.
            val fresh = games.pages()
            pagesNow = fresh
            val createdPaths = created.mapTo(HashSet()) { it.path }
            // Linked again from the file on disk: a link the owner made during the sync is kept, and a created
            // page takes its titles unless one was linked or hidden meanwhile.
            games.updateLinks { onDisk ->
                toCreate.filter { it.plan.path in createdPaths }.fold(plan.autoLinked(onDisk, fresh)) { acc, page ->
                    page.plan.titleIds.fold(acc) { a, id ->
                        if (a.consolePage(console, id) == null && !a.isHidden(console, id)) a.linkConsole(console, id, page.plan.path) else a
                    }
                }
            }
        } else {
            linksUnreadable = true
        }
        saveFiles()
        // Every run: a page linked by hand since gets its section without waiting for a new award.
        val linksAfter = games.linksRead()
        if (linksAfter.readable) touched = sections(pagesNow ?: games.pages(), linksAfter.links) else linksUnreadable = true
        val days = games.addSessions(sessions) ?: return@withLock null
        days.filter { it.isBefore(writeDay) }.forEach { games.applyPastDay(it, writeDay) }
        // Today's line goes in at once (13.4): this sync may run after the 23:50 burn.
        if (writeDay in days) {
            dashboard.ensureDay(writeDay)
            dashboard.burnToDisk(writeDay)
        }
        saveSnapshot()
        Written(created.size, touched, linksUnreadable)
    }

    companion object {
        /** Why [write] gave null, for the status line. */
        const val UNSAVED_MESSAGE = "The sessions couldn't be saved; the next sync tries again."
    }
}
