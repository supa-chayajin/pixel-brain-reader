package cloud.wafflecommons.pixelbrainreader.wear.mood

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import kotlinx.coroutines.launch

/**
 * The Mood screen opened by a face on the Mood tile (v14, WO3; the owner's Q33): the face is logged
 * at once, then the screen asks the rest. The Mood complication opens it on its face page (14.1, WO5). Not exported: only this app's PendingIntent opens it, so no
 * other app can log a check-in through it. It reads the face only on a fresh launch, never after a
 * recreation, so a face is logged once; leaving it (it keeps no history) sends what was picked.
 */
class MoodActivity : ComponentActivity() {

    private val model: MoodViewModel by viewModels { MoodViewModel.factory((application as WearApp).graph) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !fromHistory) {
            intent.getIntExtra(EXTRA_SCORE, 0).takeIf { it in 1..5 }?.let(model::pickFace)
        }
        setContent { MoodApp(model, onDone = ::finish) }
    }

    override fun onStart() {
        super.onStart()
        model.onScreenStart()
        val graph = (application as WearApp).graph
        graph.scope.launch { graph.link.onAppStart() }
    }

    override fun onStop() {
        super.onStop()
        model.leave()
    }

    companion object {
        private const val EXTRA_SCORE = "cloud.wafflecommons.pixelbrainreader.wear.extra.SCORE"

        /**
         * The tile's tap on the face [score]: an immutable PendingIntent to this screen, one per face.
         * A screen still open from an earlier tap is replaced, so the new face is never lost.
         */
        fun faceIntent(context: Context, score: Int): PendingIntent {
            val intent = Intent(context, MoodActivity::class.java)
                .putExtra(EXTRA_SCORE, score)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(context, score, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /**
         * The Mood complication's tap (14.1, WO5; 14.0's went to the app, which was this screen): this
         * screen on its face page, request code 0 (the faces take 1 to 5). A screen still open is
         * replaced (its picks are sent as it closes), so the tap always starts a check-in.
         */
        fun facesIntent(context: Context): PendingIntent {
            val intent = Intent(context, MoodActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
