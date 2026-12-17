package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModes
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TodayTapsTest {

    private val at = TileFixtures.at(10, 0)

    private fun view(state: WatchState = TileFixtures.state(), pending: List<WatchAction> = emptyList()) = PendingView.of(state, pending)

    @Test
    fun `a task tap sends the opposite of what the page showed`() {
        assertEquals(WatchAction.ToggleTask("a", at, "t1", done = true), TodayTaps.task(view(), "t1", "a", at))
        assertEquals(WatchAction.ToggleTask("a", at, "t3", done = false), TodayTaps.task(view(), "t3", "a", at))
        // Ticked and still waiting: a second tap takes it back.
        val ticked = view(pending = listOf(WatchAction.ToggleTask("x", at, "t1", done = true)))
        assertEquals(WatchAction.ToggleTask("a", at, "t1", done = false), TodayTaps.task(ticked, "t1", "a", at))
    }

    @Test
    fun `a task gone, or a read-only phone, sends nothing`() {
        assertNull(TodayTaps.task(view(), "t9", "a", at))
        assertNull(TodayTaps.task(view(TileFixtures.state(readOnly = true)), "t1", "a", at))
    }

    @Test
    fun `a plain habit ticks, a measurable one opens its number on a 14_1 phone instead`() {
        assertEquals(WatchAction.ToggleHabit("a", at, "h2", done = false), TodayTaps.habit(view(), "h2", "a", at))
        assertNull(TodayTaps.habit(view(), "h1", "a", at))
    }

    @Test
    fun `a 14_0 phone's measurable habit ticks as a plain one`() {
        val old = view(TileFixtures.state().copy(phoneVersionCode = 140000L))

        assertEquals(WatchAction.ToggleHabit("a", at, "h1", done = true), TodayTaps.habit(old, "h1", "a", at))
    }

    @Test
    fun `a habit the phone counts itself never ticks here`() {
        val habits = WatchHabits(done = 0, total = 1, items = listOf(WatchHabit("h3", "Steps", automatic = true)))

        assertNull(TodayTaps.habit(view(TileFixtures.state(habits = habits)), "h3", "a", at))
    }

    @Test
    fun `a number is sent when it changed and stays within the bridge's bounds`() {
        assertEquals(WatchAction.SetHabitValue("a", at, "h1", 1750.0), TodayTaps.habitValue(view(), "h1", 1750.0, "a", at))
        assertNull(TodayTaps.habitValue(view(), "h1", 1500.0, "a", at))
        assertNull(TodayTaps.habitValue(view(), "h1", -250.0, "a", at))
        assertNull(TodayTaps.habitValue(view(), "h1", Double.NaN, "a", at))
        assertNull(TodayTaps.habitValue(view(), "h1", WatchActions.MAX_HABIT_VALUE * 2, "a", at))
    }

    @Test
    fun `no number for a plain habit, a 14_0 phone or a read-only one`() {
        assertNull(TodayTaps.habitValue(view(), "h2", 3.0, "a", at))
        assertNull(TodayTaps.habitValue(view(TileFixtures.state().copy(phoneVersionCode = 140000L)), "h1", 1750.0, "a", at))
        assertNull(TodayTaps.habitValue(view(TileFixtures.state(readOnly = true)), "h1", 1750.0, "a", at))
    }

    @Test
    fun `the mode moves on from the mode the page showed, never from another`() {
        assertEquals(WatchAction.CycleMode("a", at, from = "work"), TodayTaps.mode(view(), "work", "a", at))
        assertNull(TodayTaps.mode(view(), "personal", "a", at))
        // A first tap still waiting: the page shows Perso, and the second tap moves on from it.
        val moved = view(pending = listOf(WatchAction.CycleMode("x", at, from = "work")))
        assertEquals(WatchAction.CycleMode("a", at, from = "personal"), TodayTaps.mode(moved, "personal", "a", at))
    }

    @Test
    fun `no mode tap on a read-only phone or from a mode this version doesn't know`() {
        assertNull(TodayTaps.mode(view(TileFixtures.state(readOnly = true)), "work", "a", at))
        assertNull(TodayTaps.mode(view(TileFixtures.state(mode = WatchModes(current = "custom"))), "custom", "a", at))
    }
}
