package cloud.wafflecommons.pixelbrainreader.data.wear

import android.content.Context
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCapabilities
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Data Layer as the bridge uses it (v14, WO2; the owner's Q25): messages, to nearby nodes only
 * (Bluetooth), never data items, which Google's cloud relays when Bluetooth is down. An interface,
 * so the bridge's logic runs on the JVM; the implementation catches every Play services failure.
 */
interface WatchTransport {

    /** The nearby nodes running the watch app ([BridgeCapabilities.WATCH]) as they come and go; empty when none or unknown. */
    fun nearbyWatches(): Flow<Set<String>>

    /** The same, now. */
    suspend fun nearbyWatchesNow(): Set<String>

    /** Sends [bytes] on [path] to the node [nodeId]; false when it couldn't. */
    suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean
}

/** [WatchTransport] through Play services' Wearable API: the capability client finds the watch, the message client talks to it. */
@Singleton
class PlayWatchTransport @Inject constructor(@param:ApplicationContext private val context: Context) : WatchTransport {

    override fun nearbyWatches(): Flow<Set<String>> = callbackFlow {
        val listener = CapabilityClient.OnCapabilityChangedListener { info -> trySend(nearbyOf(info.nodes)) }
        val listening = try {
            Wearable.getCapabilityClient(context).addListener(listener, BridgeCapabilities.WATCH).await()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.statusCode == CommonStatusCodes.API_NOT_CONNECTED) {
                // No Wearable API on this device: no watch will ever come, nothing to try again.
                Log.i(TAG, "No Wear OS support here: no watch to follow")
                false
            } else {
                // Play services refusing for now: the follow ends with the failure, and its collector
                // (the publisher's retry) registers again a little later.
                throw e
            }
        }
        trySend(nearbyWatchesNow())
        awaitClose {
            if (listening) {
                try {
                    Wearable.getCapabilityClient(context).removeListener(listener, BridgeCapabilities.WATCH)
                } catch (e: Exception) {
                    Log.w(TAG, "The watch listener not removed: ${e.javaClass.simpleName}")
                }
            }
        }
    }.distinctUntilChanged()

    override suspend fun nearbyWatchesNow(): Set<String> = try {
        val info = Wearable.getCapabilityClient(context)
            .getCapability(BridgeCapabilities.WATCH, CapabilityClient.FILTER_REACHABLE)
            .await()
        nearbyOf(info.nodes)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The nearby watches can't be listed: ${e.javaClass.simpleName}")
        emptySet()
    }

    override suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean = try {
        Wearable.getMessageClient(context).sendMessage(nodeId, path, bytes).await()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A message to the watch not sent: ${e.javaClass.simpleName}")
        false
    }

    /** Only the nodes over Bluetooth: one reached through the cloud is never sent to (Q25). */
    private fun nearbyOf(nodes: Set<Node>): Set<String> = nodes.filter { it.isNearby }.map { it.id }.toSet()

    private companion object {
        const val TAG = "WatchTransport"
    }
}
