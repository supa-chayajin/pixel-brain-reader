package cloud.wafflecommons.pixelbrainreader.widget.data

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickEnergy
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.widget.ui.MoodWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * The end of the Mood widget's energy question (v14, MM4): [MoodQuickEnergy.ASK_MINUTES] after the face,
 * the widget shows the faces again and the check-in stays logged without energy. It ends only the
 * question it was set for (a newer face's stays), then redraws the Mood widget, which also checks the
 * time itself when it draws. Writes nothing to the vault.
 */
@HiltWorker
class MoodWidgetEnergyWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val userPreferences: UserPreferencesRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        try {
            inputData.getString(KEY_PENDING)?.let { userPreferences.clearMoodWidgetEnergy(it) }
            MoodWidget().updateAll(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The Mood widget's energy question didn't end: ${e.javaClass.simpleName}")
        }
        return Result.success()
    }

    companion object {
        const val KEY_PENDING = "pending"
        private const val TAG = "MoodWidgetEnergyWorker"
    }
}
