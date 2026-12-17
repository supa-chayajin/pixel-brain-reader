package cloud.wafflecommons.pixelbrainreader.wear.bridge

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCapabilities
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Where the phone's messages arrive (v14, WO3): Play services binds this service for a message on
 * [BridgePaths.PREFIX] from the phone app (same application id, same key), and when the phone app's
 * capability changes, starting the watch app's process if it isn't running. Play services calls it on
 * a background thread, one event at a time: waiting for each here keeps the answers in their order.
 *
 * A write the watch can't make (its storage full) is logged, never thrown at Play services' thread,
 * which would end the app: an answer not kept means a resend and a duplicate answer, a state not kept
 * comes back with the phone's next change or hello.
 */
class WatchListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        if (!event.path.startsWith(BridgePaths.PREFIX)) return
        val link = (application as WearApp).graph.link
        runBlocking { logFailure("A message from the phone") { link.onMessage(event.path, event.data) } }
    }

    override fun onCapabilityChanged(info: CapabilityInfo) {
        if (info.name != BridgeCapabilities.PHONE) return
        val link = (application as WearApp).graph.link
        if (info.nodes.none { it.isNearby }) {
            // Gone from reach (14.1, WO3b): the tiles say so; nothing else changes.
            link.onPhoneGone()
            return
        }
        // The phone is back within reach (Q25: over Bluetooth only): what waited goes.
        runBlocking { logFailure("The phone coming back") { link.onPhoneReachable() } }
    }

    private suspend fun logFailure(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$what wasn't handled: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "WatchListener"
    }
}
