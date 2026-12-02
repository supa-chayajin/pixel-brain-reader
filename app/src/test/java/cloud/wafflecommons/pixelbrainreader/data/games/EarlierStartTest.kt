package cloud.wafflecommons.pixelbrainreader.data.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** "Started earlier" on the session's notification (13.6, GV5): the window, the looks, the floor. */
class EarlierStartTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val minute = 60_000L

    /** Saturday 14 November 2026, 21:00. */
    private val tap = ZonedDateTime.of(2026, 11, 14, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val session = RunningGame(tap, "30_Areas/Games/Ring/Ring.md")

    private fun record(date: String, start: String?, minutes: Int, since: String? = null) =
        GameSessionRecord("id-$date-$start", date, start, minutes, GameSessionRecord.SOURCE_MANUAL, page = "30_Areas/Games/Tin/Tin.md", since = since)

    @Test
    fun `the offer stands from the tap for 15 minutes`() {
        assertTrue(EarlierStart.offered(session, tap, tap))
        assertTrue(EarlierStart.offered(session, tap, tap + 15 * minute - 1))
        assertFalse(EarlierStart.offered(session, tap, tap + 15 * minute))
        assertFalse(EarlierStart.offered(session, tap, tap - 1))
        assertFalse(EarlierStart.offered(session, null, tap))
        // A start a choice moved back still offers; one further back, or after the tap, doesn't.
        assertTrue(EarlierStart.offered(session.copy(startMillis = tap - 30 * minute), tap, tap + minute))
        assertFalse(EarlierStart.offered(session.copy(startMillis = tap - 31 * minute), tap, tap + minute))
        assertFalse(EarlierStart.offered(session.copy(startMillis = tap + minute), tap, tap + 2 * minute))
    }

    @Test
    fun `the actions follow the offer`() {
        assertEquals(EarlierActions.OFFER, EarlierStart.actionsAt(session, tap, tap + minute))
        assertEquals(EarlierActions.NONE, EarlierStart.actionsAt(session, tap, tap + 15 * minute))
        assertEquals(EarlierActions.NONE, EarlierStart.actionsAt(session, null, tap))
    }

    @Test
    fun `the next look comes at the window's end while it is open`() {
        val ask = tap + 3 * 3_600_000L
        assertEquals(tap + 15 * minute, EarlierStart.nextLook(ask, tap, tap))
        assertEquals(tap + 15 * minute, EarlierStart.nextLook(ask, tap, tap + 14 * minute))
        assertEquals(ask, EarlierStart.nextLook(ask, tap, tap + 15 * minute))
        assertEquals(ask, EarlierStart.nextLook(ask, null, tap))
        // A look due before the window's end comes first.
        assertEquals(tap + 5 * minute, EarlierStart.nextLook(tap + 5 * minute, tap, tap))
    }

    @Test
    fun `a choice counts back from the tap, never before the floor`() {
        assertEquals(tap - 20 * minute, EarlierStart.newStart(tap, 20, null))
        assertEquals(tap - 20 * minute, EarlierStart.newStart(tap, 20, tap - 25 * minute))
        assertEquals(tap - 10 * minute, EarlierStart.newStart(tap, 30, tap - 10 * minute))
        assertEquals(listOf(10, 20, 30), EarlierStart.CHOICES)
    }

    @Test
    fun `the floor is the latest end of the dated play before the tap`() {
        assertNull(EarlierStart.floor(emptyList(), tap, zone))
        // 20:00 for 40 minutes ends at 20:40; yesterday's evening ended before.
        assertEquals(tap - 20 * minute, EarlierStart.floor(listOf(record("2026-11-14", "20:00", 40), record("2026-11-13", "22:00", 120)), tap, zone))
        // One running across the tap is clamped to it.
        assertEquals(tap, EarlierStart.floor(listOf(record("2026-11-14", "20:30", 60)), tap, zone))
    }

    @Test
    fun `undated, start-less, later and unreadable records make no floor`() {
        val skipped = listOf(
            record("2026-11-14", "20:30", 20, since = "2026-11-01"),
            record("2026-11-14", null, 20),
            record("2026-11-14", "21:00", 20),
            record("2026-11-14", "21:30", 20),
            record("someday", "20:00", 20),
            record("2026-11-14", "8pm", 20)
        )
        assertNull(EarlierStart.floor(skipped, tap, zone))
    }

    @Test
    fun `yesterday's evening counts for a tap after midnight`() {
        val afterMidnight = ZonedDateTime.of(2026, 11, 15, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        // 23:30 for 30 minutes: until midnight.
        assertEquals(afterMidnight - 10 * minute, EarlierStart.floor(listOf(record("2026-11-14", "23:30", 30)), afterMidnight, zone))
        // 23:30 for 3 hours: across the tap, clamped to it.
        assertEquals(afterMidnight, EarlierStart.floor(listOf(record("2026-11-14", "23:30", 180)), afterMidnight, zone))
    }
}
