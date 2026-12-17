package cloud.wafflecommons.pixelbrainreader.wear.session

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionActionsTest {

    private val start = 1_000_000L
    private val at = 2_000_000L

    @Test
    fun `each button is 14_0's kind, naming the session by the start the watch showed`() {
        assertEquals(WatchAction.StopFocus("id", at, startedAt = start), SessionActions.of(SessionActions.STOP_FOCUS, start, "id", at))
        assertEquals(WatchAction.StopGame("id", at, startedAt = start), SessionActions.of(SessionActions.STOP_GAME, start, "id", at))
        assertEquals(WatchAction.KeepPlaying("id", at, startedAt = start), SessionActions.of(SessionActions.KEEP_PLAYING, start, "id", at))
        assertNull(SessionActions.of("other", start, "id", at))
        assertNull(SessionActions.of(SessionActions.STOP_FOCUS, 0L, "id", at))
    }

    @Test
    fun `a second tap while the first waits is not sent again`() {
        // 14.1 review: the phone would refuse the second stop, and every tile would say so for an hour.
        val stop = WatchAction.StopGame("b", at, startedAt = start)
        assertTrue(SessionActions.alreadyWaiting(stop, listOf(WatchAction.StopGame("a", at - 1, startedAt = start))))
        assertFalse(SessionActions.alreadyWaiting(stop, listOf(WatchAction.StopGame("a", at - 1, startedAt = start - 1))))
        assertFalse(SessionActions.alreadyWaiting(stop, emptyList()))

        val stopFocus = WatchAction.StopFocus("b", at, startedAt = start)
        assertTrue(SessionActions.alreadyWaiting(stopFocus, listOf(WatchAction.StopFocus("a", at - 1, startedAt = start))))
        assertFalse(SessionActions.alreadyWaiting(stopFocus, listOf(WatchAction.StopGame("a", at - 1, startedAt = start))))

        val keep = WatchAction.KeepPlaying("b", at, startedAt = start)
        assertTrue(SessionActions.alreadyWaiting(keep, listOf(WatchAction.KeepPlaying("a", at - 1, startedAt = start))))
        assertTrue(SessionActions.alreadyWaiting(keep, listOf(WatchAction.StopGame("a", at - 1, startedAt = start))))
        assertFalse(SessionActions.alreadyWaiting(keep, listOf(WatchAction.KeepPlaying("a", at - 1, startedAt = start - 1))))
    }
}
