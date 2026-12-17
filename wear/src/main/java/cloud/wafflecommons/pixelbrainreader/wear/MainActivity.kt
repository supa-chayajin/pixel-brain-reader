package cloud.wafflecommons.pixelbrainreader.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodApp
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodViewModel
import kotlinx.coroutines.launch

/**
 * The watch app (v14, WO3): it opens on the Mood screen, from its face page (the owner's Q36: 14.0's
 * app is the Mood screen; its other screens come with 14.1). Each time it comes to the screen it says
 * hello to the phone (once a process), sends what the outbox holds, and starts over on the faces when
 * the check-in it holds is too old to finish here. It reads nothing from its intent: a check-in only
 * ever comes from a face tapped here or on the tile. The Mood complication opens it ([checkInIntent]).
 */
class MainActivity : ComponentActivity() {

    private val model: MoodViewModel by viewModels { MoodViewModel.factory((application as WearApp).graph) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        /**
         * The Mood complication's tap (WO4; RFC-010 §3): this screen on its face page. A screen still
         * open is replaced (its picks are sent as it closes), so the tap always starts a check-in.
         */
        fun checkInIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** The session's tap (14.1, WO3c): marks the intent for the app's Session page, which WO5 opens. */
        const val ACTION_SESSION = "cloud.wafflecommons.pixelbrainreader.wear.action.SESSION"

        /**
         * The session's tap (14.1, WO3c): the Session complication, its Start, and the running
         * session's notification. This app, whose Session page (WO5) answers [ACTION_SESSION]; its own
         * request code and action keep it apart from [checkInIntent].
         */
        fun sessionIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).setAction(ACTION_SESSION).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
