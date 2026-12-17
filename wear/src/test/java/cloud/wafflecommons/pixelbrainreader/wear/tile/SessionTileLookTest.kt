package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SessionTileLookTest {

    private val at = TileFixtures.at(10, 0)
    private val started = TileFixtures.at(9, 40)

    private fun look(sessions: WatchSessions, pending: List<WatchAction> = emptyList(), readOnly: Boolean = false, now: Long = at) =
        SessionTileLook.of(TileFixtures.glance(TileFixtures.state(sessions = sessions, readOnly = readOnly), pending, now = Instant.ofEpochMilli(now)))

    @Test
    fun `idle, Focus's three lengths with the phone's default lit, and the game to play again`() {
        val content = look(TileFixtures.sessions).content

        assertEquals(
            SessionTileLook.Idle(
                focus = listOf(
                    SessionTileLook.FocusChoice(25, false, Tap.StartFocus(25)),
                    SessionTileLook.FocusChoice(50, true, Tap.StartFocus(50)),
                    SessionTileLook.FocusChoice(90, false, Tap.StartFocus(90))
                ),
                game = SessionTileLook.Game("Hades", Tap.PlayAgain("k1")),
                readOnly = false
            ),
            content
        )
    }

    @Test
    fun `Focus hidden in the mode leaves the game alone, and nothing to start says so`() {
        val hidden = look(TileFixtures.sessions.copy(focusOffered = false)).content as SessionTileLook.Idle
        assertEquals(emptyList<SessionTileLook.FocusChoice>(), hidden.focus)
        assertEquals("Hades", hidden.game?.title)

        assertEquals(SessionTileLook.Nothing, look(WatchSessions(focusOffered = false)).content)
    }

    @Test
    fun `Focus counts down to its end, with Stop, and is gone once over`() {
        val sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 25))
        assertEquals(SessionTileLook.Focus(started + 25 * 60_000, "10:05", marked = false, stop = Tap.StopFocus(started)), look(sessions).content)

        assertTrue(look(sessions, now = started + 25 * 60_000).content is SessionTileLook.Idle)
    }

    @Test
    fun `a game counts up from its start, with Stop`() {
        val sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades"))

        assertEquals(SessionTileLook.Playing("Hades", started, "09:40", marked = false, stop = Tap.StopGame(started)), look(sessions).content)
    }

    @Test
    fun `Still playing asks with Keep playing and Stop, until its deadline ends the session`() {
        val answerBy = TileFixtures.at(10, 50)
        val sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades", askedAt = at - 60_000, answerBy = answerBy))
        assertEquals(
            SessionTileLook.Asked("Hades", started, "09:40", "10:50", marked = false, keep = Tap.KeepPlaying(started), stop = Tap.StopGame(started)),
            look(sessions).content
        )

        assertTrue(look(sessions, now = answerBy).content is SessionTileLook.Idle)
    }

    @Test
    fun `a start waiting for the phone runs at once, marked`() {
        val content = look(TileFixtures.sessions, listOf(WatchAction.StartFocus("a", at, 25))).content

        assertEquals(SessionTileLook.Focus(at + 25 * 60_000, "10:25", marked = true, stop = Tap.StopFocus(at)), content)
    }

    @Test
    fun `Focus first when both run`() {
        val sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 50), game = WatchGame(started, "Hades"))

        assertTrue(look(sessions).content is SessionTileLook.Focus)
    }

    @Test
    fun `a read-only phone shows what runs and what could start, and offers no tap`() {
        val idle = look(TileFixtures.sessions, readOnly = true).content as SessionTileLook.Idle
        assertTrue(idle.readOnly)
        assertTrue(idle.focus.all { it.tap == null })
        assertEquals(null, idle.game?.tap)

        val playing = look(TileFixtures.sessions.copy(game = WatchGame(started, "Hades")), readOnly = true).content as SessionTileLook.Playing
        assertEquals(null, playing.stop)
    }

    @Test
    fun `before any state, and a session that runs past midnight`() {
        assertEquals(SessionTileLook.Waiting, SessionTileLook.of(TileFixtures.glance(null)).content)

        val lastNight = TileFixtures.state(day = "2026-12-16", sessions = TileFixtures.sessions.copy(game = WatchGame(TileFixtures.at(23, 30, day = 16), "Hades")))
        assertTrue(SessionTileLook.of(TileFixtures.glance(lastNight)).content is SessionTileLook.Playing)
    }

    @Test
    fun `the look changes by itself at Focus's end and at the question's deadline`() {
        val answerBy = TileFixtures.at(10, 50)
        val sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 50), game = WatchGame(started, "Hades", askedAt = at, answerBy = answerBy))
        val glance = TileFixtures.glance(TileFixtures.state(sessions = sessions))

        assertEquals(listOf(Instant.ofEpochMilli(started + 50 * 60_000), Instant.ofEpochMilli(answerBy)), SessionTileLook.changesAfter(glance))
        val over = TileFixtures.glance(TileFixtures.state(sessions = sessions), now = Instant.ofEpochMilli(answerBy))
        assertEquals(emptyList<Instant>(), SessionTileLook.changesAfter(over))
    }
}
