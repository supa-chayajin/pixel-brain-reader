package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

class PhoneLinkTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class FakeTransport : PhoneTransport {
        @Volatile
        var phone: String? = "phone-node"

        @Volatile
        var refusing = false
        val sent: MutableList<Pair<String, ByteArray>> = Collections.synchronizedList(mutableListOf())

        override suspend fun nearbyPhone(): String? = phone

        override suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean {
            if (refusing) return false
            sent += path to bytes
            return true
        }

        fun actions(): List<String> = synchronized(sent) { sent.toList() }
            .filter { it.first == BridgePaths.ACTION }.mapNotNull { BridgeCodec.decodeAction(it.second)?.id }

        fun hellos(): Int = synchronized(sent) { sent.count { it.first == BridgePaths.HELLO } }
    }

    /** The retry's wait, ended by the test: each wait is recorded, and only one may be sleeping at a time. */
    private class FakeSleep {
        private val lock = Any()
        private val all = mutableListOf<Long>()
        private val sleeping = mutableListOf<CompletableDeferred<Unit>>()

        val waits: List<Long> get() = synchronized(lock) { all.toList() }
        val asleep: Int get() = synchronized(lock) { sleeping.size }

        suspend fun sleep(ms: Long) {
            val gate = CompletableDeferred<Unit>()
            synchronized(lock) {
                all += ms
                sleeping += gate
            }
            try {
                gate.await()
            } finally {
                synchronized(lock) { sleeping -= gate }
            }
        }

        /** Ends the wait of the one retry sleeping now. */
        fun wake() {
            synchronized(lock) { sleeping.single().complete(Unit) }
        }
    }

    @Volatile
    private var now = 1_797_000_000_000L

    /** The clock that never moves back (the watch's elapsedRealtime), which times what waits in memory. */
    @Volatile
    private var ticks = 0L
    private var tileUpdates = 0
    private val transport = FakeTransport()
    private val sleeps = FakeSleep()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stopRetries() {
        scope.cancel()
    }

    private var allowed = false

    /** What the phone last heard of the grant, as the watch's preferences keep it. */
    private val grants = object : GrantMemory {
        var value: Boolean? = null
        override fun last(): Boolean? = value
        override fun remember(allowed: Boolean) {
            value = allowed
        }
    }

    private fun link(outbox: File = File(folder.root, "outbox.json")): PhoneLink = PhoneLink(
        transport = transport,
        outbox = OutboxStore(outbox),
        states = StateStore(File(folder.root, "state.json")),
        versionCode = 140_000L,
        clock = { now },
        elapsed = { ticks },
        scope = scope,
        sleep = sleeps::sleep,
        notificationsAllowed = { allowed },
        grantMemory = grants,
        onStateChanged = { tileUpdates++ }
    )

    /** Time passes: both clocks move on. */
    private fun advance(ms: Long) {
        now += ms
        ticks += ms
    }

    private fun mood(id: String) = WatchAction.LogMood(id = id, at = now, score = 4)

    private fun habit(id: String) = WatchAction.ToggleHabit(id = id, at = now, habitId = "run", done = true)

    private fun details(id: String, checkIn: String) = WatchAction.MoodDetails(id = id, at = now, checkIn = checkIn, energy = "low", score = 4)

    private suspend fun PhoneLink.answer(id: String, status: AckStatus) = onMessage(BridgePaths.ACK, BridgeCodec.encode(WatchAck(id, status)))

    /** Waits for what the retry, on another thread, does. */
    private suspend fun until(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(5)
    }

    @Test
    fun `a check-in goes at once, its details only once the phone applied it`() = runBlocking {
        val link = link()

        link.enqueue(mood("m1"))
        link.enqueue(details("d1", checkIn = "m1"))
        assertEquals(listOf("m1"), transport.actions())

        link.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("m1", "d1"), transport.actions())
    }

    @Test
    fun `details of a refused check-in are dropped, never sent`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))
        link.enqueue(details("d1", checkIn = "m1"))

        link.answer("m1", AckStatus.READ_ONLY)
        link.flush(resend = true)

        assertEquals(listOf("m1"), transport.actions())
    }

    @Test
    fun `nothing is sent without a nearby phone, then everything in order, one at a time, once it is back`() = runBlocking {
        val link = link()
        transport.phone = null
        link.enqueue(mood("m1"))
        link.enqueue(habit("h1"))
        assertEquals(emptyList<String>(), transport.actions())

        transport.phone = "phone-node"
        link.onPhoneReachable()
        assertEquals(listOf("m1"), transport.actions())
        assertEquals(1, transport.hellos())

        link.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("m1", "h1"), transport.actions())
    }

    @Test
    fun `an action sent moments ago waits for its answer, then goes again`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))

        link.flush()
        assertEquals(listOf("m1"), transport.actions())

        advance(PhoneLink.RESEND_AFTER_MS)
        link.flush()
        assertEquals(listOf("m1", "m1"), transport.actions())
    }

    @Test
    fun `nothing goes past an action answered failed, which goes again first, the taps behind it after its answer`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))
        link.enqueue(habit("h1"))
        assertEquals(listOf("m1"), transport.actions())

        link.answer("m1", AckStatus.FAILED)
        assertEquals(listOf("m1"), transport.actions())

        advance(PhoneLink.RESEND_AFTER_MS)
        link.flush()
        assertEquals(listOf("m1", "m1"), transport.actions())

        link.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("m1", "m1", "h1"), transport.actions())
    }

    @Test
    fun `a send that fails stops there, and the next flush starts again from the first`() = runBlocking {
        val link = link()
        transport.refusing = true
        link.enqueue(mood("m1"))
        link.enqueue(mood("m2"))
        assertEquals(emptyList<String>(), transport.actions())

        transport.refusing = false
        link.flush()
        assertEquals(listOf("m1"), transport.actions())

        link.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("m1", "m2"), transport.actions())
    }

    @Test
    fun `a habit's number waits, kept, for a phone that reads it, the taps behind it going meanwhile`() = runBlocking {
        val link = link()

        link.enqueue(WatchAction.SetHabitValue(id = "n1", at = now, habitId = "water", value = 750.0))
        link.enqueue(mood("m1"))
        // No state yet: the number stays queued, the check-in goes.
        assertEquals(listOf("m1"), transport.actions())

        link.answer("m1", AckStatus.APPLIED)
        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(WatchState(publishedAt = now, day = "2026-12-12", phoneVersionCode = 140_000L)))
        assertEquals(listOf("m1"), transport.actions())

        // The phone was updated: its state says so, and the number goes.
        link.onMessage(
            BridgePaths.STATE,
            BridgeCodec.encode(WatchState(publishedAt = now + 1, day = "2026-12-12", phoneVersionCode = BridgeVersions.V14_1))
        )
        assertEquals(listOf("m1", "n1"), transport.actions())
    }

    @Test
    fun `any message from the phone sends what waits, one it can't read included`() = runBlocking {
        val link = link()
        transport.refusing = true
        link.enqueue(mood("m1"))
        transport.refusing = false

        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(WatchState(publishedAt = now, day = "2026-12-12")))
        assertEquals(listOf("m1"), transport.actions())

        advance(PhoneLink.RESEND_AFTER_MS)
        link.onMessage(BridgePaths.ACK, "garbage".encodeToByteArray())
        assertEquals(listOf("m1", "m1"), transport.actions())
    }

    @Test
    fun `while anything is queued the watch tries again on its own, twice as long each time, up to 5 minutes`() = runBlocking {
        val link = link()
        transport.phone = null
        link.enqueue(mood("m1"))
        until { sleeps.waits == listOf(30_000L) }

        repeat(5) {
            val before = sleeps.waits.size
            sleeps.wake()
            until { sleeps.waits.size == before + 1 && sleeps.asleep == 1 }
        }
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 240_000L, 300_000L, 300_000L), sleeps.waits)

        transport.phone = "phone-node"
        sleeps.wake()
        until { transport.actions() == listOf("m1") }
    }

    @Test
    fun `an answer lost on the way is asked again by the retry`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))
        assertEquals(listOf("m1"), transport.actions())
        until { sleeps.asleep == 1 }

        advance(PhoneLink.RESEND_AFTER_MS)
        sleeps.wake()

        until { transport.actions() == listOf("m1", "m1") }
    }

    @Test
    fun `the retry stops once nothing is queued, and starts again from 30 s`() = runBlocking {
        val link = link()
        transport.phone = null
        link.enqueue(mood("m1"))
        until { sleeps.asleep == 1 }
        sleeps.wake()
        until { sleeps.waits == listOf(30_000L, 60_000L) && sleeps.asleep == 1 }

        transport.phone = "phone-node"
        link.onPhoneReachable()
        link.answer("m1", AckStatus.APPLIED)
        until { sleeps.asleep == 0 }

        link.enqueue(mood("m2"))
        until { sleeps.asleep == 1 }
        assertEquals(30_000L, sleeps.waits.last())
    }

    @Test
    fun `hello once at the app start, again when the phone comes back, at a glance request only without a state`() = runBlocking {
        val link = link()

        link.onAppStart()
        link.onAppStart()
        assertEquals(1, transport.hellos())

        // A tile or the face's complications ask often, several at once: hello at most once in the gap.
        link.onGlanceRequest()
        assertEquals(1, transport.hellos())
        advance(PhoneLink.HELLO_GAP_MS)
        link.onGlanceRequest()
        link.onGlanceRequest()
        assertEquals(2, transport.hellos())

        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(WatchState(publishedAt = now, day = "2026-12-12")))
        advance(PhoneLink.HELLO_GAP_MS)
        link.onGlanceRequest()
        assertEquals(2, transport.hellos())

        link.onPhoneReachable()
        assertEquals(3, transport.hellos())
    }

    @Test
    fun `the face's complications asking at once say one hello`() = runBlocking {
        val link = link()

        (1..6).map { scope.async { link.onGlanceRequest() } }.awaitAll()

        assertEquals(1, transport.hellos())
    }

    @Test
    fun `a watch clock set back never holds an action in flight past its wait`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))
        assertEquals(listOf("m1"), transport.actions())

        // Two hours back on the wall clock: the wait for the answer runs on the clock that never moves back.
        now -= 2 * 60 * 60_000L
        ticks += PhoneLink.RESEND_AFTER_MS
        link.flush()

        assertEquals(listOf("m1", "m1"), transport.actions())
    }

    @Test
    fun `a watch clock set back never holds back a glance's hello`() = runBlocking {
        val link = link()
        link.onGlanceRequest()
        assertEquals(1, transport.hellos())

        now -= 60 * 60_000L
        ticks += PhoneLink.HELLO_GAP_MS
        link.onGlanceRequest()

        assertEquals(2, transport.hellos())
    }

    @Test
    fun `a hello that didn't leave is said at the next app start`() = runBlocking {
        val link = link()
        transport.phone = null
        link.onAppStart()

        transport.phone = "phone-node"
        link.onAppStart()

        assertEquals(1, transport.hellos())
    }

    @Test
    fun `a state is kept, and the tile asked to update only when what it shows changed`() = runBlocking {
        val link = link()
        val state = WatchState(publishedAt = now, day = "2026-12-12", mood = WatchMood(tags = listOf("walk")))

        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(state))
        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(state.copy(publishedAt = now + 5_000)))
        assertEquals(1, tileUpdates)

        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(state.copy(publishedAt = now + 9_000, readOnly = true)))
        assertEquals(2, tileUpdates)

        val reread = StateStore(File(folder.root, "state.json")).current()
        assertEquals(true, reread?.readOnly)
    }

    @Test
    fun `a message that can't be read changes nothing`() = runBlocking {
        val link = link()

        link.onMessage(BridgePaths.STATE, "garbage".encodeToByteArray())
        link.onMessage(BridgePaths.ACK, "garbage".encodeToByteArray())

        assertEquals(0, tileUpdates)
        assertNull(StateStore(File(folder.root, "state.json")).current())
    }

    @Test
    fun `the outbox outlives the process`() = runBlocking {
        transport.phone = null
        link().enqueue(mood("m1"))

        transport.phone = "phone-node"
        link().onAppStart()

        assertEquals(listOf("m1"), transport.actions())
    }

    @Test
    fun `an action the phone would refuse for its shape isn't queued`() = runBlocking {
        val link = link()

        assertEquals(Queued.REFUSED, link.enqueue(WatchAction.LogMood(id = "not an id!", at = now, score = 4)))
        assertEquals(Queued.REFUSED, link.enqueue(WatchAction.LogMood(id = "m1", at = now, score = 9)))
        assertEquals(emptyList<String>(), transport.actions())
    }

    @Test
    fun `an action the watch couldn't write says so, and nothing goes`() = runBlocking {
        // A file where the outbox's folder should be: the write fails, as on a full storage.
        val blocked = folder.newFile("blocked")
        val link = link(outbox = File(blocked, "outbox.json"))

        assertEquals(Queued.NOT_KEPT, link.enqueue(mood("m1")))
        assertEquals(emptyList<String>(), transport.actions())
        assertEquals(Queued.KEPT, link().enqueue(mood("m2")))
    }
    @Test
    fun `each hello says the notification grant, and a grant that changed is said at the next chance`() = runBlocking {
        val link = link()
        allowed = true

        link.onAppStart()
        assertEquals(1, transport.hellos())
        assertEquals(true, BridgeCodec.decodeHello(transport.sent.last { it.first == BridgePaths.HELLO }.second)?.notifications)
        assertEquals(true, grants.value)

        // Unchanged: nothing more.
        link.onGrantMaybeChanged()
        assertEquals(1, transport.hellos())

        // Turned off in the watch's settings while the app was closed: said with the phone's next message.
        allowed = false
        advance(PhoneLink.HELLO_GAP_MS)
        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(WatchState(publishedAt = now, day = "2026-12-12")))
        assertEquals(2, transport.hellos())
        assertEquals(false, BridgeCodec.decodeHello(transport.sent.last { it.first == BridgePaths.HELLO }.second)?.notifications)

        // Allowed again from the app's ask: said at once.
        allowed = true
        link.onGrantMaybeChanged()
        assertEquals(3, transport.hellos())
    }
}
