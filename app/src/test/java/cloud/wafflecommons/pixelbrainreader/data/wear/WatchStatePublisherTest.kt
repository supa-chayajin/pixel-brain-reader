package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgePaths
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHello
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

class WatchStatePublisherTest {

    private val source = mockk<WatchStateSource>()
    private val transport = mockk<WatchTransport>()
    private val store = mockk<WatchBridgeStore>(relaxed = true)
    private val publisher = WatchStatePublisher(source, transport, store)

    private var lastSent: String? = null
    private val sent = mutableListOf<Triple<String, String, ByteArray>>()
    private val state = WatchState(day = "2026-12-12", tasks = WatchTasks(open = 2))

    @Before
    fun setUp() {
        coEvery { store.lastSent() } answers { lastSent }
        coEvery { store.setLastSent(any()) } answers { lastSent = firstArg() }
        coEvery { transport.send(any(), any(), any()) } answers {
            sent += Triple(firstArg(), secondArg(), thirdArg())
            true
        }
        coEvery { transport.nearbyWatchesNow() } returns setOf("watch")
        coEvery { source.current() } returns state
    }

    @Test
    fun `a state goes to every nearby watch, stamped with the moment it is sent`() = runTest {
        coEvery { transport.nearbyWatchesNow() } returns setOf("watch", "other")
        publisher.publish(setOf("watch", "other"), state) { 42L }

        assertEquals(setOf("watch", "other"), sent.map { it.first }.toSet())
        assertEquals(setOf(BridgePaths.STATE), sent.map { it.second }.toSet())
        assertEquals(state.copy(publishedAt = 42L), BridgeCodec.decodeState(sent.first().third))
    }

    @Test
    fun `an unchanged state isn't sent again, whatever its moment`() = runTest {
        publisher.publish(setOf("watch"), state) { 1L }
        publisher.publish(setOf("watch"), state.copy(publishedAt = 7L)) { 2L }

        assertEquals(1, sent.size)
    }

    @Test
    fun `a changed state, or a new watch, is sent`() = runTest {
        coEvery { transport.nearbyWatchesNow() } returns setOf("watch", "new")
        publisher.publish(setOf("watch"), state) { 1L }
        publisher.publish(setOf("watch"), state.copy(tasks = WatchTasks(open = 1))) { 2L }
        publisher.publish(setOf("watch", "new"), state.copy(tasks = WatchTasks(open = 1))) { 3L }

        assertEquals(listOf("watch", "watch", "watch", "new"), sent.map { it.first })
    }

    @Test
    fun `a watch no longer nearby as the state goes is never sent to (Q25)`() = runTest {
        coEvery { transport.nearbyWatchesNow() } returns setOf("watch")
        publisher.publish(setOf("watch", "relayed"), state) { 1L }
        assertEquals(listOf("watch"), sent.map { it.first })

        coEvery { transport.nearbyWatchesNow() } returns emptySet()
        publisher.publish(setOf("watch"), state.copy(tasks = WatchTasks(open = 2))) { 2L }
        assertEquals(1, sent.size)
        coVerify(exactly = 1) { store.setLastSent(any()) }
    }

    @Test
    fun `a state that didn't reach a watch is sent again with the same content`() = runTest {
        coEvery { transport.send(any(), any(), any()) } returns false andThen true

        publisher.publish(setOf("watch"), state) { 1L }
        publisher.publish(setOf("watch"), state) { 2L }

        coVerify(exactly = 2) { transport.send("watch", BridgePaths.STATE, any()) }
        coVerify(exactly = 1) { store.setLastSent(any()) }
    }

    @Test
    fun `a hello gets the state at once, from a nearby watch only`() = runTest {
        publisher.answerHello("watch") { 5L }
        publisher.answerHello("far") { 6L }

        assertEquals(listOf("watch"), sent.map { it.first })
        assertEquals(state.copy(publishedAt = 5L), BridgeCodec.decodeState(sent.single().third))
    }

    @Test
    fun `a change of mode the phone's job saw goes to the nearby watch at once, once`() = runTest {
        every { source.modeMayHaveChanged() } just Runs

        publisher.onModeChanged()
        publisher.onModeChanged()

        verify(exactly = 2) { source.modeMayHaveChanged() }
        assertEquals(listOf("watch"), sent.map { it.first })
        assertEquals(BridgePaths.STATE, sent.single().second)
    }

    @Test
    fun `a change of mode with no watch near sends nothing`() = runTest {
        every { source.modeMayHaveChanged() } just Runs
        coEvery { transport.nearbyWatchesNow() } returns emptySet()

        publisher.onModeChanged()

        assertEquals(emptyList<Any>(), sent)
        coVerify(exactly = 0) { source.current() }
    }

    @Test
    fun `the signature follows the content and the watches, not their order`() {
        val bytes = BridgeCodec.encode(state)

        assertEquals(WatchStatePublisher.signatureOf(bytes, setOf("a", "b")), WatchStatePublisher.signatureOf(bytes, setOf("b", "a")))
        assertNotEquals(WatchStatePublisher.signatureOf(bytes, setOf("a")), WatchStatePublisher.signatureOf(bytes, setOf("a", "b")))
        assertNotEquals(
            WatchStatePublisher.signatureOf(bytes, setOf("a")),
            WatchStatePublisher.signatureOf(BridgeCodec.encode(state.copy(day = "2026-12-13")), setOf("a"))
        )
    }
}

class WatchBridgeTest {

    private val router = mockk<WatchActionRouter>()
    private val publisher = mockk<WatchStatePublisher>(relaxed = true)
    private val transport = mockk<WatchTransport>()
    private val store = mockk<WatchBridgeStore>(relaxed = true)
    private val bridge = WatchBridge(router, publisher, transport, store)

    private val acks = mutableListOf<Pair<String, WatchAck?>>()

    @Before
    fun setUp() {
        coEvery { transport.nearbyWatchesNow() } returns setOf("watch")
        val bytes = slot<ByteArray>()
        coEvery { transport.send(any(), BridgePaths.ACK, capture(bytes)) } answers {
            acks += firstArg<String>() to BridgeCodec.decodeAck(bytes.captured)
            true
        }
        coEvery { router.handle(any(), any(), any()) } returns AckStatus.APPLIED
    }

    @Test
    fun `an action is run and answered`() = runTest {
        val action = WatchAction.ToggleHabit("a1", 1_797_000_000_000L, "reading", done = true)

        bridge.onMessage("watch", BridgePaths.ACTION, BridgeCodec.encode(action))

        coVerify(exactly = 1) { router.handle(action, any(), any()) }
        assertEquals(listOf("watch" to WatchAck("a1", AckStatus.APPLIED)), acks)
    }

    @Test
    fun `an action this version can't read is answered unreadable, never run`() = runTest {
        val newer = """{"v":1,"body":{"type":"water","id":"a2","at":5}}""".encodeToByteArray()

        bridge.onMessage("watch", BridgePaths.ACTION, newer)
        bridge.onMessage("watch", BridgePaths.ACTION, "garbage".encodeToByteArray())

        coVerify(exactly = 0) { router.handle(any(), any(), any()) }
        assertEquals(listOf("watch" to WatchAck("a2", AckStatus.UNREADABLE)), acks)
    }

    @Test
    fun `an action from a watch that isn't nearby is run, its answer left for the next try`() = runTest {
        val action = WatchAction.StopFocus("a3", 1_797_000_000_000L)

        bridge.onMessage("far", BridgePaths.ACTION, BridgeCodec.encode(action))

        coVerify(exactly = 1) { router.handle(action, any(), any()) }
        assertEquals(emptyList<Any>(), acks)
    }

    @Test
    fun `a hello is kept with its watch's grant, then answered`() = runTest {
        bridge.onMessage("watch", BridgePaths.HELLO, BridgeCodec.encode(WatchHello(140100L, notifications = true)))

        coVerify(exactly = 1) { store.recordHello(match { it.node == "watch" && it.versionCode == 140100L && it.notifications }) }
        coVerify(exactly = 1) { publisher.answerHello("watch", any()) }
    }

    @Test
    fun `a hello is answered with the state, another path is left alone`() = runTest {
        bridge.onMessage("watch", BridgePaths.HELLO, ByteArray(0))
        bridge.onMessage("watch", "/pbr/v2/action", ByteArray(0))

        coVerify(exactly = 1) { publisher.answerHello("watch", any()) }
        coVerify(exactly = 0) { router.handle(any(), any(), any()) }
    }

    @Test
    fun `a failure never escapes`() = runTest {
        coEvery { publisher.answerHello(any(), any()) } throws IllegalStateException("database")

        bridge.onMessage("watch", BridgePaths.HELLO, ByteArray(0))
    }
}
