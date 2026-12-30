package cloud.wafflecommons.pixelbrainreader.data.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The rule Xbox and Steam share (15.1), on Steam's numbers: every game with its minutes, played or not. `XboxSessionsTest` holds the rest. */
class MinutesDiffTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val morning = "2026-12-29T05:00:00Z"
    private val night = "2026-12-29T22:40:00Z"

    private fun count(id: String, minutes: Long?, lastPlayed: String? = null) = PlayCount(id, minutes, lastPlayed)

    private fun sessions(before: List<PlayCount>, now: List<PlayCount>, from: String = morning, to: String = night) =
        MinutesDiff.sessions(GameConsole.STEAM, from, to, before, now, zone)

    @Test
    fun `the minutes added end when Steam says the game was closed`() {
        val session = sessions(listOf(count("1001", 1100, "2026-12-20T20:00:00Z")), listOf(count("1001", 1145, "2026-12-29T20:45:00Z"))).single()
        assertEquals("2026-12-29", session.date)
        assertEquals("21:00", session.start)
        assertEquals(45, session.minutes)
        assertEquals(GameSessionRecord.SOURCE_STEAM, session.source)
        assertEquals("steam:1001:$morning", session.id)
        assertTrue(session.measured)
        assertNull(session.page)
    }

    @Test
    fun `a game opened for the first time counts whole, one that came with older hours doesn't`() {
        // Listed since it was bought, at 0: Steam's own case.
        assertEquals(30, sessions(listOf(count("1002", 0)), listOf(count("1002", 30, "2026-12-29T20:00:00Z"))).single().minutes)
        // Bought and played between the two syncs.
        assertEquals(30, sessions(emptyList(), listOf(count("1003", 30, "2026-12-29T20:00:00Z"))).single().minutes)
        // Back in the library with the hours of a year ago.
        assertTrue(sessions(emptyList(), listOf(count("1004", 3000, "2026-12-29T20:00:00Z"))).isEmpty())
        assertTrue(sessions(emptyList(), listOf(count("1004", 30, "2025-12-29T20:00:00Z"))).isEmpty())
    }

    @Test
    fun `nothing played, a count that went down and a game never opened give no session`() {
        val before = listOf(count("1001", 1100, "2026-12-20T20:00:00Z"), count("1002", 60, "2026-12-20T20:00:00Z"), count("1003", 0))
        assertTrue(sessions(before, listOf(count("1001", 1100, "2026-12-29T20:00:00Z"), count("1002", 50, "2026-12-29T20:00:00Z"), count("1003", 0))).isEmpty())
    }

    @Test
    fun `play past midnight goes to the day it started, and days without a sync give no hour`() {
        val late = sessions(
            listOf(count("1001", 1000)), listOf(count("1001", 1090, "2026-12-29T23:30:00Z")), from = night, to = "2026-12-30T05:00:00Z"
        ).single()
        assertEquals("2026-12-29", late.date)
        assertEquals("23:00", late.start)
        // Three days without a sync: Steam doesn't say on which one it was played.
        val undated = sessions(listOf(count("1001", 1000)), listOf(count("1001", 1300, "2026-12-29T20:00:00Z")), from = "2026-12-26T22:40:00Z").single()
        assertNull(undated.start)
        assertEquals("2026-12-26T22:40:00Z", undated.since)
        assertEquals(300, undated.minutes)
    }

    @Test
    fun `a sync time that doesn't read is a baseline`() {
        assertTrue(sessions(listOf(count("1001", 1)), listOf(count("1001", 60, night)), from = "").isEmpty())
        assertTrue(sessions(listOf(count("1001", 1)), listOf(count("1001", 60, night)), to = "soon").isEmpty())
    }
}
