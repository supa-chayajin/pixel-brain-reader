package cloud.wafflecommons.pixelbrainreader.data.workers

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPingCheck
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * The vault pings' look every 15 minutes (15.0's VP): on every device, the read-only one too (settled
 * decisions 6 and 18 as amended on 2026-12-18). A look that fails waits for the next period: never a
 * retry, which would only look again sooner.
 */
@HiltWorker
class VaultPingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val check: VaultPingCheck
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        try {
            check.look()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Vault ping look failed: " + AppScopeErrors.describe(e))
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "vault_pings"
        private const val TAG = "VaultPingWorker"
    }
}
