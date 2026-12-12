package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhoneLinkTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class FakeTransport : PhoneTransport {
        var phone: String? = "phone-node"
        var refusing = false
        val sent = mutableListOf<Pair<String, ByteArray>>()

        override suspend fun nearbyPhone(): String? = phone

        override suspend fun send(nodeId: String, path: String, bytes: ByteArray): Boolean {
            if (refusing) return false
            sent += path to bytes
            return true
        }

        fun actions(): List<String> = sent.filter { it.first == BridgePaths.ACTION }.mapNotNull { BridgeCodec.decodeAction(it.second)?.id }

        fun hellos(): Int = sent.count { it.first == BridgePaths.HELLO }
    }

    private var now = 1_797_000_000_000L
    private var tileUpdates = 0
    private val transport = FakeTransport()

    private fun link(): PhoneLink = PhoneLink(
        transport = transport,
        outbox = OutboxStore(File(folder.root, "outbox.json")),
        states = StateStore(File(folder.root, "state.json")),
        versionCode = 140_000L,
        clock = { now },
        onStateChanged = { tileUpdates++ }
    )

    private fun mood(id: String) = WatchAction.LogMood(id = id, at = now, score = 4)

    private fun details(id: String, checkIn: String) = WatchAction.MoodDetails(id = id, at = now, checkIn = checkIn, energy = "low", score = 4)

    private suspend fun PhoneLink.answer(id: String, status: AckStatus) = onMessage(BridgePaths.ACK, BridgeCodec.encode(WatchAck(id, status)))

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
    fun `nothing is sent without a nearby phone, and everything, in order, once it is back`() = runBlocking {
        val link = link()
        transport.phone = null
        link.enqueue(mood("m1"))
        link.enqueue(WatchAction.ToggleHabit(id = "h1", at = now, habitId = "run", done = true))
        assertEquals(emptyList<String>(), transport.actions())

        transport.phone = "phone-node"
        link.onPhoneReachable()

        assertEquals(listOf("m1", "h1"), transport.actions())
        assertEquals(1, transport.hellos())
    }

    @Test
    fun `an action sent moments ago waits for its answer, then goes again`() = runBlocking {
        val link = link()
        link.enqueue(mood("m1"))

        link.flush()
        assertEquals(listOf("m1"), transport.actions())

        now += PhoneLink.RESEND_AFTER_MS
        link.flush()
        assertEquals(listOf("m1", "m1"), transport.actions())
    }

    @Test
    fun `failed keeps the action for the next flush, and a send that fails stops the rest`() = runBlocking {
        val link = link()
        transport.refusing = true
        link.enqueue(mood("m1"))
        link.enqueue(mood("m2"))
        assertEquals(emptyList<String>(), transport.actions())

        transport.refusing = false
        link.answer("m1", AckStatus.FAILED)
        assertEquals(emptyList<String>(), transport.actions())

        link.flush()
        assertEquals(listOf("m1", "m2"), transport.actions())
    }

    @Test
    fun `hello once at the app start, again when the phone comes back, at a tile request only without a state`() = runBlocking {
        val link = link()

        link.onAppStart()
        link.onAppStart()
        assertEquals(1, transport.hellos())

        link.onTileRequest()
        assertEquals(2, transport.hellos())

        link.onMessage(BridgePaths.STATE, BridgeCodec.encode(WatchState(publishedAt = now, day = "2026-12-12")))
        link.onTileRequest()
        assertEquals(2, transport.hellos())

        link.onPhoneReachable()
        assertEquals(3, transport.hellos())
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

        assertFalse(link.enqueue(WatchAction.LogMood(id = "not an id!", at = now, score = 4)))
        assertFalse(link.enqueue(WatchAction.LogMood(id = "m1", at = now, score = 9)))
        assertEquals(emptyList<String>(), transport.actions())
    }
}
