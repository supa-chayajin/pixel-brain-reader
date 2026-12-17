package cloud.wafflecommons.pixelbrainreader.data.wear

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusPlatform
import cloud.wafflecommons.pixelbrainreader.data.games.GamePlatform
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How the phone posts its own copy of a prompt (14.1, WO7): off the wrist while a watch posts its own
 * ([localOnly], Q58), and cleared or opened, it takes the watch's away ([applyTo], [mark]).
 */
data class PhoneCopy(val promptId: String, val localOnly: Boolean) {

    /** Local-only while the watch posts its own, and a delete intent that takes the watch's away. */
    fun applyTo(context: Context, builder: NotificationCompat.Builder): NotificationCompat.Builder =
        builder.setLocalOnly(localOnly).setDeleteIntent(WatchPromptReceiver.clearedIntent(context, promptId))

    fun applyTo(context: Context, builder: Notification.Builder): Notification.Builder =
        builder.setLocalOnly(localOnly).setDeleteIntent(WatchPromptReceiver.clearedIntent(context, promptId))

    /**
     * [intent], the copy's content tap, marked: a tap that cancels the notification sends no delete
     * intent, so the activity it opens takes the watch's copy away ([WatchCopies.onOpened]).
     */
    fun mark(intent: Intent): Intent = intent.putExtra(WatchCopies.EXTRA_PROMPT, promptId)
}

/**
 * The watch's own notifications as the phone's posters see them (14.1, WO7): each poster offers its
 * prompt as it posts ([offer]), moves it on (a new offer under the same id) or takes it away
 * ([withdraw]) as its own notification goes. Never in the way of the phone's notification: a prompt
 * that can't be kept leaves the phone's copy to bridge, as in 14.0.
 */
@Singleton
class WatchCopies @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val prompts: WatchPromptStore,
    private val bridgeStore: WatchBridgeStore,
    private val modes: ModesRepository,
    private val focusPlatform: FocusPlatform,
    private val gamePlatform: GamePlatform,
    @param:ApplicationScope private val appScope: CoroutineScope
) {

    /** Keeps [kept] for the watch; how the phone posts its own copy. Never throws but for cancellation. */
    suspend fun offer(kept: KeptPrompt, now: Long = System.currentTimeMillis()): PhoneCopy {
        val id = kept.prompt.id
        // A read-only phone posts none of these (its workers return early): nothing kept there.
        if (VaultWriteGate.readOnly) return PhoneCopy(id, localOnly = false)
        return try {
            prompts.put(kept, now)
            PhoneCopy(id, localOnly = localOnly(kept.prompt.kind, now))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A prompt not kept for the watch: ${e.javaClass.simpleName}")
            PhoneCopy(id, localOnly = false)
        }
    }

    /** Whether a phone notification of [kind] stays off the wrist now: a watch posts its own (Q58) and shows this kind (Q57). */
    suspend fun localOnly(kind: String, now: Long = System.currentTimeMillis()): Boolean = try {
        WatchPromptRules.watchPosts(bridgeStore.hellos(), now) && WatchPromptRules.shows(kind, modes.currentVisibility())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The watch's hellos unreadable: ${e.javaClass.simpleName}")
        false
    }

    /**
     * Whether a 14.1 watch posts its own notifications now (Q58): it then shows the running session
     * itself (WO3c), so the phone's Live Updates stay off the wrist.
     */
    suspend fun watchPosts(now: Long = System.currentTimeMillis()): Boolean = try {
        WatchPromptRules.watchPosts(bridgeStore.hellos(), now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The watch's hellos unreadable: ${e.javaClass.simpleName}")
        false
    }

    /** The phone's copy of [id] went (answered, cancelled, cleared): the watch's goes with the next state. */
    suspend fun withdraw(id: String) = quietly { prompts.remove(id) }

    /** Every prompt of [kind] goes: the phone cancels its one notification of that kind. */
    suspend fun withdrawKind(kind: String) = quietly { prompts.removeKind(kind) }

    /** The same, from a caller that can't wait (a platform's cancel): in the app's scope. */
    fun withdrawKindLater(kind: String) {
        appScope.launch { withdrawKind(kind) }
    }

    /** The prompt the watch answers (14.1, WO7), as the phone keeps it; null once it went. */
    suspend fun kept(id: String): KeptPrompt? = try {
        prompts.get(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The watch's prompts unreadable: ${e.javaClass.simpleName}")
        null
    }

    /** The phone's copy of [prompt] goes: cleared on the watch, so cleared here ("clearing one clears the other"). */
    fun cancelPhoneCopy(prompt: WatchPrompt) {
        when (prompt.kind) {
            WatchPromptKinds.FOCUS_DONE -> focusPlatform.cancelDone()
            WatchPromptKinds.STILL_PLAYING -> gamePlatform.cancelAsk()
            else -> NotificationHelper.cancelPromptCopy(context, prompt.kind, prompt.id)
        }
    }

    /** An activity opened by a copy's content tap ([PhoneCopy.mark]): that prompt goes from the watch. */
    fun onOpened(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_PROMPT)?.takeIf { it.isNotBlank() && it.length <= WatchActions.MAX_REF } ?: return
        intent.removeExtra(EXTRA_PROMPT)
        appScope.launch { withdraw(id) }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The watch keeps its copy until it ends or is cleared there.
            Log.w(TAG, "A prompt not taken away from the watch: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "WatchCopies"
        const val EXTRA_PROMPT = "cloud.wafflecommons.pixelbrainreader.extra.WATCH_PROMPT"
    }
}
