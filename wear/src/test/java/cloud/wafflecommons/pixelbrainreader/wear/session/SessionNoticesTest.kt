package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SessionNoticesTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    private fun at(local: String): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private val focus = WatchFocus(startedAt = at("2026-12-12T09:00"), minutes = 50)

    private val game = WatchGame(startedAt = at("2026-12-12T08:00"), title = "Hades")

    private val asked = game.copy(askedAt = at("2026-12-12T11:00"), answerBy = at("2026-12-12T12:00"))

    private fun state(focus: WatchFocus? = null, game: WatchGame? = null, phone: Long = BridgeVersions.V14_1) =
        WatchState(phoneVersionCode = phone, day = "2026-12-12", sessions = WatchSessions(focus = focus, game = game))

    private fun of(state: WatchState?, now: String, pending: List<WatchAction> = emptyList()) = SessionNotices.of(state, pending, at(now), zone)

    private val focusNotice = SessionNotice(
        kind = SessionKind.FOCUS,
        title = "Focus",
        text = "Ends at 09:50",
        startedAt = at("2026-12-12T09:00"),
        reference = at("2026-12-12T09:50"),
        countDown = true,
        endsAt = at("2026-12-12T09:50"),
        keepPlaying = false
    )

    private val gameNotice = SessionNotice(
        kind = SessionKind.GAME,
        title = "Hades",
        text = "Since 08:00",
        startedAt = at("2026-12-12T08:00"),
        reference = at("2026-12-12T08:00"),
        countDown = false,
        endsAt = null,
        keepPlaying = false
    )

    @Test
    fun `an older phone's sessions stay with its own notifications`() {
        assertEquals(emptyList<SessionNotice>(), of(state(focus = focus, phone = 140000L), "2026-12-12T09:30"))
        assertEquals(emptyList<SessionNotice>(), of(null, "2026-12-12T09:30"))
    }

    @Test
    fun `Focus counts down until its end`() {
        assertEquals(listOf(focusNotice), of(state(focus = focus), "2026-12-12T09:30"))
        assertEquals(emptyList<SessionNotice>(), of(state(focus = focus), "2026-12-12T09:50"))
    }

    @Test
    fun `a game counts up, and asks while Still playing waits for an answer`() {
        assertEquals(listOf(gameNotice), of(state(game = game), "2026-12-12T10:00"))
        assertEquals(
            listOf(gameNotice.copy(text = "Still playing? Answer by 12:00", endsAt = at("2026-12-12T12:00"), keepPlaying = true)),
            of(state(game = asked), "2026-12-12T11:30")
        )
        // Unanswered by its deadline: the phone ends the session.
        assertEquals(emptyList<SessionNotice>(), of(state(game = asked), "2026-12-12T12:00"))
    }

    @Test
    fun `a stop waiting in the outbox ends the session at once, one from before it began doesn't`() {
        val stop = WatchAction.StopFocus("s1", at("2026-12-12T09:20"), startedAt = focus.startedAt)
        assertEquals(emptyList<SessionNotice>(), of(state(focus = focus), "2026-12-12T09:30", listOf(stop)))
        val older = WatchAction.StopFocus("s0", at("2026-12-12T08:40"))
        assertEquals(listOf(focusNotice), of(state(focus = focus), "2026-12-12T09:30", listOf(older)))
        val stopGame = WatchAction.StopGame("s2", at("2026-12-12T10:00"), startedAt = game.startedAt)
        assertEquals(emptyList<SessionNotice>(), of(state(game = game), "2026-12-12T10:05", listOf(stopGame)))
    }

    @Test
    fun `a keep playing tapped since the question takes the question away`() {
        val keep = WatchAction.KeepPlaying("k1", at("2026-12-12T11:10"), startedAt = game.startedAt)
        assertEquals(listOf(gameNotice), of(state(game = asked), "2026-12-12T11:30", listOf(keep)))
        val before = WatchAction.KeepPlaying("k0", at("2026-12-12T10:00"), startedAt = game.startedAt)
        assertEquals(true, of(state(game = asked), "2026-12-12T11:30", listOf(before)).single().keepPlaying)
    }

    @Test
    fun `both running show side by side, and a blank title reads Game`() {
        assertEquals(listOf(focusNotice, gameNotice), of(state(focus = focus, game = game), "2026-12-12T09:30"))
        assertEquals("Game", of(state(game = game.copy(title = "")), "2026-12-12T10:00").single().title)
    }

    @Test
    fun `each button sends 14_0's kind for the start the watch showed`() {
        val start = at("2026-12-12T09:00")
        val tap = at("2026-12-12T09:20")
        assertEquals(WatchAction.StopFocus("a", tap, startedAt = start), SessionActions.of(SessionActions.STOP_FOCUS, start, "a", tap))
        assertEquals(WatchAction.StopGame("b", tap, startedAt = start), SessionActions.of(SessionActions.STOP_GAME, start, "b", tap))
        assertEquals(WatchAction.KeepPlaying("c", tap, startedAt = start), SessionActions.of(SessionActions.KEEP_PLAYING, start, "c", tap))
        assertEquals(null, SessionActions.of("something.else", start, "d", tap))
        assertEquals(null, SessionActions.of(SessionActions.STOP_FOCUS, 0L, "e", tap))
    }
}
