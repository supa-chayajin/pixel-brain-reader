package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCapabilities
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

/**
 * Where the phone's messages arrive (v14, WO3): Play services binds this service for a message on
 * [BridgePaths.PREFIX] from the phone app (same application id, same key), and when the phone app's
 * capability changes, starting the watch app's process if it isn't running. Play services calls it on
 * a background thread, one event at a time: waiting for each here keeps the answers in their order.
 */
class WatchListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        if (!event.path.startsWith(BridgePaths.PREFIX)) return
        val link = (application as WearApp).graph.link
        runBlocking { link.onMessage(event.path, event.data) }
    }

    override fun onCapabilityChanged(info: CapabilityInfo) {
        if (info.name != BridgeCapabilities.PHONE || info.nodes.none { it.isNearby }) return
        // The phone is back within reach (Q25: over Bluetooth only): what waited goes.
        val link = (application as WearApp).graph.link
        runBlocking { link.onPhoneReachable() }
    }
}
