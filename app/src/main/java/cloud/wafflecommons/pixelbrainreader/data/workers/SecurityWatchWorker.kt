package cloud.wafflecommons.pixelbrainreader.data.workers

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import cloud.wafflecommons.pixelbrainreader.data.securitywatch.SecurityWatchOutcome
import cloud.wafflecommons.pixelbrainreader.data.securitywatch.SecurityWatchRepository
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * The security watch (13.6, WM1): its own job, pinned each day at [RUN_TIME] (the work day under
 * way, so Monday's notification finds Work mode) and run only with a network. A week's queries go
 * out once: the first run of an ISO week writes its note, the other days find it written and ask
 * nothing. Not one package answered (no network, osv.dev busy): tried again with WorkManager's
 * backoff up to [MAX_RETRIES] times, then the next day. The notification posts in Work mode only,
 * like the meeting prep's, and only when the note has something to read. Nothing on a read-only
 * device, where the job isn't scheduled.
 */
@HiltWorker
class SecurityWatchWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SecurityWatchRepository,
    private val modesRepository: ModesRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (VaultWriteGate.readOnly) return Result.success()
        val outcome = try {
            repository.writeDue(LocalDate.now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Security watch failed: " + AppScopeErrors.describe(e))
            SecurityWatchOutcome.Retry
        }
        // No re-pin before a retry: a schedule override outranks the backoff and would skip it.
        if (outcome == SecurityWatchOutcome.Retry && runAttemptCount < MAX_RETRIES) return Result.retry()
        if (outcome is SecurityWatchOutcome.Written) announce(outcome)
        repinNextRun()
        return Result.success()
    }

    private suspend fun announce(written: SecurityWatchOutcome.Written) {
        if (written.advisories == 0 && written.unchecked == 0) return
        try {
            if (modesRepository.currentVisibility().muteWorkNotifications) return
            NotificationHelper.postSecurityWatch(applicationContext, written.week.week, written.advisories, written.packages, written.unchecked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Security watch notification not posted: ${e.javaClass.simpleName}")
        }
    }

    private fun repinNextRun() {
        try {
            DailyWorkScheduler.repin(WorkManager.getInstance(applicationContext), UNIQUE_WORK_NAME) { buildRequest() }
        } catch (e: Exception) {
            Log.w(TAG, "Could not re-pin the security watch", e)
        }
    }

    companion object {
        private const val TAG = "SecurityWatchWorker"
        const val UNIQUE_WORK_NAME = "SecurityWatchWorker"
        private const val MAX_RETRIES = 3

        /** 10:00, an hour into the default work day. */
        val RUN_TIME: LocalTime = LocalTime.of(10, 0)

        fun buildRequest(): PeriodicWorkRequest =
            PeriodicWorkRequestBuilder<SecurityWatchWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setNextScheduleTimeOverride(DailySchedule.nextOccurrenceMillis(RUN_TIME))
                .build()

        /** KEEP-based (never replaces a run that may be due now). */
        suspend fun ensureScheduled(workManager: WorkManager) {
            DailyWorkScheduler.ensureScheduled(workManager, UNIQUE_WORK_NAME, RUN_TIME) { buildRequest() }
        }
    }
}
