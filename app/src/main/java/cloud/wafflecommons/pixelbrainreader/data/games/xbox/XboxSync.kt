package cloud.wafflecommons.pixelbrainreader.data.games.xbox

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementFiles
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementPages
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSection
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.ComeBack
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.LibraryWriter
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.PlayedTitle
import cloud.wafflecommons.pixelbrainreader.data.games.XboxSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.XboxTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.oneLine
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What one Xbox sync did, for the settings page's line. [pagesCreated]: pages made for played games (XB4);
 * [pagesBack]: pages read back from the vault's history, for a platform connected again (15.1, PL).
 */
data class XboxSyncSummary(
    val titles: Int,
    val sessions: Int,
    val achievementSets: Int,
    val pages: Int,
    val pagesCreated: Int,
    val pagesBack: Int = 0
)

/**
 * One Xbox sync (13.3, XB-D), PsnSync's frame: read the title history, the minutes played and the
 * achievements that moved, then write what changed to the vault. Every network call comes first;
 * the writes run in one block under the git lock, like the other background writers, so none lands
 * in the middle of a pull. A failure writes nothing but the status line ("Xbox paused: …"), and
 * never touches the vault sync. A played title no page claims gets a page (XB4), linked and given
 * its achievements in the same sync. Nothing runs on a read-only device. Since 13.4 an unreadable
 * links.json links, hides and creates nothing (the play is still kept), the day is the one the writes
 * happen on, and a created page's `started` waits for its achievements. Connected again after its games
 * left (15.1, PL), their pages come back before anything else is written, or nothing is.
 */
@Singleton
class XboxSync @Inject constructor(
    private val account: XboxAccount,
    private val client: XboxClient,
    private val games: GamesRepository,
    gitSyncCoordinator: GitSyncCoordinator,
    dashboardRepository: DailyDashboardRepository,
    private val library: PlatformLibrary
) {
    private val writer = LibraryWriter(GameConsole.XBOX, games, gitSyncCoordinator, dashboardRepository)
    private val achievements = AchievementPages(GameConsole.XBOX, AchievementSection, games)

    private val running = Mutex()

    private val _syncing = MutableStateFlow(false)

    /** True while a sync runs (13.4): the Games tab and the settings page say "Syncing…" meanwhile. */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /**
     * [baseline]: the first sync of a new sign-in (Connect with no sign-in kept: the first one, or one
     * after Disconnect) reads and saves everything as usual but writes no session, and keeps no minutes
     * from before it, so play counts from now on. The sign-in also marks it ([XboxAccount.baselinePending])
     * until a sync saves its snapshot: a first sync that fails or is cancelled hands it to the next run,
     * the nightly ones included. Signing in again after the sign-in expired (its tokens still kept)
     * starts none: the play since the last snapshot is kept. [writeClock] gives the time the writes
     * happen (13.4: a sync started before midnight may write after it); tests pass a fixed one.
     */
    suspend fun sync(
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        baseline: Boolean = false,
        writeClock: () -> Long = System::currentTimeMillis
    ): Result<XboxSyncSummary> {
        if (VaultWriteGate.readOnly) {
            return Result.failure(XboxException(XboxException.Kind.NOT_CONFIGURED, VaultWriteGate.onYourPhone("Xbox syncs on your phone.")))
        }
        if (!account.configured || !account.isConnected()) return Result.failure(notConnected())
        return running.withLock {
            // Disconnected while this run waited for the one before (15.1, PL): its games may be gone already.
            if (!account.isConnected()) return@withLock Result.failure(notConnected())
            _syncing.value = true
            try {
                val summary = run(now, zone, baseline || account.baselinePending(), writeClock)
                tell(XboxStatus(true, now))
                Result.success(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: XboxException) {
                Log.w(TAG, "Xbox sync stopped: ${e.kind}")
                tell(XboxStatus(false, now, e.kind, e.message.orEmpty()))
                Result.failure(e)
            } catch (e: Exception) {
                // The type and stack only: a message could hold an address with the account's id in it.
                Log.e(TAG, "Xbox sync failed: " + AppScopeErrors.describe(e))
                val failure = XboxException(XboxException.Kind.API, "The Xbox sync failed: ${e.javaClass.simpleName}.")
                tell(XboxStatus(false, now, failure.kind, failure.message.orEmpty()))
                Result.failure(failure)
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Returns once no sync runs (15.1, PL): a disconnect takes the games out after the one under way, never under it. */
    suspend fun idle() = running.withLock { }

    /** The status line, unless Xbox was disconnected during the run: the line went with the sign-in. */
    private suspend fun tell(status: XboxStatus) {
        if (account.isConnected()) account.setStatus(status)
    }

    private fun notConnected() = XboxException(XboxException.Kind.NOT_CONFIGURED, "Xbox isn't connected.")

    private suspend fun run(now: Long, zone: ZoneId, baseline: Boolean, writeClock: () -> Long): XboxSyncSummary {
        // The new pages' own dates are the sync's start day; the writes below use the day they happen on.
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        // --- 1. Read (network; nothing written) ---------------------------------------------
        val list = withSession(now) { client.titleHistory(it) }
        val previous = games.xboxSnapshot()
        val before = previous?.titles?.associateBy { it.titleId }.orEmpty()
        val minutes = withSession(now) { client.minutesPlayed(it, list.titles) }
        val listed = list.titles.map { title -> stateOf(title, before[title.titleId], minutes[title.titleId], baseline, previous) }
        val listedIds = listed.mapTo(HashSet()) { it.titleId }
        val seen = XboxSnapshot(
            syncedAt = Instant.ofEpochMilli(now).toString(),
            complete = !list.full,
            // A title pushed off the history (past 1,000) is kept as it was: a sync never removes one.
            titles = listed + previous?.titles.orEmpty().filter { it.titleId !in listedIds }
        )
        // A new sign-in's baseline writes no session: the snapshot saved below is where the count starts.
        val sessions = if (baseline) emptyList() else XboxSessionDiff.sessions(previous, seen, zone, LAST_PLAYED_IS_START)

        // 15.1, PL: first the pages that wait for Xbox, connected again, or for a game it has too.
        val pagesBack = when (val back = library.comeBack(GameConsole.XBOX) { links -> XboxLinking.candidates(links, seen) }) {
            is ComeBack.Done -> back.pages
            ComeBack.Failed -> throw XboxException(XboxException.Kind.API, PlatformLibrary.NOT_BACK_MESSAGE)
        }

        val plan = writer.plan({ links, pages -> XboxLinking.autoLinked(links, seen, pages) }, { links -> XboxLinking.candidates(links, seen) })

        // Achievements of the linked titles that moved since the last sync (or were never saved): the
        // titles about to get a page first (13.4: their `started` comes from them), then the games
        // played last, a few a sync: a large library fills in over several nights.
        val planned = plan.pages.flatMapTo(HashSet()) { it.titleIds }
        val files = mutableListOf<AchievementSetFile>()
        val due = seen.titles
            .filter { plan.links.consolePage(GameConsole.XBOX, it.titleId) != null }
            .map { it to games.achievementSet(GameConsole.XBOX, it.titleId) }
            .filter { (title, saved) -> XboxAchievements.moved(title, saved) }
            .sortedWith(
                compareBy<Pair<XboxTitleState, AchievementSetFile?>> { it.first.titleId !in planned }
                    .then(compareBy(nullsLast(reverseOrder<Instant>())) { XboxTimes.instant(it.first.lastPlayed) })
            )
            .take(MAX_ACHIEVEMENT_TITLES)
        for ((title, saved) in due) {
            val fetched = try {
                withSession(now) { client.achievements(it, title.titleId, title.achievementSource) }
            } catch (e: XboxException) {
                when (e.kind) {
                    // The sign-in itself failed: nothing more can be read.
                    XboxException.Kind.SIGN_IN_EXPIRED, XboxException.Kind.CLIENT_REJECTED,
                    XboxException.Kind.ACCOUNT_REFUSED, XboxException.Kind.NOT_CONFIGURED -> throw e
                    // Asked to wait, or no network: what was read is kept, the rest waits for the next sync.
                    XboxException.Kind.RATE_LIMITED, XboxException.Kind.NETWORK -> {
                        Log.i(TAG, "Xbox achievements: ${e.kind}, the rest waits for the next sync")
                        break
                    }
                    else -> {
                        Log.i(TAG, "Xbox achievements skipped for one title: ${e.kind}")
                        continue
                    }
                }
            }
            // An empty answer never replaces a file that holds achievements: the earned dates kept in
            // it (an offline 360 unlock's first-seen date among them) would be lost for good.
            if (fetched.isEmpty() && saved?.achievements?.isNotEmpty() == true) {
                Log.i(TAG, "Xbox achievements: an empty answer, the file kept")
                continue
            }
            files += AchievementFiles.merge(title.titleId, title.name, title.achievementSource, fetched, saved, Instant.ofEpochMilli(now))
        }
        // titlehub's own totals read 0 for Xbox One titles: a title read now takes its file's.
        val read = files.associateBy { it.titleId }
        val current = seen.copy(titles = seen.titles.map { title ->
            val file = read[title.titleId] ?: return@map title
            title.copy(totalAchievements = file.achievements.size, totalGamerscore = file.totalGamerscore)
        })

        val played = current.titles.associateBy({ it.titleId }) { PlayedTitle(XboxTimes.instant(it.lastPlayed), (it.currentAchievements ?: 0) > 0) }
        val newPages = writer.render(plan, today) { achievements.startedOf(it, played, read, zone) }

        // --- 2. Write (the vault, under the git lock) ----------------------------------------
        var saved = emptyList<AchievementSetFile>()
        val written = writer.write(
            plan, newPages, sessions, zone, writeClock,
            saveFiles = { saved = files.filter { games.saveAchievementSet(GameConsole.XBOX, it) } },
            sections = { pages, links ->
                // A page the sync made keeps the start its achievements show (13.4), once.
                achievements.fillStarts(saved, pages, links, played, zone)
                achievements.refresh(pages, links, zone)
            },
            // The baseline ends with its snapshot on disk, not before: the count starts from this one.
            saveSnapshot = { if (games.saveXboxSnapshot(current) && baseline) account.baselineSaved() }
        ) ?: throw XboxException(XboxException.Kind.API, LibraryWriter.UNSAVED_MESSAGE)
        if (written.linksUnreadable) throw XboxException(XboxException.Kind.LINKS_UNREADABLE, GamesRepository.LINKS_UNREADABLE_MESSAGE)
        return XboxSyncSummary(current.titles.size, sessions.size, files.size, written.touched, written.created, pagesBack)
    }

    /**
     * A title as this sync saw it; what the answer leaves out is kept from the last sync, except a
     * baseline's minutes: a title whose minutes weren't read (a 429 on its batch) starts at its next
     * reading instead of from the count before the new sign-in. A newcomer seen without its minutes
     * while [previous]'s list was complete keeps [previous]'s time (13.4), read once at the next sync.
     */
    private fun stateOf(title: XboxTitle, old: XboxTitleState?, minutes: Long?, baseline: Boolean, previous: XboxSnapshot?): XboxTitleState {
        val summary = title.achievement
        val source = summary?.sourceVersion ?: 0
        // A 360 title's totals are right in titlehub; a One title's read 0 there, its file has them.
        val legacyTotals = summary?.takeIf { source == 1 }
        val newcomerSince = if (!baseline && old == null && minutes == null && previous != null && previous.complete && previous.syncedAt.isNotBlank()) {
            previous.syncedAt
        } else {
            null
        }
        return XboxTitleState(
            titleId = title.titleId,
            name = oneLine(title.name).ifBlank { old?.name.orEmpty() },
            mediaItemType = title.mediaItemType,
            achievementSource = source,
            modernTitleId = title.modernTitleId?.takeIf { it.isNotBlank() },
            minutesPlayed = if (baseline) minutes else minutes ?: old?.minutesPlayed,
            lastPlayed = XboxTimes.instant(title.titleHistory?.lastTimePlayed)?.toString() ?: old?.lastPlayed,
            // titlehub's http addresses on Microsoft's two image hosts asked over https (13.4); never http.
            imageUrl = XboxImages.https(title.displayImage) ?: old?.imageUrl,
            currentAchievements = summary?.currentAchievements,
            currentGamerscore = summary?.currentGamerscore,
            totalAchievements = old?.totalAchievements ?: legacyTotals?.totalAchievements?.takeIf { it > 0 },
            totalGamerscore = old?.totalGamerscore ?: legacyTotals?.totalGamerscore?.takeIf { it > 0 },
            progress = summary?.progressPercentage?.toInt(),
            visible = title.titleHistory?.visible ?: true,
            newcomerSince = newcomerSince
        )
    }

    /** [block] with the session; a refused token renews it once (a second refusal: the sign-in has ended). */
    private suspend fun <T> withSession(now: Long, block: suspend (XboxSession) -> T): T {
        val session = account.session(now)
        return try {
            block(session)
        } catch (e: XboxException) {
            if (e.kind != XboxException.Kind.TOKEN_EXPIRED) throw e
            val renewed = account.session(now, force = true)
            try {
                block(renewed)
            } catch (again: XboxException) {
                if (again.kind != XboxException.Kind.TOKEN_EXPIRED) throw again
                throw XboxException(XboxException.Kind.SIGN_IN_EXPIRED, "The Xbox sign-in was refused: Connect again.")
            }
        }
    }

    companion object {
        private const val TAG = "XboxSync"

        /** Which end of a session titlehub's lastTimePlayed marks: its end, until the Fold's live check says otherwise. */
        const val LAST_PLAYED_IS_START = false

        /** Titles whose achievements are read in one sync, the games played last first (a 429 stops sooner). */
        const val MAX_ACHIEVEMENT_TITLES = 25
    }
}
