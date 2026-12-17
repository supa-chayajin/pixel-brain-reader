package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import cloud.wafflecommons.pixelbrainreader.wear.tile.SessionTileLook
import cloud.wafflecommons.pixelbrainreader.wear.tile.Tap
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SessionLookTest {

    private val at = TileFixtures.at(10, 0)
    private val started = TileFixtures.at(9, 40)

    private fun look(sessions: WatchSessions, pending: List<WatchAction> = emptyList(), readOnly: Boolean = false, now: Long = at, day: String = TileFixtures.DAY) =
        SessionLook.of(TileFixtures.glance(TileFixtures.state(day = day, sessions = sessions, readOnly = readOnly), pending, now = Instant.ofEpochMilli(now)))

    @Test
    fun `before any state, it waits for the phone`() {
        assertEquals(SessionLook(emptyList(), null, TileGlance.WAITING_FOR_PHONE, null), SessionLook.of(TileFixtures.glance(null)))
    }

    @Test
    fun `with nothing running, the tile's own choices`() {
        val look = look(TileFixtures.sessions)

        assertEquals(emptyList<SessionLook.Running>(), look.running)
        assertEquals(
            SessionLook.Start(
                focus = listOf(
                    SessionTileLook.FocusChoice(25, false, Tap.StartFocus(25)),
                    SessionTileLook.FocusChoice(50, true, Tap.StartFocus(50)),
                    SessionTileLook.FocusChoice(90, false, Tap.StartFocus(90))
                ),
                game = SessionTileLook.Game("Hades", Tap.PlayAgain("k1"))
            ),
            look.start
        )
        assertNull(look.notice)
    }

    @Test
    fun `nothing to start in this mode says so`() {
        val look = look(WatchSessions(focusOffered = false))

        assertNull(look.start)
        assertEquals(SessionLook.NOTHING, look.notice)
    }

    @Test
    fun `Focus and a game both running, Focus first, each with Stop`() {
        val sessions = TileFixtures.sessions.copy(focus = WatchFocus(started, 50), game = WatchGame(started - 600_000, "Hades"))
        val look = look(sessions)

        assertEquals(
            listOf(
                SessionLook.Focus(started, started + 50 * 60_000, "10:30", marked = false, stop = Tap.StopFocus(started)),
                SessionLook.Game("Hades", started - 600_000, "09:30", answerBy = null, marked = false, stop = Tap.StopGame(started - 600_000), keep = null)
            ),
            look.running
        )
        assertNull(look.start)
    }

    @Test
    fun `Still playing asks with Keep playing until its deadline, which ends the session`() {
        val answerBy = TileFixtures.at(10, 50)
        val sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades", askedAt = at - 60_000, answerBy = answerBy))

        val game = look(sessions).running.single() as SessionLook.Game
        assertEquals("10:50", game.answerBy)
        assertEquals(Tap.KeepPlaying(started), game.keep)

        assertTrue(look(sessions, now = answerBy).running.isEmpty())
    }

    @Test
    fun `a session runs past midnight, so yesterday's state still shows it`() {
        val sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades"))

        assertEquals(1, look(sessions, day = "2026-12-16").running.size)
    }

    @Test
    fun `a start waiting for the phone runs at once, marked`() {
        val focus = look(TileFixtures.sessions, listOf(WatchAction.StartFocus("a", at, 25))).running.single() as SessionLook.Focus

        assertTrue(focus.marked)
        assertEquals(at + 25 * 60_000, focus.endsAt)
    }

    @Test
    fun `a read-only phone shows the sessions and offers nothing`() {
        val sessions = TileFixtures.sessions.copy(game = WatchGame(started, "Hades", askedAt = at - 60_000, answerBy = TileFixtures.at(10, 50)))
        val look = look(sessions, readOnly = true)

        val game = look.running.single() as SessionLook.Game
        assertNull(game.stop)
        assertNull(game.keep)
        assertEquals(TileGlance.READ_ONLY, look.notice)
    }
}
