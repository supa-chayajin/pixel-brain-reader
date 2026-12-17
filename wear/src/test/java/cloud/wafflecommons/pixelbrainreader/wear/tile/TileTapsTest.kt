package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TileTapsTest {

    private val at = TileFixtures.at(10, 0)
    private val started = TileFixtures.at(9, 40)

    private fun action(tap: Tap, state: WatchState, pending: List<WatchAction> = emptyList()): WatchAction? =
        TileTaps.action(tap, PendingView.of(state, pending), pending, "id", at)

    @Test
    fun `every tap comes back from its id`() {
        val taps = listOf(
            Tap.TickTask("t1"), Tap.TickTask("a|b"), Tap.CycleMode("work"), Tap.StartFocus(25), Tap.PlayAgain("k1"),
            Tap.PlayAgain(""), Tap.StopFocus(started), Tap.StopGame(started), Tap.KeepPlaying(started)
        )
        taps.forEach { assertEquals(it, TileTaps.parse(TileTaps.id(it, "n1"))) }
    }

    @Test
    fun `an id no tile drew is no tap`() {
        listOf(null, "", "n1", "n1|t", "|t|t1", "n1|t|", "n1|m|", "n1|x|1", "n1|f|0", "n1|f|ten", "n1|sf|soon", "today_tasks_n1")
            .forEach { assertNull(it, TileTaps.parse(it)) }
    }

    @Test
    fun `the next task's tick, only while it's open`() {
        assertEquals(WatchAction.ToggleTask("id", at, taskId = "t1", done = true), action(Tap.TickTask("t1"), TileFixtures.state()))
        assertNull(action(Tap.TickTask("t3"), TileFixtures.state()))
        assertNull(action(Tap.TickTask("gone"), TileFixtures.state()))
        // Answered twice: the tick already waiting shows the task done, so the second does nothing.
        val waiting = listOf(WatchAction.ToggleTask("a", at - 1, taskId = "t1", done = true))
        assertNull(action(Tap.TickTask("t1"), TileFixtures.state(), waiting))
    }

    @Test
    fun `a mode tap names the mode it showed, and does nothing once the mode moved`() {
        assertEquals(WatchAction.CycleMode("id", at, from = "work"), action(Tap.CycleMode("work"), TileFixtures.state()))
        val moved = listOf(WatchAction.CycleMode("a", at - 1, from = "work"))
        assertNull(action(Tap.CycleMode("work"), TileFixtures.state(), moved))
        assertEquals(WatchAction.CycleMode("id", at, from = "personal"), action(Tap.CycleMode("personal"), TileFixtures.state(), moved))
    }

    @Test
    fun `a Focus start only while none runs and the mode offers Focus`() {
        assertEquals(WatchAction.StartFocus("id", at, 25), action(Tap.StartFocus(25), TileFixtures.state()))
        val running = TileFixtures.state(sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 50)))
        assertNull(action(Tap.StartFocus(25), running))
        assertNull(action(Tap.StartFocus(25), TileFixtures.state(sessions = TileFixtures.sessions.copy(focusOffered = false))))
    }

    @Test
    fun `a start acts once the session shown is over by time, as the looks show Start then`() {
        // 14.1 review: a Focus past its end, a game past an unanswered "Still playing?", before the phone's next state.
        val focusOver = TileFixtures.state(sessions = TileFixtures.sessions.copy(focus = WatchFocus(at - 26 * 60_000L, 25)))
        assertEquals(WatchAction.StartFocus("id", at, 25), action(Tap.StartFocus(25), focusOver))

        val unanswered = WatchGame(at - 4 * 3_600_000L, "Hades", askedAt = at - 61 * 60_000L, answerBy = at - 60_000L)
        val gameOver = TileFixtures.state(sessions = TileFixtures.sessions.copy(game = unanswered))
        assertEquals(WatchAction.StartGame("id", at, page = "k1"), action(Tap.PlayAgain("k1"), gameOver))

        val stillAsking = unanswered.copy(answerBy = at + 60_000L)
        assertNull(action(Tap.PlayAgain("k1"), TileFixtures.state(sessions = TileFixtures.sessions.copy(game = stillAsking))))
    }

    @Test
    fun `Play again sends the game's key, none when the phone sent none, nothing while a game runs`() {
        assertEquals(WatchAction.StartGame("id", at, page = "k1"), action(Tap.PlayAgain("k1"), TileFixtures.state()))
        assertEquals(WatchAction.StartGame("id", at, page = null), action(Tap.PlayAgain(""), TileFixtures.state()))
        val playing = TileFixtures.state(sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades")))
        assertNull(action(Tap.PlayAgain("k1"), playing))
        assertNull(action(Tap.PlayAgain("k1"), TileFixtures.state(sessions = TileFixtures.sessions.copy(nextGame = null))))
    }

    @Test
    fun `a stop names the session shown, by its start still waiting when there is one`() {
        val focus = TileFixtures.state(sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 50)))
        assertEquals(WatchAction.StopFocus("id", at, startedAt = started), action(Tap.StopFocus(started), focus))
        assertNull(action(Tap.StopFocus(started + 1), focus))

        val start = WatchAction.StartFocus("s", started, 25)
        assertEquals(WatchAction.StopFocus("id", at, startedAt = null, startId = "s"), action(Tap.StopFocus(started), TileFixtures.state(), listOf(start)))

        val game = TileFixtures.state(sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades")))
        assertEquals(WatchAction.StopGame("id", at, startedAt = started), action(Tap.StopGame(started), game))
        val gameStart = WatchAction.StartGame("g", started, page = "k1")
        assertEquals(WatchAction.StopGame("id", at, startId = "g"), action(Tap.StopGame(started), TileFixtures.state(), listOf(gameStart)))
    }

    @Test
    fun `Keep playing only while the question asks`() {
        val asked = TileFixtures.state(sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades", askedAt = at - 60_000, answerBy = at + 3_000_000)))
        assertEquals(WatchAction.KeepPlaying("id", at, startedAt = started), action(Tap.KeepPlaying(started), asked))
        val playing = TileFixtures.state(sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades")))
        assertNull(action(Tap.KeepPlaying(started), playing))
        // Answered already: the waiting answer took the question away.
        assertNull(action(Tap.KeepPlaying(started), asked, listOf(WatchAction.KeepPlaying("a", at - 1, startedAt = started))))
    }

    @Test
    fun `nothing acts on a read-only phone`() {
        val readOnly = TileFixtures.state(readOnly = true)
        listOf(Tap.TickTask("t1"), Tap.CycleMode("work"), Tap.StartFocus(25), Tap.PlayAgain("k1"))
            .forEach { assertNull(it.toString(), action(it, readOnly)) }
    }
}
