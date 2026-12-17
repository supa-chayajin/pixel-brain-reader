package cloud.wafflecommons.pixelbrainreader.data.review

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GamingReport
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStatsRepository
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.DraftWriter
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceReport
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceRepository
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceScope
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ReportPeriod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

/** A monthly report the nightly job wrote: where, and whether it is the work one. */
data class WrittenReport(val path: String, val scope: EvidenceScope)

/**
 * The monthly reports (D7), written once after a month's last nightly burn by `DailyExportWorker`:
 * the Evidence screen's reports without the AI summary (AICore refuses a background caller). A
 * report with nothing measured isn't written. Never on a read-only device (#18).
 */
@Singleton
class MonthlyReportsRepository @Inject constructor(
    private val evidenceRepository: EvidenceRepository,
    private val missionLogRepository: MissionLogRepository,
    private val modesRepository: ModesRepository,
    private val fileRepository: FileRepository,
    private val draftWriter: DraftWriter,
    private val userPrefs: UserPreferencesRepository,
    private val gamingStats: GamingStatsRepository,
    private val fileDao: FileDao
) {

    /** Writes the most recent due month's reports unless they were written before; what was written. */
    suspend fun writeDue(now: LocalDateTime = LocalDateTime.now()): List<WrittenReport> = withContext(Dispatchers.IO) {
        if (VaultWriteGate.readOnly) return@withContext emptyList()
        val month = MonthlyReports.lastDue(now)
        if (userPrefs.monthlyReportsWritten.first() == month.toString()) return@withContext emptyList()
        // A worker can start the process: read the modes and the log's settings from disk first.
        modesRepository.reload()
        val workFolders = modesRepository.config.value.workFolders
        val settings = missionLogRepository.reloadSettings()
        val period = ReportPeriod.Month(month)
        val today = now.toLocalDate()
        val written = mutableListOf<WrittenReport>()
        var failed = false

        // Each report on its own: an encrypted log without its stored password must not cost the
        // personal report. The month is remembered only once both went through.
        try {
            val work = evidenceRepository.figures(period, EvidenceScope.WORK)
            if (EvidenceReport.facts(work).isNotEmpty()) {
                if (settings.encrypted) {
                    val name = MonthlyReports.fileName(month, EvidenceScope.WORK).removeSuffix(".md")
                    missionLogRepository.writeEncryptedReport(name) { at -> EvidenceReport.render(period, work, today, at = at) }
                        ?.let { written += WrittenReport(it, EvidenceScope.WORK) }
                } else {
                    val path = MonthlyReports.workPath(month, workFolders)
                    if (!fileRepository.fileExists(path)) {
                        written += WrittenReport(draftWriter.write(path, EvidenceReport.render(period, work, today, at = path)), EvidenceScope.WORK)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            Log.w(TAG, "Work report for $month not written: ${e.javaClass.simpleName}")
        }
        if (workFolders.isNotEmpty()) {
            try {
                val personal = evidenceRepository.figures(period, EvidenceScope.PERSONAL)
                // 14.1 (Q91): beside the newest earlier personal report, wherever the owner moved it.
                val known = fileDao.getAllPaths()
                val path = MonthlyReports.personalPath(month, known)
                val already = MonthlyReports.personalCandidates(month, known).any { fileRepository.fileExists(it) }
                if (EvidenceReport.facts(personal).isNotEmpty() && !already) {
                    val report = EvidenceReport.render(period, personal, today, at = path)
                    // 13.6 (GV3): the month's play ends the personal report; gaming alone writes none.
                    val gaming = gamingSection(month)
                    written += WrittenReport(draftWriter.write(path, GamingReport.appended(report, gaming)), EvidenceScope.PERSONAL)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                Log.w(TAG, "Personal report for $month not written: ${e.javaClass.simpleName}")
            }
        }
        if (!failed) userPrefs.setMonthlyReportsWritten(month.toString())
        Log.i(TAG, "Monthly reports for $month: ${written.size} written")
        written
    }

    /** The month's 🎮 section, or "" when there is no play or it can't be read (the report goes without it). */
    private suspend fun gamingSection(month: YearMonth): String = try {
        gamingStats.period(month.atDay(1), month.atEndOfMonth(), month.minusMonths(1).atDay(1))
            ?.let(GamingReport::monthSection)
            .orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Gaming for $month not read: ${e.javaClass.simpleName}")
        ""
    }

    private companion object {
        const val TAG = "MonthlyReports"
    }
}
