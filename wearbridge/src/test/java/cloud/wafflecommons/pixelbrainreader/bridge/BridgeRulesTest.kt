package cloud.wafflecommons.pixelbrainreader.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeRulesTest {

    private val at = 1_797_000_000_000L

    @Test
    fun `every path starts with the prefix the listeners filter on`() {
        for (path in listOf(BridgePaths.ACTION, BridgePaths.ACK, BridgePaths.STATE, BridgePaths.HELLO)) {
            assertTrue(path, path.startsWith(BridgePaths.PREFIX))
        }
    }

    @Test
    fun `a mode cycles as the phone's tile does`() {
        assertEquals(WatchModeKeys.PERSONAL, WatchModeKeys.next(WatchModeKeys.WORK))
        assertEquals(WatchModeKeys.OFF, WatchModeKeys.next(WatchModeKeys.PERSONAL))
        assertEquals(WatchModeKeys.WORK, WatchModeKeys.next(WatchModeKeys.OFF))
        assertNull(WatchModeKeys.next("holiday"))
        assertNull(WatchModeKeys.next(null))
    }

    @Test
    fun `a well-formed action has an id, a moment and values in range`() {
        assertTrue(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 1)))
        assertTrue(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 5, energy = "high", quadrant = "charged")))
        assertTrue(WatchActions.isWellFormed(WatchAction.StartFocus("a", at, 90)))
        assertTrue(WatchActions.isWellFormed(WatchAction.KeepPlaying("a", at)))
        assertTrue(WatchActions.isWellFormed(WatchAction.KeepPlaying("6b1f0c1e-0000-4000-8000-000000000001", at)))
        assertTrue(WatchActions.isWellFormed(WatchAction.KeepPlaying("A_9-z", at)))

        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("", at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus(" ", at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("x".repeat(65), at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("a|1", at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("a\n1", at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("caf\u00e9", at)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("a", 0L)))
        assertFalse(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 0)))
        assertFalse(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 6)))
        assertFalse(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 3, tags = List(13) { "t$it" })))
        assertFalse(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 3, feelings = listOf("x".repeat(65)))))
        assertFalse(WatchActions.isWellFormed(WatchAction.LogMood("a", at, score = 3, energy = "x".repeat(65))))
        assertFalse(WatchActions.isWellFormed(WatchAction.ToggleTask("a", at, taskId = " ", done = true)))
        assertFalse(WatchActions.isWellFormed(WatchAction.ToggleHabit("a", at, habitId = "h".repeat(201), done = true)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StartFocus("a", at, 0)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StartFocus("a", at, 601)))
        assertFalse(WatchActions.isWellFormed(WatchAction.CycleMode("a", at, from = "x".repeat(65))))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopGame("a", at, startedAt = 0L)))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("a", at, startedAt = -1L)))
        assertFalse(WatchActions.isWellFormed(WatchAction.KeepPlaying("a", at, startedAt = 0L)))
        assertTrue(WatchActions.isWellFormed(WatchAction.StopGame("a", at, startedAt = at - 1)))
        assertTrue(WatchActions.isWellFormed(WatchAction.StopGame("b", at, startId = "a")))
        assertTrue(WatchActions.isWellFormed(WatchAction.StopFocus("b", at, startId = "6b1f0c1e-0000-4000-8000-000000000001")))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopGame("b", at, startId = "")))
        assertFalse(WatchActions.isWellFormed(WatchAction.StopFocus("b", at, startId = "a|1")))
        assertFalse(WatchActions.isWellFormed(WatchAction.KeepPlaying("b", at, startId = "x".repeat(65))))
    }

    @Test
    fun `a check-in's details name a check-in the watch logged, and stay in range`() {
        assertTrue(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a")))
        assertTrue(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", energy = "low", feelings = emptyList(), tags = emptyList())))

        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "")))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a|1")))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", tags = List(13) { "t$it" })))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", feelings = listOf("x".repeat(65)))))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", quadrant = "x".repeat(65))))
        assertTrue(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", energy = "", quadrant = "", score = 5)))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", score = 0)))
        assertFalse(WatchActions.isWellFormed(WatchAction.MoodDetails("b", at, checkIn = "a", score = 6)))
    }

    @Test
    fun `a line is one line, cut with an ellipsis`() {
        assertEquals("Call the bank", BridgeText.line("  Call\tthe\n\nbank  "))
        assertEquals("a b", BridgeText.line("a\u0000\u0007b"))
        assertEquals("abcdefghi…", BridgeText.line("abcdefghijklmnop", max = 10))
        assertEquals("abcdefghij", BridgeText.line("abcdefghij", max = 10))
        assertEquals("", BridgeText.line(" \n "))
    }

    @Test
    fun `a cut never splits a character written as two chars`() {
        val line = BridgeText.line("abcdefgh😀xyz", max = 10)

        assertEquals("abcdefgh…", line)
        assertFalse(line.any { it.isSurrogate() })
    }

    @Test
    fun `a cut drops the space before the ellipsis`() {
        assertEquals("abcd…", BridgeText.line("abcd efghijk", max = 6))
    }

    @Test
    fun `a focus session ends after its minutes`() {
        assertEquals(at + 25 * 60_000L, WatchFocus(at, 25).endsAt)
    }

    @Test
    fun `a habit's number is finite, from 0 to its cap, for a habit named`() {
        assertTrue(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", 0.0)))
        assertTrue(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", WatchActions.MAX_HABIT_VALUE)))
        assertFalse(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", -1.0)))
        assertFalse(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", WatchActions.MAX_HABIT_VALUE + 1)))
        assertFalse(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", Double.NaN)))
        assertFalse(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, "water", Double.POSITIVE_INFINITY)))
        assertFalse(WatchActions.isWellFormed(WatchAction.SetHabitValue("a", at, " ", 1.0)))
    }

    @Test
    fun `a 14_0 phone reads 14_0's kinds only, a 14_1 phone the habit's number too`() {
        val fourteenZero = listOf(
            WatchAction.LogMood("a", at, 3), WatchAction.MoodDetails("b", at, checkIn = "a"),
            WatchAction.ToggleTask("c", at, "t", true), WatchAction.ToggleHabit("d", at, "h", true),
            WatchAction.CycleMode("e", at), WatchAction.StartFocus("f", at, 25), WatchAction.StopFocus("g", at),
            WatchAction.StartGame("h", at), WatchAction.StopGame("i", at), WatchAction.KeepPlaying("j", at)
        )
        val fourteenOne = listOf(
            WatchAction.SetHabitValue("k", at, "water", 250.0),
            WatchAction.Prompt("l", at, prompt = "checkin:2026-12-17", step = WatchPromptKinds.STEP_MOOD, choice = "4")
        )

        // A 14.0 phone, or no state yet: 0.
        assertTrue(fourteenZero.all { BridgeVersions.phoneReads(it, 0L) })
        for (action in fourteenOne) {
            assertFalse(BridgeVersions.phoneReads(action, 0L))
            assertFalse(BridgeVersions.phoneReads(action, 140000L))
            assertTrue(BridgeVersions.phoneReads(action, BridgeVersions.V14_1))
            assertTrue(BridgeVersions.phoneReads(action, 150000L))
        }
    }

    @Test
    fun `a prompt's answer names its prompt, a short step and choice, and the answer before by its id`() {
        val answer = WatchAction.Prompt("a", at, prompt = "checkin:2026-12-17", step = WatchPromptKinds.STEP_ENERGY, choice = "low", after = "b")

        assertTrue(WatchActions.isWellFormed(answer))
        // Cleared on the watch: no choice.
        assertTrue(WatchActions.isWellFormed(answer.copy(choice = null, after = null)))
        assertTrue(WatchActions.isWellFormed(answer.copy(step = "")))
        assertFalse(WatchActions.isWellFormed(answer.copy(prompt = " ")))
        assertFalse(WatchActions.isWellFormed(answer.copy(prompt = "p".repeat(WatchActions.MAX_REF + 1))))
        assertFalse(WatchActions.isWellFormed(answer.copy(choice = "")))
        assertFalse(WatchActions.isWellFormed(answer.copy(choice = "c".repeat(WatchLimits.CHOICE_KEY + 1))))
        assertFalse(WatchActions.isWellFormed(answer.copy(step = "s".repeat(WatchLimits.CHOICE_KEY + 1))))
        assertFalse(WatchActions.isWellFormed(answer.copy(after = "a|1")))
    }

    @Test
    fun `a game start names the page the watch showed, by a key that fits, or none`() {
        assertTrue(WatchActions.isWellFormed(WatchAction.StartGame("a", at)))
        assertTrue(WatchActions.isWellFormed(WatchAction.StartGame("a", at, page = "0123456789abcdef0123456789abcdef")))
        assertFalse(WatchActions.isWellFormed(WatchAction.StartGame("a", at, page = "")))
        assertFalse(WatchActions.isWellFormed(WatchAction.StartGame("a", at, page = "k".repeat(WatchActions.MAX_KEY + 1))))
    }
}
