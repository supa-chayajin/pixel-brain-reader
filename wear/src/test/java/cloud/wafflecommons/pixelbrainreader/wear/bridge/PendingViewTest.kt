package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingViewTest {

    private val state = TileFixtures.state()
    private val at = TileFixtures.at(10, 0)

    @Test
    fun `nothing waiting is the phone's state as it came`() {
        val view = PendingView.of(state, emptyList())

        assertEquals(state, view.state)
        assertEquals(PendingView.Waiting(), view.waiting)
    }

    @Test
    fun `a tick moves the task from open to done, marked`() {
        val view = PendingView.of(state, listOf(WatchAction.ToggleTask("a", at, taskId = "t1", done = true)))

        assertEquals(2, view.state.tasks.done)
        assertEquals(1, view.state.tasks.open)
        assertTrue(view.state.tasks.items.first { it.id == "t1" }.done)
        assertTrue(view.waiting.tasks)
        assertEquals(1, view.waiting.count)
    }

    @Test
    fun `an untick moves it back, and a tick the task already has changes nothing`() {
        val untick = PendingView.of(state, listOf(WatchAction.ToggleTask("a", at, taskId = "t3", done = false)))
        assertEquals(0, untick.state.tasks.done)
        assertEquals(3, untick.state.tasks.open)

        val again = PendingView.of(state, listOf(WatchAction.ToggleTask("a", at, taskId = "t3", done = true)))
        assertEquals(state.tasks, again.state.tasks)
    }

    @Test
    fun `a tap on a task gone changes nothing but the count`() {
        val view = PendingView.of(state, listOf(WatchAction.ToggleTask("a", at, taskId = "gone", done = true)))

        assertEquals(state.tasks, view.state.tasks)
        assertEquals(1, view.waiting.count)
    }

    @Test
    fun `a habit's number is done once it reaches the target, as the phone counts it`() {
        val below = PendingView.of(state, listOf(WatchAction.SetHabitValue("a", at, habitId = "h1", value = 1750.0)))
        assertFalse(below.state.habits.items.first { it.id == "h1" }.done)
        assertEquals(1750.0, below.state.habits.items.first { it.id == "h1" }.value, 0.0)
        assertEquals(1, below.state.habits.done)
        assertTrue(below.waiting.habits)

        val reached = PendingView.of(state, listOf(WatchAction.SetHabitValue("a", at, habitId = "h1", value = 2000.0)))
        assertTrue(reached.state.habits.items.first { it.id == "h1" }.done)
        assertEquals(2, reached.state.habits.done)
    }

    @Test
    fun `a habit ticked off counts down`() {
        val view = PendingView.of(state, listOf(WatchAction.ToggleHabit("a", at, habitId = "h2", done = false)))

        assertEquals(0, view.state.habits.done)
        assertTrue(view.waiting.habits)
    }

    @Test
    fun `each mode tap moves to the next mode, its end then unknown`() {
        val one = PendingView.of(state.copy(mode = state.mode.copy(until = at + 1)), listOf(WatchAction.CycleMode("a", at, from = "work")))
        assertEquals("personal", one.state.mode.current)
        assertNull(one.state.mode.until)
        assertTrue(one.waiting.mode)

        val two = PendingView.of(state, listOf(WatchAction.CycleMode("a", at, from = "work"), WatchAction.CycleMode("b", at, from = null)))
        assertEquals("off", two.state.mode.current)
    }

    @Test
    fun `a Focus start runs from its tap, unless one already runs`() {
        val view = PendingView.of(state, listOf(WatchAction.StartFocus("a", at, minutes = 25)))
        assertEquals(WatchFocus(at, 25), view.state.sessions.focus)
        assertTrue(view.waiting.focus)

        val running = state.copy(sessions = state.sessions.copy(focus = WatchFocus(at - 60_000, 50)))
        val kept = PendingView.of(running, listOf(WatchAction.StartFocus("a", at, minutes = 25)))
        assertEquals(WatchFocus(at - 60_000, 50), kept.state.sessions.focus)
    }

    @Test
    fun `a start over a session already over by time runs from its tap`() {
        val focusOver = state.copy(sessions = state.sessions.copy(focus = WatchFocus(at - 26 * 60_000L, 25)))
        assertEquals(WatchFocus(at, 25), PendingView.of(focusOver, listOf(WatchAction.StartFocus("a", at, 25))).state.sessions.focus)

        val unanswered = WatchGame(at - 4 * 3_600_000L, "Hades", askedAt = at - 61 * 60_000L, answerBy = at - 60_000L)
        val gameOver = state.copy(sessions = state.sessions.copy(game = unanswered))
        assertEquals(WatchGame(at, "Hades"), PendingView.of(gameOver, listOf(WatchAction.StartGame("a", at))).state.sessions.game)
    }

    @Test
    fun `a start then its stop leaves nothing running, both waiting`() {
        val view = PendingView.of(state, listOf(WatchAction.StartFocus("a", at, 25), WatchAction.StopFocus("b", at + 1, startId = "a")))

        assertNull(view.state.sessions.focus)
        assertEquals(2, view.waiting.count)
    }

    @Test
    fun `a game starts at its tap with the game the phone offered, and stops`() {
        val started = PendingView.of(state, listOf(WatchAction.StartGame("a", at, page = "k1")))
        assertEquals(WatchGame(at, "Hades"), started.state.sessions.game)
        assertTrue(started.waiting.game)

        val stopped = PendingView.of(state, listOf(WatchAction.StartGame("a", at), WatchAction.StopGame("b", at + 1, startId = "a")))
        assertNull(stopped.state.sessions.game)
    }

    @Test
    fun `Keep playing takes the question away`() {
        val asked = state.copy(sessions = state.sessions.copy(game = WatchGame(at - 3 * 3_600_000, "Hades", askedAt = at - 600_000, answerBy = at + 3_000_000)))
        val view = PendingView.of(asked, listOf(WatchAction.KeepPlaying("a", at, startedAt = at - 3 * 3_600_000)))

        assertEquals(WatchGame(at - 3 * 3_600_000, "Hades"), view.state.sessions.game)
        assertTrue(view.waiting.game)
    }

    @Test
    fun `a check-in waiting counts but changes nothing a tile draws`() {
        val view = PendingView.of(state, listOf(WatchAction.LogMood("a", at, score = 4), WatchAction.MoodDetails("b", at, checkIn = "a")))

        assertEquals(state, view.state)
        assertEquals(PendingView.Waiting(count = 2), view.waiting)
    }
}
