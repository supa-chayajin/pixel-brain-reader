package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class TileGlanceTest {

    private val now = TileFixtures.now.toEpochMilli()

    private fun tick(id: String, at: Long) = WatchAction.ToggleTask(id, at, taskId = "t1", done = true)

    @Test
    fun `no away line while the phone is near and nothing waited long`() {
        val glance = TileFixtures.glance(TileFixtures.state(), listOf(tick("a", now - 10_000)), reachable = true)

        assertNull(glance.away)
        assertEquals(Instant.ofEpochMilli(now - 10_000 + TileGlance.AWAY_AFTER_MS + 1), glance.awayChange())
    }

    @Test
    fun `the phone out of reach, with when it last sent its state`() {
        assertEquals("Phone away · 09:55", TileFixtures.glance(TileFixtures.state(), reachable = false).away)
        assertEquals("Phone away", TileFixtures.glance(null, reachable = false).away)
        assertNull(TileFixtures.glance(TileFixtures.state(), reachable = null).away)
    }

    @Test
    fun `a tap waiting over a minute says the phone is away, whatever the link last saw`() {
        val glance = TileFixtures.glance(TileFixtures.state(), listOf(tick("a", now - 61_000), tick("b", now - 5_000)), reachable = true)

        assertEquals("Phone away · 09:55 · 2 waiting", glance.away)
        assertNull(glance.awayChange())
    }

    @Test
    fun `in a narrow slot the waiting count takes a line of its own`() {
        assertEquals("Phone away · 09:55\n2 waiting", TileGlance.stacked("Phone away · 09:55 · 2 waiting"))
        assertEquals("Phone away · 09:55", TileGlance.stacked("Phone away · 09:55"))
        assertEquals("Phone away\n1 waiting", TileGlance.stacked("Phone away · 1 waiting"))
    }

    @Test
    fun `today's view only from a state of the watch's day`() {
        assertNotNull(TileFixtures.glance(TileFixtures.state()).today)
        val yesterday = TileFixtures.glance(TileFixtures.state(day = "2026-12-16"))
        assertNull(yesterday.today)
        assertNotNull(yesterday.view)
    }

    @Test
    fun `the timer's text in hours and minutes, a count-down rounded up`() {
        assertEquals("0:25", GlanceTileService.timerText(25 * 60_000L, roundUp = true))
        assertEquals("0:25", GlanceTileService.timerText(24 * 60_000L + 1, roundUp = true))
        assertEquals("0:00", GlanceTileService.timerText(59_999L, roundUp = false))
        assertEquals("3:02", GlanceTileService.timerText((3 * 60 + 2) * 60_000L, roundUp = false))
        assertEquals("0:00", GlanceTileService.timerText(-5_000L, roundUp = true))
    }
}
