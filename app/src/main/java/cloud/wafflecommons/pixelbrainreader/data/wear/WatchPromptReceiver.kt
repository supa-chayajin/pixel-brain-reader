package cloud.wafflecommons.pixelbrainreader.data.wear

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The phone's copy of a prompt was cleared (14.1, WO7): the watch's goes with the next state
 * ("clearing one clears the other"). Not exported: only the copies' own delete intents reach it.
 */
@AndroidEntryPoint
class WatchPromptReceiver : BroadcastReceiver() {

    @Inject lateinit var copies: WatchCopies
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CLEARED) return
        val id = intent.data?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
        val pending = goAsync()
        appScope.launch {
            try {
                copies.withdraw(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_CLEARED = "cloud.wafflecommons.pixelbrainreader.watch.PROMPT_CLEARED"
        private const val SCHEME = "pbr-prompt"

        /** One per prompt: the prompt's id as the intent's data, so two copies never share a delete intent. */
        fun clearedIntent(context: Context, promptId: String): PendingIntent {
            val intent = Intent(context, WatchPromptReceiver::class.java)
                .setAction(ACTION_CLEARED)
                .setData(Uri.fromParts(SCHEME, promptId, null))
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
