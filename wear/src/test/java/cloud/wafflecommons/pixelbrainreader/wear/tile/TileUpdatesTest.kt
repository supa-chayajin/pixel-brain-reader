package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDaily
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Settled
import org.junit.Assert.assertEquals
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
    fun `the phone gone asks every tile, the Mood tile's pill saying it too`() {
        assertEquals(WatchTile.entries, changed(before.copy(reachable = false)))
    }

    @Test
    fun `a refusal asks every tile to say it`() {
        assertEquals(WatchTile.entries, changed(before.copy(settled = listOf(Settled("x", applied = false, at = TileFixtures.now.toEpochMilli() - 1_000, kind = "task")))))
    }

    @Test
    fun `new steps ask the two tiles that show them`() {
        val state = TileFixtures.state(vitals = TileFixtures.vitals.copy(steps = 7000))

        assertEquals(listOf(WatchTile.TODAY, WatchTile.VITALS), changed(before.copy(state = state)))
    }

    @Test
    fun `a part of Daily no tile shows asks none`() {
        val daily = TileFixtures.daily
        val shown = before.copy(state = TileFixtures.state(daily = daily))
        fun after(changed: WatchDaily) =
            TileUpdates.changed(shown, shown.copy(state = TileFixtures.state(daily = changed)), TileFixtures.now, TileFixtures.zone)

        assertEquals(emptyList<WatchTile>(), after(daily.copy(mantra = "Another line", gratitude = emptyList())))
        assertEquals(listOf(WatchTile.TODAY), after(daily.copy(timeline = emptyList())))
    }
}
