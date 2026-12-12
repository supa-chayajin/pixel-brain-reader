package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Where the watch's messages arrive (v14, WO2): Play services binds this service when a message on
 * [BridgePaths.PREFIX] comes from the watch app (same application id, same key), starting the app's
 * process if it isn't running. Play services calls it on a background thread, one message at a
 * time: waiting for each one here keeps the actions in their order and the service bound while it
 * is applied.
 */
@AndroidEntryPoint
class WatchBridgeService : WearableListenerService() {

    @Inject
    lateinit var bridge: WatchBridge

    override fun onMessageReceived(event: MessageEvent) {
        if (!event.path.startsWith(BridgePaths.PREFIX)) return
        runBlocking { bridge.onMessage(event.sourceNodeId, event.path, event.data) }
    }
}
