package cloud.wafflecommons.pixelbrainreader.wear.session

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionClockTest {

    @Test
    fun `a count-down shows any part of a second as a whole one, and 0_00 at the end exactly`() {
        assertEquals("25:00", SessionClock.countDown(endsAt = 1_500_000, now = 0))
        assertEquals("0:01", SessionClock.countDown(endsAt = 1_000, now = 1))
        assertEquals("0:00", SessionClock.countDown(endsAt = 1_000, now = 1_000))
        assertEquals("0:00", SessionClock.countDown(endsAt = 1_000, now = 5_000))
    }

    @Test
    fun `a count-up shows whole seconds, with the hours from an hour`() {
        assertEquals("0:00", SessionClock.countUp(startedAt = 1_000, now = 1_999))
        assertEquals("24:13", SessionClock.countUp(startedAt = 0, now = (24 * 60 + 13) * 1_000L))
        assertEquals("1:02:03", SessionClock.countUp(startedAt = 0, now = (3_723) * 1_000L))
        assertEquals("0:00", SessionClock.countUp(startedAt = 5_000, now = 0))
    }

    @Test
    fun `what TalkBack reads`() {
        assertEquals("24 minutes 13 seconds", SessionClock.spoken(24 * 60 + 13))
        assertEquals("1 hour 2 minutes", SessionClock.spoken(3_723))
        assertEquals("2 hours 0 minutes", SessionClock.spoken(7_200))
        assertEquals("1 second", SessionClock.spoken(1))
        assertEquals("0 seconds", SessionClock.spoken(0))
    }

    @Test
    fun `the seconds read agree with the text shown`() {
        assertEquals(1L, SessionClock.secondsLeft(endsAt = 1_000, now = 1))
        assertEquals(0L, SessionClock.secondsLeft(endsAt = 1_000, now = 2_000))
        assertEquals(1L, SessionClock.secondsSince(startedAt = 0, now = 1_999))
    }
}
