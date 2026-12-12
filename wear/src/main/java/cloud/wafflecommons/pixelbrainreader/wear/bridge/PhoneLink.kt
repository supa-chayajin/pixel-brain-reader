package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHello
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The watch's side of the bridge (v14, WO3): queues each action in the [outbox] and sends what can go,
 * in order, to the phone app when it is near; settles the outbox on each answer; keeps the phone's
 * last state in [states] and asks the tiles to update ([onStateChanged]) when what it shows changed.
 *
 * It says hello (the phone then sends its state, built afresh, which reads a lot on the phone) when
 * the app starts, when the phone comes back and when the watch holds no state; never at every tile
 * request, which only reads the stored state. Pure of Android, for the tests.
 */
class PhoneLink(
    private val transport: PhoneTransport,
    private val outbox: OutboxStore,
    private val states: StateStore,
    private val versionCode: Long,
    private val clock: () -> Long,
    private val onStateChanged: () -> Unit
) {

    private val flushLock = Mutex()

    /** When each queued action was last sent (under [flushLock]): one sent moments ago waits for its answer. */
    private val sentAt = HashMap<String, Long>()

    /** A hello went out since the process started: an app start says hello once. */
    @Volatile
    private var greeted = false

    /** Queues [action], kept until the phone answers it, then sends what can go. False when the phone would refuse its shape. */
    suspend fun enqueue(action: WatchAction): Boolean {
        if (!WatchActions.isWellFormed(action)) return false
        outbox.update { Outbox.enqueue(it, action, clock()) }
        flush()
        return true
    }

    /**
     * Sends the queued actions that can go ([Outbox.sendable]), in order, to the nearby phone; stops at
     * the first that doesn't leave. One sent less than [RESEND_AFTER_MS] ago waits for its answer,
     * unless [resend] (the phone just came back: what was in flight may have been lost with it).
     */
    suspend fun flush(resend: Boolean = false) {
        flushLock.withLock {
            val sendable = Outbox.sendable(outbox.read())
            val queued = sendable.mapTo(HashSet()) { it.id }
            sentAt.keys.retainAll(queued)
            val now = clock()
            val due = sendable.filter { action -> resend || sentAt[action.id]?.let { now - it >= RESEND_AFTER_MS } ?: true }
            if (due.isEmpty()) return
            val phone = transport.nearbyPhone() ?: return
            for (action in due) {
                if (!transport.send(phone, BridgePaths.ACTION, BridgeCodec.encode(action))) return
                sentAt[action.id] = now
            }
        }
    }

    /** A message from the phone: an answer settles the outbox (and sends what waited for it), a state is kept. */
    suspend fun onMessage(path: String, bytes: ByteArray) {
        when (path) {
            BridgePaths.ACK -> {
                val ack = BridgeCodec.decodeAck(bytes) ?: return
                var before: OutboxState? = null
                val after = outbox.update { current ->
                    before = current
                    Outbox.settle(current, ack, clock())
                }
                if (after != before) flush()
            }
            BridgePaths.STATE -> {
                val state = BridgeCodec.decodeState(bytes) ?: return
                if (states.save(state)) onStateChanged()
            }
        }
    }

    /** The app started: hello once a process (until one goes out), then everything queued, again. */
    suspend fun onAppStart() {
        if (!greeted) sayHello()
        flush(resend = true)
    }

    /** The phone came back within reach: hello (what changed meanwhile comes back), then everything queued, again. */
    suspend fun onPhoneReachable() {
        sayHello()
        flush(resend = true)
    }

    /** A tile asks for its layout: what is queued goes; hello only while the watch holds no state. */
    suspend fun onTileRequest() {
        if (states.current() == null) sayHello()
        flush()
    }

    private suspend fun sayHello() {
        val phone = transport.nearbyPhone() ?: return
        if (transport.send(phone, BridgePaths.HELLO, BridgeCodec.encode(WatchHello(versionCode)))) greeted = true
    }

    companion object {
        /** How long an action sent waits for its answer before a flush sends it again. */
        const val RESEND_AFTER_MS = 30_000L
    }
}
