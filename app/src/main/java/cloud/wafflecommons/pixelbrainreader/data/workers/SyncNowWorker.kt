package cloud.wafflecommons.pixelbrainreader.data.workers

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * One full sync, asked by a tap on the Sync tile (15.1's QT): the owner's own gesture, never a schedule
 * (settled decision #6). A job of its own because the app isn't on screen: Android may freeze it as soon as
 * the shade closes, and a sync cut between its commit and its push would wait there. No network constraint:
 * offline, it fails now and says so, rather than syncing later unasked. What Health Connect refuses in the
 * background is left as it was.
 */
@HiltWorker
class SyncNowWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val orchestrator: SyncOrchestrator
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (VaultWriteGate.readOnly) return Result.success()
        // WorkManager runs again what Android stopped, or what died with the process, and may hold a job back:
        // a sync hours after its tap is one nobody asked for (settled decision #6).
        if (runAttemptCount > 0 || late(inputData.getLong(KEY_ASKED_AT, 0L), System.currentTimeMillis())) return Result.success()
        try {
            orchestrator.executeFullSyncCycle(force = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The tile's sync failed: ${e.javaClass.simpleName}")
        }
        // Never retried: the tile says how it ended, and the next tap is the owner's.
        return Result.success()
    }

    companion object {
        private const val TAG = "SyncNowWorker"
        const val UNIQUE_WORK_NAME = "sync_now"
        const val KEY_ASKED_AT = "asked_at"
        private const val LATE_MS = 5 * 60_000L

        /** Whether a job asked for at [askedAt] starts too late at [now]; a clock set back counts as late too. */
        fun late(askedAt: Long, now: Long): Boolean = now - askedAt !in 0..LATE_MS

        /** Whether the tap's sync runs or waits for its turn. */
        fun pending(context: Context): Flow<Boolean> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
                .map { infos -> infos.any { !it.state.isFinished } }
                .distinctUntilChanged()

        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SyncNowWorker>()
                    .setInputData(workDataOf(KEY_ASKED_AT to System.currentTimeMillis()))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            )
        }
    }
}
