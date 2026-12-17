package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHello
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** What [PhoneLink.enqueue] did with an action. */
enum class Queued {
    /** In the watch's outbox: it goes as soon as it can, until the phone answers it. */
    KEPT,

    /** Not queued: the phone would refuse its shape. */
    REFUSED,

    /** Not queued: the watch couldn't write its outbox (its storage full, say). */
    NOT_KEPT
}

/**
 * The watch's side of the bridge (v14, WO3): queues each action in the [outbox] and sends them to the
 * phone app when it is near; settles the outbox on each answer; keeps the phone's last state in
 * [states] and hands the change to [onStateChanged] (the tile and the complications update) when what
 * it shows changed.
 *
 * One action is in flight at a time, the first queued: the next goes once the phone has answered it,
 * so the phone applies the taps in the order they were made, a failure's resend included (its router
 * takes them in order, W10). Every message from the phone sends what can go, and while anything is
 * queued the link tries again on its own, in [scope]: [FIRST_RETRY_MS] after, then twice as long each
 * time up to [MAX_RETRY_MS], until the outbox is empty.
 *
 * It says hello (the phone then sends its state, built afresh, which reads a lot on the phone) when
 * the app starts, when the phone comes back, and when a tile or a complication asks while the watch
 * holds no state, at most once in [HELLO_GAP_MS] (the face asks for several at once). Pure of
 * Android, for the tests.
 *
 * [clock] dates what the outbox keeps (a tap's moment, an answer's); [elapsed], a clock that never
 * moves back, times what waits in memory (an action in flight, the gap between hellos), so a watch
 * clock set back never holds the queue or a hello until it comes round again.
 */
class PhoneLink(
    private val transport: PhoneTransport,
    private val outbox: OutboxStore,
    private val states: StateStore,
    private val versionCode: Long,
    private val clock: () -> Long,
    private val elapsed: () -> Long,
    private val scope: CoroutineScope,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    /** Whether the watch app may post its own notifications now (14.1, WO7): said in each hello. */
    private val notificationsAllowed: () -> Boolean = { false },
    /** What the last hello the phone got said of that grant, kept across processes. */
    private val grantMemory: GrantMemory = GrantMemory.None,
    private val onStateChanged: (StateChange) -> Unit
) {

    private val flushLock = Mutex()

    /** When each queued action was last sent, on [elapsed] (under [flushLock]): one sent moments ago waits for its answer. */
    private val sentAt = HashMap<String, Long>()

    /** The retry waiting to run (under [flushLock]): one at a time. */
    private var retry: Job? = null

    /** How long the next retry waits (under [flushLock]). */
    private var retryWait = FIRST_RETRY_MS

    /** A hello went out since the process started: an app start says hello once. */
    @Volatile
    private var greeted = false

    /** When a hello was last tried, on [elapsed]; [NEVER] before any. */
    private val lastHello = AtomicLong(NEVER)

    /** When a tile's request last checked the phone's reach, on [elapsed]'s clock. */
    private val lastReachCheck = AtomicLong(NEVER)

    private val reach = MutableStateFlow<Boolean?>(null)

    /**
     * What the link last saw of the phone (14.1, WO3b, for the tiles' phone-away line): false once a
     * send, a hello or a tile's check found no phone near, or the capability said it left; true once
     * the phone answered or came back; null before either.
     */
    val reachable: StateFlow<Boolean?> = reach.asStateFlow()

    /**
     * Queues [action], kept until the phone answers it, then sends what can go. [Queued.REFUSED] when
     * the phone would refuse its shape, [Queued.NOT_KEPT] when the outbox couldn't be written: either
     * way nothing will go, and the screen says so.
     */
    suspend fun enqueue(action: WatchAction): Queued {
        val queued = queue(action)
        if (queued == Queued.KEPT) flush(fresh = true)
        return queued
    }

    /**
     * Queues [action] without sending (14.1, WO3b): a tile answers its tap with the look it leaves at
     * once, and sends after ([flush] with fresh), since a send can wait on the radio for seconds.
     */
    suspend fun queue(action: WatchAction): Queued {
        if (!WatchActions.isWellFormed(action)) return Queued.REFUSED
        try {
            outbox.update { Outbox.enqueue(it, action, clock()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Queued.NOT_KEPT
        }
        return Queued.KEPT
    }

    /**
     * Sends the first queued action that can go ([Outbox.sendable]) to the nearby phone, unless it is
     * in flight: sent less than [RESEND_AFTER_MS] ago and not answered yet, or answered failed (which
     * waits the same). Nothing behind it goes before its answer. [resend]: the phone just came back,
     * so what was in flight may have been lost with it. [fresh]: something moved (a tap, an answer,
     * the phone back, the app opened), so the retry starts again from [FIRST_RETRY_MS].
     */
    suspend fun flush(resend: Boolean = false, fresh: Boolean = false) {
        flushLock.withLock { flushLocked(resend, fresh) }
    }

    /**
     * A message from the phone: an answer settles the outbox, a state is kept. Any message, one that
     * can't be read included, says the phone is there: what waits goes (an answer lost on the way, or
     * the phone back over Bluetooth while the capability never left).
     */
    suspend fun onMessage(path: String, bytes: ByteArray) {
        reach.value = true
        var moved = false
        when (path) {
            BridgePaths.ACK -> BridgeCodec.decodeAck(bytes)?.let { ack ->
                var before: OutboxState? = null
                val after = outbox.update { current ->
                    before = current
                    Outbox.settle(current, ack, clock())
                }
                moved = after != before
            }
            BridgePaths.STATE -> BridgeCodec.decodeState(bytes)?.let { state -> states.save(state)?.let(onStateChanged) }
        }
        // A grant changed with the app closed (allowed in the watch's settings): the phone hears it with its next message.
        if (grantChanged() && claimGlanceHello()) sendHello()
        flush(fresh = moved)
    }

    /** The app came to the screen: hello once a process (until one goes out) or when the grant changed, then what is queued. */
    suspend fun onAppStart() {
        if (!greeted || grantChanged()) sayHello()
        flush(fresh = true)
    }

    /**
     * The notification grant may have changed (14.1, WO7: the app's ask answered, or a look at it): a
     * hello says so when it differs from what the phone last heard, which then keeps its copies off the
     * wrist or lets them bridge again (Q58).
     */
    suspend fun onGrantMaybeChanged() {
        if (grantChanged()) sayHello()
    }

    /** The grant differs from what the last hello the phone got said (none yet counts as "not allowed"). */
    private fun grantChanged(): Boolean = (grantMemory.last() ?: false) != notificationsAllowed()

    /** The phone came back within reach: hello (what changed meanwhile comes back), then what is queued, again. */
    suspend fun onPhoneReachable() {
        reach.value = true
        sayHello()
        flush(resend = true, fresh = true)
    }

    /** The phone left the watch's reach, as the capability says (14.1, WO3b): the tiles say so. */
    fun onPhoneGone() {
        reach.value = false
    }

    /**
     * A tile or a complication asks for its data: what is queued goes (after the process ended, the
     * face asking may be the only thing that wakes the link); hello only while the watch holds no
     * state, at most once in [HELLO_GAP_MS]; and, as often at most, a look at whether the phone is near
     * (14.1, WO3b), so a tile drawn while nothing waits can still say the phone is away.
     */
    suspend fun onGlanceRequest() {
        // The state read first, then the gap claimed in one step: of the requests the face makes at once, one says hello.
        if ((states.current() == null || grantChanged()) && claimGlanceHello()) sendHello()
        if (claim(lastReachCheck)) reach.value = transport.nearbyPhone() != null
        flush()
    }

    /** True for one caller only, once [HELLO_GAP_MS] passed since the last hello tried: that caller's moment is claimed. */
    private fun claimGlanceHello(): Boolean = claim(lastHello)

    /** True for one caller only, once [HELLO_GAP_MS] passed since [last]'s moment: that caller's moment is claimed. */
    private fun claim(last: AtomicLong): Boolean {
        val now = elapsed()
        val before = last.get()
        if (before != NEVER && now - before < HELLO_GAP_MS) return false
        return last.compareAndSet(before, now)
    }

    private suspend fun flushLocked(resend: Boolean, fresh: Boolean) {
        if (fresh) {
            retry?.cancel()
            retry = null
            retryWait = FIRST_RETRY_MS
        }
        sendFirst(resend)
        retryLater()
    }

    private suspend fun sendFirst(resend: Boolean) {
        val state = outbox.read()
        sentAt.keys.retainAll(state.pending.mapTo(HashSet()) { it.id })
        // What the phone's last state says it reads (14.1): a newer kind waits for a newer phone.
        val first = Outbox.sendable(state, states.current()?.phoneVersionCode ?: 0L).firstOrNull() ?: return
        val now = elapsed()
        val inFlight = sentAt[first.id]?.let { now - it < RESEND_AFTER_MS } ?: false
        if (inFlight && !resend) return
        val phone = transport.nearbyPhone()
        reach.value = phone != null
        if (phone == null) return
        if (transport.send(phone, BridgePaths.ACTION, BridgeCodec.encode(first))) sentAt[first.id] = now
    }

    /** While anything is queued, one retry waits, longer each time; none once the outbox is empty. */
    private suspend fun retryLater() {
        if (outbox.read().pending.isEmpty()) {
            retry?.cancel()
            retry = null
            retryWait = FIRST_RETRY_MS
            return
        }
        if (retry?.isActive == true) return
        val wait = retryWait
        retryWait = (retryWait * 2).coerceAtMost(MAX_RETRY_MS)
        retry = scope.launch {
            sleep(wait)
            flushLock.withLock {
                retry = null
                flushLocked(resend = false, fresh = false)
            }
        }
    }

    private suspend fun sayHello() {
        lastHello.set(elapsed())
        sendHello()
    }

    private suspend fun sendHello() {
        val phone = transport.nearbyPhone()
        reach.value = phone != null
        if (phone == null) return
        val allowed = notificationsAllowed()
        if (transport.send(phone, BridgePaths.HELLO, BridgeCodec.encode(WatchHello(versionCode, notifications = allowed)))) {
            greeted = true
            grantMemory.remember(allowed)
        }
    }

    companion object {
        /** How long an action sent waits for its answer before a flush sends it again. */
        const val RESEND_AFTER_MS = 30_000L

        /** The first retry, as long as an answer is awaited: an action sent then is due again when it runs. */
        const val FIRST_RETRY_MS = RESEND_AFTER_MS

        /** The longest a retry waits, the phone away. */
        const val MAX_RETRY_MS = 5 * 60_000L

        /** The least time between two hellos a tile or a complication asks for. */
        const val HELLO_GAP_MS = 30_000L

        /** [lastHello] before any hello. */
        private const val NEVER = Long.MIN_VALUE
    }
}

/**
 * What the last hello the phone got said of the watch's notification grant (14.1, WO7), kept across
 * processes: a grant changed while no hello went (the app closed) is said at the next chance.
 */
interface GrantMemory {
    fun last(): Boolean?
    fun remember(allowed: Boolean)

    /** Remembers nothing: every hello says the grant, none is said for a change alone. */
    object None : GrantMemory {
        override fun last(): Boolean? = null
        override fun remember(allowed: Boolean) = Unit
    }
}
