package cloud.wafflecommons.pixelbrainreader.widget.data

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCardController
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchStatePublisher
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * The widgets' look at the mode (13.6, WM2): at a moment the mode changes on its own (a schedule
 * boundary, a manual choice's end, a leave's midnight), every widget re-renders, so one hidden in
 * the new mode shows its placeholder (or its data again) while the app is closed, the watch
 * mood card follows its Shows in (13.7) and the watch companion's state its mode (v14, WO2). Then
 * the next such moment is pinned. Nothing on a read-only device.
 */
@HiltWorker
class WidgetModeWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val modesRepository: ModesRepository,
    private val widgetUpdateManager: WidgetUpdateManager,
    private val watchMoodCard: WatchMoodCardController,
    private val watchState: WatchStatePublisher
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (VaultWriteGate.readOnly) return Result.success()
        try {
            widgetUpdateManager.renderAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widgets not re-rendered at the mode change: ${e.javaClass.simpleName}")
        }
        try {
            watchMoodCard.onModeChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Watch mood card didn't follow the mode change: ${e.javaClass.simpleName}")
        }
        try {
            watchState.onModeChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The watch's state didn't follow the mode change: ${e.javaClass.simpleName}")
        }
        modesRepository.scheduleWidgetModeRender(ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private companion object {
        const val TAG = "WidgetModeWorker"
    }
}
