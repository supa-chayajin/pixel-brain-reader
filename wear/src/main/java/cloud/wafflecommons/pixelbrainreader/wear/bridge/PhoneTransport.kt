package cloud.wafflecommons.pixelbrainreader.wear.bridge

import android.content.Context
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCapabilities
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Data Layer as the watch uses it (v14, WO3; the owner's Q25): messages to the phone app, found
 * by its capability among the nearby nodes only (Bluetooth), never data items, which Google's cloud
 * relays when Bluetooth is down. An interface, so the link's logic runs on the JVM.
 */
interface PhoneTransport {

    /** The nearby node running the phone app ([BridgeCapabilities.PHONE]); null when none is near. */
    suspend fun nearbyPhone(): String?

    /** Sends [bytes] on [path] to the node [nodeId]; false when it couldn't. */
    suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean
}

/** [PhoneTransport] through Play services' Wearable API; every failure, and a call that hangs, reads as "couldn't". */
class PlayPhoneTransport(private val context: Context) : PhoneTransport {

    override suspend fun nearbyPhone(): String? = try {
        withTimeoutOrNull(TIMEOUT_MS) {
            Wearable.getCapabilityClient(context)
                .getCapability(BridgeCapabilities.PHONE, CapabilityClient.FILTER_REACHABLE)
                .await()
        }?.nodes?.filter { it.isNearby }?.minByOrNull { it.id }?.id
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The phone can't be looked up: ${e.javaClass.simpleName}")
        null
    }

    override suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean = try {
        withTimeoutOrNull(TIMEOUT_MS) {
            Wearable.getMessageClient(context).sendMessage(nodeId, path, bytes).await()
        } != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A message to the phone not sent: ${e.javaClass.simpleName}")
        false
    }

    private companion object {
        const val TAG = "PhoneTransport"

        /** A Play services call that takes longer has failed: the outbox keeps the action. */
        const val TIMEOUT_MS = 10_000L
    }
}
