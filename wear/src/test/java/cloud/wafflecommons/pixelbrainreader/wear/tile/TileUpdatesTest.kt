package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDaily
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoment
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Settled
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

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

    /** The tile already holds its later cards: "Next" is the same at 10:00, and would be wrong from 14:00. */
    @Test
    fun `an event added or cancelled after the next one asks the Today tile`() {
        val shown = before.copy(state = TileFixtures.state(daily = TileFixtures.daily))
        fun after(timeline: List<WatchMoment>) =
            TileUpdates.changed(
                shown, shown.copy(state = TileFixtures.state(daily = TileFixtures.daily.copy(timeline = timeline))), TileFixtures.now, TileFixtures.zone
            )
        val day = TileFixtures.daily.timeline

        assertEquals(listOf(WatchTile.TODAY), after(day + WatchMoment("20:00", "A call")))
        assertEquals(listOf(WatchTile.TODAY), after(day.filterNot { it.text == "Cinema" }))
        assertEquals(emptyList<WatchTile>(), after(day.filterNot { it.text == "Walk by the river" }))
    }

    @Test
    fun `a meeting added after the next one asks the Work tile`() {
        val work = TileFixtures.work.copy(meetings = TileFixtures.work.meetings + WatchMeeting(TileFixtures.at(16, 0), "Planning"))

        assertEquals(listOf(WatchTile.WORK), changed(before.copy(state = TileFixtures.state(work = work))))
    }

    @Test
    fun `a day with more changes than a timeline holds asks the tile again at the first left out`() {
        val meetings = (1..13).map { WatchMeeting(TileFixtures.at(10, it), "Meeting $it") }
        val busy = TileFixtures.glance(TileFixtures.state(work = TileFixtures.work.copy(meetings = meetings)))

        val moments = WatchTile.WORK.moments(busy)

        assertEquals(TileMoments.MAX, moments.starts.size)
        assertEquals(TileFixtures.now, moments.starts.first())
        assertEquals(Instant.ofEpochMilli(TileFixtures.at(10, 11)), moments.starts.last())
        assertEquals(Instant.ofEpochMilli(TileFixtures.at(10, 12)), moments.until)
        // An ordinary day fits: until midnight.
        assertEquals(Instant.ofEpochMilli(TileFixtures.at(0, 0, day = 18)), WatchTile.WORK.moments(TileFixtures.glance(TileFixtures.state())).until)
    }
}
