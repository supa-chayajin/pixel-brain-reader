package cloud.wafflecommons.pixelbrainreader.wear

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import cloud.wafflecommons.pixelbrainreader.wear.home.HomeViewModel
import cloud.wafflecommons.pixelbrainreader.wear.home.WatchApp
import cloud.wafflecommons.pixelbrainreader.wear.home.WatchPage
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The watch app (14.1, WO5; the owner's Q52): Today · Mood · Session, opening on Today, or on the page
 * its intent's action names ([WatchPage.of]) on a fresh launch. Each time it comes to the screen it
 * says hello to the phone (once a process), sends what the outbox holds, and starts over on the faces
 * when the check-in it holds is too old to finish here. It reads nothing else from its intent: a
 * check-in only ever comes from a face tapped here or on the tile. The first time 14.1's app opens it
 * asks to post notifications (Q24: the running session's, and the watch's own with WO7).
 */
class MainActivity : ComponentActivity() {

    private val graph: WearGraph get() = (application as WearApp).graph
    private val model: MoodViewModel by viewModels { MoodViewModel.factory(graph) }
    private val home: HomeViewModel by viewModels { HomeViewModel.factory(graph) }

    /** The notification ask is on screen (its answer comes back as the app resumes). */
    private var notificationsAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fresh = savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
        // A recreation keeps the page shown (the pager's own saved state); the intent names it once.
        val startPage = if (fresh) WatchPage.of(intent.action) else WatchPage.TODAY
        setContent { WatchApp(home, model, startPage) }
        if (fresh) askNotificationsOnce()
    }

    override fun onStart() {
        super.onStart()
        model.onScreenStart()
        graph.scope.launch { graph.link.onAppStart() }
    }

    override fun onResume() {
        super.onResume()
        // Allowed just now: a session already running gets its notification at once, the phone's prompts
        // theirs, and the phone hears it (14.1, WO7: it then keeps its copies off the wrist).
        if (notificationsAsked && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            notificationsAsked = false
            graph.scope.launch { graph.sessions.refresh() }
            graph.scope.launch { graph.notices.refresh() }
            graph.scope.launch { graph.link.onGrantMaybeChanged() }
        }
    }

    override fun onStop() {
        super.onStop()
        model.leave()
    }

    /**
     * Asks to post notifications the first time the app opens without them, never again (Android asks
     * twice at most anyway). The platform's own ask: its answer needs no callback, [onResume] reads it.
     */
    private fun askNotificationsOnce() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        lifecycleScope.launch {
            val first = withContext(Dispatchers.IO) {
                val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)) return@withContext false
                val kept = prefs.edit().putBoolean(KEY_NOTIFICATIONS_ASKED, true).commit()
                if (!kept) Log.w(TAG, "The notification ask couldn't be remembered")
                true
            }
            if (first) {
                notificationsAsked = true
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        private const val TAG = "WatchApp"
        private const val PREFS = "watch_app"
        private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked"
        private const val REQUEST_NOTIFICATIONS = 1

        /** The session's tap (14.1, WO3c): marks the intent for the app's Session page. */
        const val ACTION_SESSION = WatchPage.ACTION_SESSION

        /**
         * The session's tap (14.1, WO3c): the Session complication, its Start, the running session's
         * notification and the Session tile's fallback: this app on its Session page. An app still open
         * is replaced, so the page shows; its own request code and action keep it apart from [todayIntent].
         */
        fun sessionIntent(context: Context): PendingIntent = pageIntent(context, WatchPage.ACTION_SESSION, REQUEST_SESSION)

        /** The Tasks, Habits, Vitals and Meeting complications' tap (14.1, WO5): this app on its Today page. */
        fun todayIntent(context: Context): PendingIntent = pageIntent(context, WatchPage.ACTION_TODAY, REQUEST_TODAY)

        private fun pageIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** Request code 0 was 14.0's check-in tap, now [cloud.wafflecommons.pixelbrainreader.wear.mood.MoodActivity.facesIntent]'s. */
        private const val REQUEST_SESSION = 1
        private const val REQUEST_TODAY = 2
    }
}
