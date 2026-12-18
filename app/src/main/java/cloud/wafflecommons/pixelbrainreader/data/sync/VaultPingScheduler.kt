package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.workers.VaultPingWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the vault pings' 15-minute look (15.0's VP) in step with Settings › Reminders' switch: at
 * every start, on every device, and when the switch moves. Off: the job and the notice go, and what
 * it announced is forgotten.
 */
@Singleton
class VaultPingScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val check: dagger.Lazy<VaultPingCheck>
) {
    suspend fun update() {
        val workManager = WorkManager.getInstance(context)
        if (preferences.vaultPings.first()) {
            val request = PeriodicWorkRequestBuilder<VaultPingWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            workManager.enqueueUniquePeriodicWork(VaultPingWorker.UNIQUE_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            workManager.cancelUniqueWork(VaultPingWorker.UNIQUE_WORK_NAME)
            check.get().switchedOff()
        }
    }

    /** From the app's start, for its life: the notice follows the mode and screen-share safe. */
    suspend fun followVisibility() = check.get().followVisibility()

    private companion object {
        /** WorkManager's shortest period. */
        const val PERIOD_MINUTES = 15L
    }
}
