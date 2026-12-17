package cloud.wafflecommons.pixelbrainreader.data.wear

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's end of the bridge (v14, WO2): each message from the watch, as [WatchBridgeService]
 * receives it. An action is run ([WatchActionRouter]) and answered; a hello is kept (14.1: whether
 * that watch posts notifications) and answered with the state ([WatchStatePublisher]); a path of a
 * newer version is left alone. Answers go to a nearby
 * watch only (Q25): one that isn't nearby sends again, and the ledger keeps it from applying twice.
 */
@Singleton
class WatchBridge @Inject constructor(
    private val router: WatchActionRouter,
    private val publisher: WatchStatePublisher,
    private val transport: WatchTransport,
    private val store: WatchBridgeStore
) {
    /** Never throws but for cancellation. */
    suspend fun onMessage(nodeId: String, path: String, data: ByteArray) {
        try {
            when (path) {
                BridgePaths.ACTION -> answer(nodeId, data)
                BridgePaths.HELLO -> {
                    // 14.1 (WO7): whether that watch posts its own notifications, which keeps the phone's off the wrist (Q58).
                    BridgeCodec.decodeHello(data)?.let {
                        store.recordHello(WatchHelloRecord(nodeId, it.versionCode, it.notifications, System.currentTimeMillis()))
                    }
                    publisher.answerHello(nodeId)
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A message from the watch not handled: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun answer(nodeId: String, data: ByteArray) {
        val action = BridgeCodec.decodeAction(data)
        val ack = if (action != null) {
            WatchAck(action.id, router.handle(action))
        } else {
            // A kind or a shape this version can't read: dropped, and said so when its id reads.
            BridgeCodec.actionIdOf(data)?.let { WatchAck(it, AckStatus.UNREADABLE) } ?: return
        }
        if (nodeId in transport.nearbyWatchesNow()) transport.send(nodeId, BridgePaths.ACK, BridgeCodec.encode(ack))
    }

    private companion object {
        const val TAG = "WatchBridge"
    }
}
