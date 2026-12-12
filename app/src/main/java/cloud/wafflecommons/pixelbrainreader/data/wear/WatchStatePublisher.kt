package cloud.wafflecommons.pixelbrainreader.data.wear

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sends the watch its state (v14, WO2; RFC-010 §4): when it changes, never on a timer. Nothing is
 * read or sent while no watch is nearby; the changes of one moment (a sync's reconcile, a check-in's
 * writes) go as one message ([DEBOUNCE_MS]); an unchanged state is never sent again, a restart
 * included ([WatchBridgeStore.lastSent]); a watch that says hello gets it at once ([answerHello]).
 */
@Singleton
class WatchStatePublisher @Inject constructor(
    private val source: WatchStateSource,
    private val transport: WatchTransport,
    private val store: WatchBridgeStore
) {
    private val started = AtomicBoolean(false)
    private val sending = Mutex()

    /** Follows the nearby watches and the phone's state in [scope], once per process. */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start(scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            transport.nearbyWatches()
                .flatMapLatest { watches ->
                    if (watches.isEmpty()) emptyFlow() else source.states().debounce(DEBOUNCE_MS).map { watches to it }
                }
                .retryAfterFailure()
                .collect { (watches, state) -> publish(watches, state) }
        }
    }

    /**
     * At a moment the mode changes on its own (`WidgetModeWorker`, which WorkManager wakes, the app
     * open or not): the state goes to the nearby watches now, while the job keeps the phone awake,
     * and the running follow reads the mode again (its own wait sleeps while the phone does).
     */
    suspend fun onModeChanged() {
        source.modeMayHaveChanged()
        val watches = transport.nearbyWatchesNow()
        if (watches.isNotEmpty()) publish(watches, source.current())
    }

    /** The state now, to the watch [nodeId] that said hello, when it is nearby. */
    suspend fun answerHello(nodeId: String, now: () -> Long = System::currentTimeMillis) {
        if (nodeId !in transport.nearbyWatchesNow()) return
        val state = source.current()
        sending.withLock { transport.send(nodeId, BridgePaths.STATE, BridgeCodec.encode(state.copy(publishedAt = now()))) }
    }

    /**
     * [state] to every watch in [watches] still nearby as it goes, unless it is what they were last
     * sent. Nearby is asked again here, as every other send does: the set the capability event gave
     * may be hours old, and a watch reached only through the cloud relay is never sent to (Q25).
     */
    internal suspend fun publish(watches: Set<String>, state: WatchState, now: () -> Long = System::currentTimeMillis) {
        sending.withLock {
            val near = watches intersect transport.nearbyWatchesNow()
            if (near.isEmpty()) return@withLock
            val signature = signatureOf(BridgeCodec.encode(state.copy(publishedAt = 0L)), near)
            if (signature == store.lastSent()) return@withLock
            val bytes = BridgeCodec.encode(state.copy(publishedAt = now()))
            var delivered = true
            for (watch in near) {
                if (!transport.send(watch, BridgePaths.STATE, bytes)) delivered = false
            }
            // One that didn't reach a watch is sent again with the next change, or at its hello.
            if (delivered) store.setLastSent(signature)
        }
    }

    /** A source that fails (a database error) is read again a little later, never given up on. */
    private fun <T> Flow<T>.retryAfterFailure(): Flow<T> = retryWhen { cause, attempt ->
        if (cause is CancellationException) return@retryWhen false
        Log.w(TAG, "The watch's state couldn't be read: ${cause.javaClass.simpleName}")
        delay((RETRY_MS shl attempt.coerceAtMost(MAX_BACKOFF_STEPS).toInt()).coerceAtMost(MAX_RETRY_MS))
        true
    }

    companion object {
        private const val TAG = "WatchStatePublisher"

        /** The changes of one moment go as one message. */
        const val DEBOUNCE_MS = 2_000L

        private const val RETRY_MS = 5_000L
        private const val MAX_RETRY_MS = 300_000L
        private const val MAX_BACKOFF_STEPS = 6L
        private const val HEX = "0123456789abcdef"

        /** What was sent, to whom: the state's bytes without their moment, and the watches' ids. */
        fun signatureOf(bytes: ByteArray, watches: Set<String>): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(digest.size * 2)
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                hex.append(HEX[value shr 4]).append(HEX[value and 0x0F])
            }
            return hex.toString() + "|" + watches.sorted().joinToString(",")
        }
    }
}
