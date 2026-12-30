package cloud.wafflecommons.pixelbrainreader.data.games.steam

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementFiles
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementPages
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.ComeBack
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GameNames
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.LibraryWriter
import cloud.wafflecommons.pixelbrainreader.data.games.MinutesDiff
import cloud.wafflecommons.pixelbrainreader.data.games.PageCandidate
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.PlayCount
import cloud.wafflecommons.pixelbrainreader.data.games.PlayedTitle
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSection
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.oneLine
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxTimes
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** The Steam games' pages (pure, 15.1): by name, as the consoles'. */
object SteamLinking {

    /** New links for the games no page claims yet, never opened ones included: a page there is that game's, on Steam too. */
    fun autoLinked(links: GameLinks, current: SteamSnapshot, pages: List<GamePage>): GameLinks =
        current.titles.fold(links) { acc, title ->
            val page = if (open(acc, title.titleId)) GameNames.pageForTitle(title.name, pages) else null
            if (page == null) acc else acc.linkConsole(GameConsole.STEAM, title.titleId, page.path)
        }

    /** The games that get a page (the owner's answer of 29 December): the played ones; the others wait in the Games tab's list. */
    fun candidates(links: GameLinks, current: SteamSnapshot): List<PageCandidate> =
        current.titles.filter { it.minutesPlayed > 0 && open(links, it.titleId) }
            .map { PageCandidate(it.titleId, it.name, lastPlayed = it.lastPlayedAt) }

    /** No link yet (one to a deleted page counts: the owner deleted it) and not hidden. */
    private fun open(links: GameLinks, titleId: String): Boolean =
        links.consolePage(GameConsole.STEAM, titleId) == null && !links.isHidden(GameConsole.STEAM, titleId)
}

/** What one Steam sync did, for the settings page's line, as the consoles' summaries. */
data class SteamSyncSummary(
    val titles: Int,
    val sessions: Int,
    val achievementSets: Int,
    val pages: Int,
    val pagesCreated: Int,
    val pagesBack: Int = 0
)

/**
 * One Steam sync (15.1, ST), the consoles' frame: read the library, and the achievements of what was played since
 * they were read, then write what changed to the vault ([LibraryWriter]). A failure writes nothing but the status
 * line, and never touches the vault sync. Steam counts whole minutes and says when a game's last session ended,
 * so a sync's sessions follow [MinutesDiff]'s rule, as Xbox's. Nothing runs on a device that doesn't write the vault.
 */
@Singleton
class SteamSync @Inject constructor(
    private val account: SteamAccount,
    private val client: SteamClient,
    private val games: GamesRepository,
    gitSyncCoordinator: GitSyncCoordinator,
    dashboardRepository: DailyDashboardRepository,
    private val library: PlatformLibrary
) {
    private val writer = LibraryWriter(GameConsole.STEAM, games, gitSyncCoordinator, dashboardRepository)
    private val achievements = AchievementPages(GameConsole.STEAM, SteamSection, games)

    private val running = Mutex()

    private val _syncing = MutableStateFlow(false)

    /** True while a sync runs: the Games tab and the settings page say "Syncing…" meanwhile. */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /**
     * The first sync of an account just connected is a baseline ([SteamAccount.baselinePending]): everything is read
     * and saved as usual but no session is written, so play counts from now on. [writeClock] gives the time the
     * writes happen (a sync started before midnight may write after it); tests pass a fixed one.
     */
    suspend fun sync(
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        writeClock: () -> Long = System::currentTimeMillis
    ): Result<SteamSyncSummary> {
        if (VaultWriteGate.readOnly) {
            return Result.failure(SteamException(SteamException.Kind.NOT_CONNECTED, VaultWriteGate.onYourPhone("Steam syncs on your phone.")))
        }
        return running.withLock {
            // Read under the lock: disconnected while this run waited, its games may be gone already.
            val access = account.access()
                ?: return@withLock Result.failure(SteamException(SteamException.Kind.NOT_CONNECTED, "Steam isn't connected."))
            _syncing.value = true
            try {
                val summary = run(access, now, zone, account.baselinePending(), writeClock)
                tell(SteamStatus(true, now))
                Result.success(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SteamException) {
                Log.w(TAG, "Steam sync stopped: ${e.kind}")
                tell(SteamStatus(false, now, e.kind, e.message.orEmpty()))
                Result.failure(e)
            } catch (e: Exception) {
                // The type and stack only: a message could hold an address with the profile's number in it.
                Log.e(TAG, "Steam sync failed: " + AppScopeErrors.describe(e))
                val failure = SteamException(SteamException.Kind.API, "The Steam sync failed: ${e.javaClass.simpleName}.")
                tell(SteamStatus(false, now, failure.kind, failure.message.orEmpty()))
                Result.failure(failure)
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Returns once no sync runs: a disconnect takes the games out after the one under way, never under it. */
    suspend fun idle() = running.withLock { }

    /** The status line, unless Steam was disconnected during the run: the line went with the key. */
    private suspend fun tell(status: SteamStatus) {
        if (account.isConnected()) account.setStatus(status)
    }

    private suspend fun run(access: SteamAccess, now: Long, zone: ZoneId, baseline: Boolean, writeClock: () -> Long): SteamSyncSummary {
        // --- 1. Read (network; nothing written) ---------------------------------------------
        val listed = client.games(access)
        val previous = games.steamSnapshot()
        val before = previous?.titles?.associateBy { it.titleId }.orEmpty()
        // A baseline takes nothing from the snapshot there: its achievements' counts may be another account's too.
        val titles = listed.map { stateOf(it, if (baseline) null else before[it.appid.toString()]) }
        val listedIds = titles.mapTo(HashSet()) { it.titleId }
        val seen = SteamSnapshot(
            syncedAt = Instant.ofEpochMilli(now).toString(),
            // A played game that left the library (a free weekend's, a refunded one) keeps its hours; not over a
            // baseline, whose snapshot may be another account's.
            titles = titles + before.values.filter { !baseline && it.titleId !in listedIds && it.minutesPlayed > 0 }
        )
        val sessions = if (baseline || previous == null) {
            emptyList()
        } else {
            val lastSync = XboxTimes.instant(previous.syncedAt)
            MinutesDiff.sessions(
                GameConsole.STEAM, previous.syncedAt, seen.syncedAt,
                previous.titles.map { countOf(it) }, seen.titles.map { countOf(it, before[it.titleId], lastSync) }, zone
            )
        }

        // First the pages that wait for Steam, connected again, or for a game it has too (PL).
        val pagesBack = when (val back = library.comeBack(GameConsole.STEAM) { links -> SteamLinking.candidates(links, seen) }) {
            is ComeBack.Done -> back.pages
            ComeBack.Failed -> throw SteamException(SteamException.Kind.API, PlatformLibrary.NOT_BACK_MESSAGE)
        }
        val plan = writer.plan({ links, pages -> SteamLinking.autoLinked(links, seen, pages) }, { links -> SteamLinking.candidates(links, seen) })
        val files = achievementsOf(access, seen, plan, Instant.ofEpochMilli(now))
        val current = seen.copy(titles = seen.titles.map { title ->
            val file = files[title.titleId] ?: return@map title
            title.copy(achievementsAt = title.lastPlayed.orEmpty(), earned = file.earnedCount, total = file.achievements.size)
        })
        val played = current.titles.associateBy({ it.titleId }) { PlayedTitle(it.lastPlayedAt, it.hasAchievements && it.achievementsAt == null) }
        val newPages = writer.render(plan, Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) { achievements.startedOf(it, played, files, zone) }

        // --- 2. Write (the vault, under the git lock) ----------------------------------------
        val kept = files.values.filter { it.achievements.isNotEmpty() }
        var saved = emptyList<AchievementSetFile>()
        val written = writer.write(
            plan, newPages, sessions, zone, writeClock,
            saveFiles = { saved = kept.filter { games.saveAchievementSet(GameConsole.STEAM, it) } },
            sections = { pages, links ->
                // A list read empty is no longer waited for: its page starts on the last day it was played.
                achievements.fillStarts(saved + files.values.filter { it.achievements.isEmpty() }, pages, links, played, zone)
                achievements.refresh(pages, links, zone)
            },
            // The baseline ends with its snapshot on disk, not before: the count starts from this one. Nor on a library
            // never played: Steam may say that while the play time is hidden, and totals shown later are no new play.
            saveSnapshot = {
                val counts = current.titles.any { it.minutesPlayed > 0 }
                if (games.saveSteamSnapshot(current) && baseline && counts) account.baselineSaved()
            }
        ) ?: throw SteamException(SteamException.Kind.API, LibraryWriter.UNSAVED_MESSAGE)
        if (written.linksUnreadable) throw SteamException(SteamException.Kind.LINKS_UNREADABLE, GamesRepository.LINKS_UNREADABLE_MESSAGE)
        return SteamSyncSummary(current.titles.size, sessions.size, kept.size, written.touched, written.created, pagesBack)
    }

    /**
     * The achievements of the played games that have a page, by game: those never read, played since, or whose file
     * isn't what was read (gone, or not saved then). The ones about to get a page come first (their `started` comes
     * from them), then the last played, [MAX_ACHIEVEMENT_TITLES] a sync. Steam asking to wait, or no network, leaves
     * the rest to the next sync.
     */
    private suspend fun achievementsOf(access: SteamAccess, seen: SteamSnapshot, plan: LibraryWriter.Plan, now: Instant): Map<String, AchievementSetFile> {
        val planned = plan.pages.flatMapTo(HashSet()) { it.titleIds }
        val due = seen.titles
            .filter { it.hasAchievements && it.minutesPlayed > 0 && plan.links.consolePage(GameConsole.STEAM, it.titleId) != null }
            .map { it to games.achievementSet(GameConsole.STEAM, it.titleId) }
            .filter { (title, file) ->
                title.achievementsAt != title.lastPlayed.orEmpty() ||
                    if (file == null) (title.total ?: 0) > 0 else file.earnedCount != title.earned
            }
            .sortedWith(
                compareBy<Pair<SteamTitleState, AchievementSetFile?>> { it.first.titleId !in planned }
                    .thenBy(nullsLast(reverseOrder<Instant>())) { it.first.lastPlayedAt }
            )
            .take(MAX_ACHIEVEMENT_TITLES)
        val read = LinkedHashMap<String, AchievementSetFile>()
        for ((title, file) in due) {
            val fetched = try {
                client.achievements(access, title.titleId)
            } catch (e: SteamException) {
                when (e.kind) {
                    SteamException.Kind.KEY_REFUSED -> throw e
                    SteamException.Kind.RATE_LIMITED, SteamException.Kind.NETWORK -> {
                        Log.i(TAG, "Steam achievements: ${e.kind}, the rest waits for the next sync")
                        break
                    }
                    else -> {
                        Log.i(TAG, "Steam achievements skipped for one game: ${e.kind}")
                        continue
                    }
                }
            }
            // An empty answer never replaces a file that holds achievements (13.3's rule).
            read[title.titleId] = if (fetched.isEmpty() && file != null) {
                file
            } else {
                AchievementFiles.merge(title.titleId, title.name, fetched = fetched, previous = file, now = now)
            }
        }
        return read
    }

    /** A game as this sync saw it; what its achievements were read at is kept from the last one. */
    private fun stateOf(game: SteamGame, old: SteamTitleState?): SteamTitleState {
        val id = game.appid.toString()
        return SteamTitleState(
            titleId = id,
            name = oneLine(game.name).ifBlank { old?.name.orEmpty() },
            // A total never goes back to nothing: an answer without it keeps the last one, or its return would count whole.
            minutesPlayed = game.minutes.takeIf { it > 0 } ?: old?.minutesPlayed ?: 0L,
            lastPlayed = SteamTimes.instant(game.lastPlayed)?.toString() ?: old?.lastPlayed,
            imageUrl = SteamImages.cover(id, game.cover),
            hasAchievements = game.hasAchievements,
            achievementsAt = old?.achievementsAt,
            earned = old?.earned,
            total = old?.total
        )
    }

    /**
     * A game's count, for the sessions. When its minutes went up since [old], the [lastSync]'s, but not its last played
     * time, the game still runs, or Steam is late to say: that time is the session before's, so it's left out and the
     * play ends at this sync. A time from the hour before [lastSync] is kept: there the minutes came late, not the time.
     */
    private fun countOf(title: SteamTitleState, old: SteamTitleState? = null, lastSync: Instant? = null): PlayCount {
        val ended = title.lastPlayedAt
        val behind = old != null && lastSync != null && ended != null && title.minutesPlayed > old.minutesPlayed &&
            title.lastPlayed == old.lastPlayed && ended < lastSync.minus(LATE_MINUTES)
        return PlayCount(title.titleId, title.minutesPlayed, title.lastPlayed.takeUnless { behind })
    }

    companion object {
        private const val TAG = "SteamSync"

        /** How long after a session its minutes may still come in. */
        private val LATE_MINUTES: Duration = Duration.ofHours(1)

        /** Games whose achievements are read in one sync: about 0.3 s each on 30 December 2026. */
        const val MAX_ACHIEVEMENT_TITLES = 50
    }
}
