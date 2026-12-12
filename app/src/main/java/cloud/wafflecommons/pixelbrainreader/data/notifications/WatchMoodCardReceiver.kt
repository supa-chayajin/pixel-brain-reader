package cloud.wafflecommons.pixelbrainreader.data.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCardController
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The watch mood card's buttons (13.7, WC), on the phone and the watch alike (a bridged action runs
 * its intent on the phone). Not exported: only the card's own explicit intents reach it.
 */
@AndroidEntryPoint
class WatchMoodCardReceiver : BroadcastReceiver() {

    @Inject lateinit var controller: WatchMoodCardController
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (VaultWriteGate.readOnly) return // a read-only device logs nothing
        val card = intent.getLongExtra(EXTRA_CARD, -1L)
        val pending = goAsync()
        appScope.launch {
            try {
                when (intent.action) {
                    ACTION_FACE -> controller.onFace(card, intent.getIntExtra(EXTRA_SCORE, 0))
                    ACTION_TAG -> controller.onTag(card, intent.getIntExtra(EXTRA_TAG_INDEX, -1), intent.getBooleanExtra(EXTRA_ON, true))
                    ACTION_SAVE -> controller.onSave(card)
                    ACTION_SKIP -> controller.onSkip(card)
                    ACTION_DISMISSED -> controller.onDismissed(card)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Watch mood card action failed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "WatchMoodCard"
        const val ACTION_FACE = "cloud.wafflecommons.pixelbrainreader.watchmood.FACE"
        const val ACTION_TAG = "cloud.wafflecommons.pixelbrainreader.watchmood.TAG"
        const val ACTION_SAVE = "cloud.wafflecommons.pixelbrainreader.watchmood.SAVE"
        const val ACTION_SKIP = "cloud.wafflecommons.pixelbrainreader.watchmood.SKIP"
        const val ACTION_DISMISSED = "cloud.wafflecommons.pixelbrainreader.watchmood.DISMISSED"
        const val EXTRA_CARD = "card"
        const val EXTRA_SCORE = "score"
        const val EXTRA_TAG_INDEX = "tag_index"
        const val EXTRA_ON = "on"
    }
}
