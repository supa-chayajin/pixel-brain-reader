package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TileUpdatesTest {

    private val at = TileFixtures.at(10, 0)
    private val before = TileUpdates.Inputs(TileFixtures.state(), emptyList(), reachable = true)

    private fun changed(after: TileUpdates.Inputs) = TileUpdates.changed(before, after, TileFixtures.now, TileFixtures.zone)

    @Test
    fun `nothing new asks no tile`() {
        assertEquals(emptyList<WatchTile>(), changed(before.copy()))
    }

    @Test
    fun `a tick waiting asks the Today tile only`() {
        val tick = WatchAction.ToggleTask("a", at, taskId = "t1", done = true)

        assertEquals(listOf(WatchTile.TODAY), changed(before.copy(pending = listOf(tick))))
    }

    @Test
    fun `the phone gone asks every tile with the away line`() {
        assertEquals(listOf(WatchTile.TODAY, WatchTile.SESSION, WatchTile.WORK, WatchTile.VITALS), changed(before.copy(reachable = false)))
    }

    @Test
    fun `new vitals ask the Vitals tile only`() {
        val state = TileFixtures.state(vitals = TileFixtures.vitals.copy(steps = 7000))

        assertEquals(listOf(WatchTile.VITALS), changed(before.copy(state = state)))
    }

    @Test
    fun `every mode icon the phone sends has its drawable`() {
        WatchModeIcons.KEYS.forEach { assertNotNull(it, ModeIconRes.of(it)) }
        assertNull(ModeIconRes.of("rocket"))
    }
}
