package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchQuadrant
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodVocabulary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class MoodTileLookTest {

    private val today = LocalDate.of(2026, 12, 12)

    private fun state(last: WatchCheckIn?, day: String = "2026-12-12", readOnly: Boolean = false) = WatchState(
        day = day,
        readOnly = readOnly,
        mood = WatchMood(
            faces = listOf("1", "2", "3", "4", "5"),
            words = listOf("Awful", "Bad", "Okay", "Good", "Great"),
            meter = listOf(WatchQuadrant("calm", "Calm")),
            today = WatchMoodToday(count = if (last == null) 0 else 2, last = last)
        )
    )

    @Test
    fun `the classic faces, tappable, and no line before any state`() {
        val look = MoodTileLook.of(null, today)

        assertEquals(MoodVocabulary.CLASSIC_FACES, look.faces.map { it.face })
        assertEquals("4 out of 5", look.faces[3].description)
        assertTrue(look.tappable)
        assertEquals(emptyList<String>(), look.bottom)
        assertNull(look.bottomDescription)
    }

    @Test
    fun `today's last check-in, with its quadrant`() {
        val look = MoodTileLook.of(state(WatchCheckIn(time = "14:20", score = 3, face = "3", quadrant = "calm")), today)

        assertEquals(listOf("1", "2", "3", "4", "5"), look.faces.map { it.face })
        assertEquals("Good, 4 out of 5", look.faces[3].description)
        assertEquals(listOf("Last 3 14:20", "Calm"), look.bottom)
        assertEquals("Last check-in at 14:20: Okay, Calm", look.bottomDescription)
    }

    @Test
    fun `a check-in without a quadrant or a face reads with the device's face`() {
        val look = MoodTileLook.of(state(WatchCheckIn(time = "09:05", score = 5)), today)

        assertEquals(listOf("Last 5 09:05"), look.bottom)
        assertEquals("Last check-in at 09:05: Great", look.bottomDescription)
    }

    @Test
    fun `a check-in of another day isn't today's last`() {
        val look = MoodTileLook.of(state(WatchCheckIn(time = "23:50", score = 2), day = "2026-12-11"), today)

        assertEquals(emptyList<String>(), look.bottom)
    }

    @Test
    fun `a read-only phone shows the faces and offers nothing`() {
        val look = MoodTileLook.of(state(WatchCheckIn(time = "14:20", score = 3), readOnly = true), today)

        assertFalse(look.tappable)
        assertEquals(5, look.faces.size)
        assertEquals(listOf("Read-only", "phone"), look.bottom)
        assertEquals("The phone is read-only: check in there", look.bottomDescription)
    }

    @Test
    fun `a check-in logged here and still on its way is today's last, marked, its details' quadrant read`() {
        val zone = ZoneId.of("Europe/Paris")
        val at = LocalDateTime.of(2026, 12, 12, 21, 5).atZone(zone).toInstant().toEpochMilli()
        val mine = WatchAction.LogMood(id = "m1", at = at, score = 4)
        val details = WatchAction.MoodDetails(id = "d1", at = at + 30_000, checkIn = "m1", energy = "low", score = 4)

        val look = MoodTileLook.of(state(WatchCheckIn(time = "14:20", score = 3)), today, listOf(mine, details), zone = zone)

        assertEquals(listOf("Last 4 21:05", "Calm"), look.bottom)
        assertEquals("Last check-in at 21:05: Good, Calm, waiting for the phone", look.bottomDescription)
        assertEquals(true, look.waiting)
        // One of yesterday waits too, but today's last is the phone's.
        val yesterday = mine.copy(at = at - 24 * 60 * 60_000L)
        assertEquals(listOf("Last 3 14:20"), MoodTileLook.of(state(WatchCheckIn(time = "14:20", score = 3)), today, listOf(yesterday), zone = zone).bottom)
    }

    @Test
    fun `the glance's last line takes the pill's place, quieter`() {
        val look = MoodTileLook.of(state(WatchCheckIn(time = "14:20", score = 3)), today, line = "Phone away · 14:20 · 2 waiting")

        assertEquals(listOf("Phone away · 14:20", "2 waiting"), look.bottom)
        assertEquals(false, look.highlighted)
        assertEquals(true, look.tappable)
    }
}
