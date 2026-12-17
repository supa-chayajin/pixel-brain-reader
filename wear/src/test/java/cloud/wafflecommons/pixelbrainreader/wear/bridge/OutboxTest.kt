package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {

    private val now = 1_797_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    private fun mood(id: String) = WatchAction.LogMood(id = id, at = now, score = 4)

    private fun details(id: String, checkIn: String, energy: String = "low") =
        WatchAction.MoodDetails(id = id, at = now, checkIn = checkIn, energy = energy, score = 4)

    private fun task(id: String) = WatchAction.ToggleTask(id = id, at = now, taskId = "t1", done = true)

    private fun queue(vararg actions: WatchAction): OutboxState =
        actions.fold(OutboxState()) { state, action -> Outbox.enqueue(state, action, now) }

    private fun OutboxState.answer(id: String, status: AckStatus) = Outbox.settle(this, WatchAck(id, status), now)

    private fun OutboxState.ids() = pending.map { it.id }

    private fun List<WatchAction>.ids() = map { it.id }

    @Test
    fun `actions are kept in the order they were taken, each once`() {
        val state = queue(task("a"), mood("b"), task("c"), task("a"))

        assertEquals(listOf("a", "b", "c"), state.ids())
        assertEquals(listOf("a", "b", "c"), Outbox.sendable(state).ids())
    }

    @Test
    fun `a kind the phone's version can't read is kept, unsent, the taps behind it going, until a newer phone`() {
        val number = WatchAction.SetHabitValue(id = "n1", at = now, habitId = "water", value = 750.0)
        val state = queue(number, task("t"))

        assertEquals(listOf("t"), Outbox.sendable(state).ids())
        assertEquals(listOf("t"), Outbox.sendable(state, phoneVersion = 140_000L).ids())
        assertEquals(listOf("n1", "t"), Outbox.sendable(state, phoneVersion = BridgeVersions.V14_1).ids())
        assertEquals(listOf("n1", "t"), state.ids())
    }

    @Test
    fun `a check-in's details wait until the phone applied its check-in`() {
        val queued = queue(mood("m1"), details("d1", checkIn = "m1"))

        assertEquals(listOf("m1"), Outbox.sendable(queued).ids())

        val applied = queued.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("d1"), Outbox.sendable(applied).ids())
        assertTrue(Outbox.isApplied(applied, "m1"))
    }

    @Test
    fun `applied and duplicate settle an action, failed keeps it`() {
        val state = queue(task("a"), task("b"), task("c"))

        val after = state.answer("a", AckStatus.APPLIED).answer("b", AckStatus.DUPLICATE).answer("c", AckStatus.FAILED)

        assertEquals(listOf("c"), after.ids())
        assertTrue(Outbox.isApplied(after, "a"))
        assertTrue(Outbox.isApplied(after, "b"))
        assertFalse(Outbox.isApplied(after, "c"))
    }

    @Test
    fun `a refused check-in takes its queued details along`() {
        for (refusal in listOf(AckStatus.REJECTED, AckStatus.READ_ONLY, AckStatus.UNREADABLE)) {
            val state = queue(mood("m1"), details("d1", checkIn = "m1"), task("t"))

            val after = state.answer("m1", refusal)

            assertEquals(refusal.name, listOf("t"), after.ids())
            assertFalse(Outbox.isApplied(after, "m1"))
        }
    }

    @Test
    fun `details of a refused check-in are never queued`() {
        val refused = queue(mood("m1")).answer("m1", AckStatus.REJECTED)

        val after = Outbox.enqueue(refused, details("d2", checkIn = "m1"), now)

        assertEquals(emptyList<String>(), after.ids())
    }

    @Test
    fun `new details replace the ones still queued for the same check-in`() {
        val state = queue(mood("m1"), details("d1", checkIn = "m1", energy = "low"), task("t"), details("d2", checkIn = "m1", energy = "high"))

        assertEquals(listOf("m1", "t", "d2"), state.ids())
        val applied = state.answer("m1", AckStatus.APPLIED)
        assertEquals(listOf("t", "d2"), Outbox.sendable(applied).ids())
    }

    @Test
    fun `details of another check-in stay queued`() {
        val state = queue(mood("m1"), mood("m2"), details("d1", checkIn = "m1"), details("d2", checkIn = "m2"))

        assertEquals(listOf("m1", "m2", "d1", "d2"), state.ids())
    }

    @Test
    fun `a stop waits for its start, and goes with it when the start is refused`() {
        val start = WatchAction.StartFocus(id = "s1", at = now, minutes = 25)
        val stop = WatchAction.StopFocus(id = "s2", at = now + 1, startId = "s1")
        val keep = WatchAction.KeepPlaying(id = "k1", at = now, startId = "g1")
        val state = queue(start, stop, keep)

        assertEquals(listOf("s1", "k1"), Outbox.sendable(state).ids())
        assertEquals(listOf("s2", "k1"), Outbox.sendable(state.answer("s1", AckStatus.APPLIED)).ids())
        assertEquals(listOf("k1"), state.answer("s1", AckStatus.REJECTED).ids())
    }

    @Test
    fun `a prompt's answer waits for the answer before, and goes with it when that one is refused`() {
        val face = WatchAction.Prompt("f", now, prompt = "checkin:2026-12-17", step = "mood", choice = "4")
        val energy = WatchAction.Prompt("e", now, prompt = "checkin:2026-12-17", step = "energy", choice = "low", after = "f")
        val state = queue(face, energy)

        assertEquals(listOf("f"), Outbox.sendable(state, BridgeVersions.V14_1).ids())
        assertEquals(listOf("e"), Outbox.sendable(state.answer("f", AckStatus.APPLIED), BridgeVersions.V14_1).ids())
        assertTrue(state.answer("f", AckStatus.REJECTED).pending.isEmpty())
    }

    @Test
    fun `a refusal takes along what names what it took`() {
        val start = WatchAction.StartGame(id = "g1", at = now)
        val keep = WatchAction.KeepPlaying(id = "k1", at = now, startId = "g1")
        val stop = WatchAction.StopGame(id = "g2", at = now, startId = "g1")
        val state = queue(start, keep, stop, task("t"))

        val after = state.answer("g1", AckStatus.UNREADABLE)

        assertEquals(listOf("t"), after.ids())
        assertEquals(setOf("g1", "k1", "g2"), after.settled.filterNot { it.applied }.map { it.id }.toSet())
    }

    @Test
    fun `a stop named by the phone's start goes at once`() {
        val stop = WatchAction.StopGame(id = "g2", at = now, startedAt = now - 60_000L)

        assertEquals(listOf("g2"), Outbox.sendable(queue(stop)).ids())
    }

    @Test
    fun `an answer to an action no longer queued changes nothing`() {
        val state = queue(task("a")).answer("a", AckStatus.APPLIED)

        assertEquals(state, state.answer("a", AckStatus.REJECTED))
        assertEquals(state, state.answer("unknown", AckStatus.APPLIED))
    }

    @Test
    fun `an action already answered isn't queued again`() {
        val answered = queue(task("a")).answer("a", AckStatus.APPLIED)

        assertEquals(emptyList<String>(), Outbox.enqueue(answered, task("a"), now).ids())
    }

    @Test
    fun `actions after a held one still go, in order`() {
        val state = queue(mood("m1"), details("d1", checkIn = "m1"), task("t1"), task("t2"))

        assertEquals(listOf("m1", "t1", "t2"), Outbox.sendable(state).ids())
    }

    @Test
    fun `an action naming one the watch no longer remembers goes, and the phone decides`() {
        val state = queue(details("d1", checkIn = "forgotten"))

        assertEquals(listOf("d1"), Outbox.sendable(state).ids())
    }

    @Test
    fun `the answers are kept for 14 days and 500 at most`() {
        var state = OutboxState()
        repeat(Outbox.MAX_SETTLED + 20) { index ->
            state = Outbox.enqueue(state, task("t$index"), now)
            state = Outbox.settle(state, WatchAck("t$index", AckStatus.APPLIED), now)
        }
        assertEquals(Outbox.MAX_SETTLED, state.settled.size)
        assertEquals("t20", state.settled.first().id)

        val later = Outbox.enqueue(state, task("late"), now + 15 * day)
        assertEquals(emptyList<Settled>(), later.settled)
    }

    @Test
    fun `each answer keeps its action's kind as the wire names it, the actions a refusal takes along included`() {
        val state = queue(mood("m1"), details("d1", "m1"), task("t1")).answer("m1", AckStatus.REJECTED).answer("t1", AckStatus.APPLIED)

        assertEquals(listOf("m1" to "mood", "d1" to "mood_details", "t1" to "task"), state.settled.map { it.id to it.kind })
        val every = listOf(
            mood("a"), details("b", "a"), task("c"),
            WatchAction.ToggleHabit("d", now, habitId = "h", done = true), WatchAction.SetHabitValue("e", now, habitId = "h", value = 2.0),
            WatchAction.CycleMode("f", now, from = "work"), WatchAction.StartFocus("g", now, minutes = 25), WatchAction.StopFocus("h", now),
            WatchAction.StartGame("i", now), WatchAction.StopGame("j", now), WatchAction.KeepPlaying("k", now),
            WatchAction.Prompt("l", now, prompt = "p", step = "", choice = null)
        )
        every.forEach { action ->
            val wire = Json.parseToJsonElement(BridgeCodec.encode(action).decodeToString()).jsonObject["body"]!!.jsonObject["type"]!!.jsonPrimitive.content
            assertEquals(wire, Outbox.kindOf(action))
        }
    }
}
