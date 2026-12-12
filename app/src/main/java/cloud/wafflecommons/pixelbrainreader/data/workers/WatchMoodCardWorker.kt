package cloud.wafflecommons.pixelbrainreader.data.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCardController
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderScheduler
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * The watch mood card's times (13.7, WC): the morning post and the evening removal, each pinned to
 * its wall-clock time and pinned again after it ran, and the timeout that logs a face left waiting.
 */
@HiltWorker
class WatchMoodCardWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val controller: WatchMoodCardController,
    private val reminderScheduler: ReminderScheduler,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (VaultWriteGate.readOnly) return Result.success()
        when (inputData.getString(KEY_PHASE)) {
            PHASE_MORNING -> try {
                controller.onMorning()
            } finally {
                reminderScheduler.repinWatchMoodCard(morning = true)
            }
            PHASE_EVENING -> try {
                controller.onEvening()
            } finally {
                reminderScheduler.repinWatchMoodCard(morning = false)
            }
            PHASE_TIMEOUT -> controller.onTimeout()
        }
        return Result.success()
    }

    companion object {
        const val KEY_PHASE = "phase"
        const val PHASE_MORNING = "morning"
        const val PHASE_EVENING = "evening"
        const val PHASE_TIMEOUT = "timeout"
    }
}
