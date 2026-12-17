package cloud.wafflecommons.pixelbrainreader.data.workers

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderPrompts
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderScheduler
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchCopies
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.ZoneId

/**
 * Reminds the user to write in the private vault at the user-chosen time (scheduled
 * daily by [ReminderScheduler]). The reminder is ALWAYS posted when enabled and the current mode
 * shows it (13.6, WM3: "Shows in", every mode by default) — it is never suppressed because the user
 * already wrote today (explicit product decision).
 * Non-fatal: any failure just skips this occurrence (it fires again tomorrow).
 */
@HiltWorker
class VaultReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val userPrefs: UserPreferencesRepository,
    private val reminderScheduler: ReminderScheduler,
    private val modesRepository: ModesRepository,
    private val watchCopies: WatchCopies
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (VaultWriteGate.readOnly) return Result.success() // a read-only device runs no writer
        try {
            // Notifications per mode (13.6, WM3): the mode read from disk at post time.
            if (userPrefs.vaultReminderEnabled.first() &&
                userPrefs.notificationShows(NotificationModes.VAULT_REMINDER, modesRepository.modeAtPostTime())
            ) {
                // 14.1 (WO7): the watch posts its own; the phone's then stays off the wrist (Q58).
                val copy = watchCopies.offer(ReminderPrompts.vault(System.currentTimeMillis(), ZoneId.systemDefault()))
                NotificationHelper.postVaultReminder(applicationContext, copy)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("VaultReminderWorker", "Vault reminder failed (non-fatal)", e)
        }
        try {
            // Keep tomorrow's run on the chosen time instead of 24 h after this run finished.
            reminderScheduler.repinVaultReminder()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("VaultReminderWorker", "Could not re-pin the next vault reminder", e)
        }
        return Result.success()
    }
}
