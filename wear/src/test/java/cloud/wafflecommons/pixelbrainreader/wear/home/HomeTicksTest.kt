package cloud.wafflecommons.pixelbrainreader.wear.home

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class HomeTicksTest {

    private val at = TileFixtures.at(10, 0)

    @Test
    fun `with nothing ahead, the watch's midnight, read again at least every minute`() {
        val glance = TileFixtures.glance(TileFixtures.state(vitals = null))

        assertEquals(Instant.ofEpochMilli(TileFixtures.at(0, 0, day = 18)), HomeTicks.nextChange(glance))
        assertEquals(HomeTicks.MAX_WAIT_MS, HomeTicks.waitMillis(glance))
    }

    @Test
    fun `an entry of the timeline going by`() {
        val glance = TileFixtures.glance(TileFixtures.state(daily = TileFixtures.daily, vitals = null))

        assertEquals(Instant.ofEpochMilli(TileFixtures.at(14, 0)), HomeTicks.nextChange(glance))
    }

    @Test
    fun `Focus's end comes first, read again at that moment`() {
        val state = TileFixtures.state(sessions = TileFixtures.sessions.copy(focus = WatchFocus(at - 24 * 60_000 - 30_000, 25)))
        val glance = TileFixtures.glance(state)

        assertEquals(Instant.ofEpochMilli(at + 30_000), HomeTicks.nextChange(glance))
        assertEquals(30_000L, HomeTicks.waitMillis(glance))
    }

    @Test
    fun `a tap waiting turns into the away line at its minute`() {
        val glance = TileFixtures.glance(TileFixtures.state(), listOf(WatchAction.ToggleTask("a", at - 20_000, "t1", done = true)))

        // The first millisecond past the minute the tap waited (TileGlance.awayChange).
        assertEquals(40_001L, HomeTicks.waitMillis(glance))
    }

    @Test
    fun `never less than a millisecond`() {
        val glance = TileFixtures.glance(TileFixtures.state(), now = Instant.ofEpochMilli(TileFixtures.at(0, 0, day = 18) - 1))

        assertEquals(1L, HomeTicks.waitMillis(glance))
    }
}
