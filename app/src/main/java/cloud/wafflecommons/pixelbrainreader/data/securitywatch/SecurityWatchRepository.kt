package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.NoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.review.ReviewWeek
import cloud.wafflecommons.pixelbrainreader.data.work.DraftWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** What a run of the security watch did. */
sealed interface SecurityWatchOutcome {
    /** Nothing to do: a read-only device, the week already written or on disk, no watchlist or an empty one. */
    data object NotDue : SecurityWatchOutcome

    /** Not one package could be checked, and another try may help: no note yet. */
    data object Retry : SecurityWatchOutcome

    data class Written(val path: String, val week: ReviewWeek, val packages: Int, val advisories: Int, val unchecked: Int) : SecurityWatchOutcome
}

/**
 * The security watch (13.6, WM1): once a week, one osv.dev query per package of the watchlist
 * ([SecurityWatchlist.PATH]), then the week's French note ([SecurityWatchNote]). No watchlist, or an
 * empty one, means no network call and no note. A week already written (remembered on the phone,
 * like the monthly reports' month, so a deleted note doesn't come back) or a note already on disk is
 * kept. Nothing on a read-only device.
 */
@Singleton
class SecurityWatchRepository @Inject constructor(
    private val noteRepository: NoteRepository,
    private val fileRepository: FileRepository,
    private val draftWriter: DraftWriter,
    private val userPrefs: UserPreferencesRepository,
    private val modesRepository: ModesRepository,
    private val client: OsvClient
) {

    suspend fun writeDue(today: LocalDate): SecurityWatchOutcome = withContext(Dispatchers.IO) {
        if (VaultWriteGate.readOnly) return@withContext SecurityWatchOutcome.NotDue
        val week = ReviewWeek.of(today)
        if (userPrefs.securityWatchWritten.first() == week.key) return@withContext SecurityWatchOutcome.NotDue
        // A worker can start the process: the work folders come from disk.
        val path = SecurityWatchNote.path(week, modesRepository.currentConfig().workFolders)
        if (keptOnDisk(path, week)) return@withContext SecurityWatchOutcome.NotDue
        val text = noteRepository.getNoteContent(SecurityWatchlist.PATH) ?: return@withContext SecurityWatchOutcome.NotDue
        val watchlist = SecurityWatchlist.parse(text)
        if (watchlist.packages.isEmpty()) return@withContext SecurityWatchOutcome.NotDue

        // A run ends before the system's 10-minute limit: what answered is kept, the packages not
        // asked are failures worth another try (the note lists them under "Non vérifiés").
        val budget = newBudget()
        val results = watchlist.packages.map { pkg ->
            if (budget.exhausted()) PackageResult.Failed(pkg, transient = true) else client.query(pkg, budget)
        }
        val run = SecurityWatchRun(watchlist, results)
        if (run.worthRetrying) {
            Log.i(TAG, "Security watch for ${week.key}: no answer from osv.dev, tried again later")
            return@withContext SecurityWatchOutcome.Retry
        }
        // The note may have come in while osv.dev answered (a sync, the desktop): it is kept.
        if (keptOnDisk(path, week)) return@withContext SecurityWatchOutcome.NotDue
        val written = draftWriter.write(path, SecurityWatchNote.render(week, run, today, path))
        userPrefs.setSecurityWatchWritten(week.key)
        Log.i(TAG, "Security watch written for ${week.key}: ${run.results.size} packages, ${run.advisories} advisories, ${run.unchecked} unchecked")
        SecurityWatchOutcome.Written(written, week, run.results.size, run.advisories, run.unchecked)
    }

    private suspend fun keptOnDisk(path: String, week: ReviewWeek): Boolean {
        if (!fileRepository.fileExists(path)) return false
        userPrefs.setSecurityWatchWritten(week.key)
        return true
    }

    /** A run's time, checked before each package and page; a test's clock replaces it. */
    internal var newBudget: () -> RunBudget = { RunBudget(RUN_BUDGET_MS) }

    companion object {
        private const val TAG = "SecurityWatch"

        /** A run's time: under the system's 10-minute limit with one slow call (60 s at most) still going. */
        const val RUN_BUDGET_MS = 7 * 60_000L
    }
}
