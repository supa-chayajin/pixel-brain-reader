package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class WorkTileLookTest {

    private val at = TileFixtures.at(10, 0)

    @Test
    fun `the next meeting and the next action`() {
        val look = WorkTileLook.of(TileFixtures.glance(TileFixtures.state()))

        assertEquals(WorkTileLook.Meeting("14:00", "Weekly sync"), look.meeting)
        assertEquals("Next meeting at 14:00: Weekly sync", look.meeting?.description)
        assertEquals(WorkTileLook.Next("Garden", "Review the API draft"), look.next)
        assertNull(look.notice)
    }

    @Test
    fun `a meeting already begun gives way to the next one`() {
        val work = WatchWork(meetings = listOf(WatchMeeting(TileFixtures.at(9, 30), "Stand-up"), WatchMeeting(TileFixtures.at(15, 0), "Review")))

        assertEquals(WorkTileLook.Meeting("15:00", "Review"), WorkTileLook.of(TileFixtures.glance(TileFixtures.state(work = work))).meeting)
    }

    @Test
    fun `nothing left says so`() {
        val look = WorkTileLook.of(TileFixtures.glance(TileFixtures.state(work = WatchWork())))

        assertEquals(WorkTileLook.NOTHING_PLANNED, look.notice)
    }

    @Test
    fun `outside Work mode, under screen-share safe, and past the mode's end`() {
        val personal = TileFixtures.state(mode = TileFixtures.modes.copy(current = "personal"), work = null)
        assertEquals(WorkTileLook.ONLY_IN_WORK, WorkTileLook.of(TileFixtures.glance(personal)).notice)

        val safe = TileFixtures.state(mode = TileFixtures.modes.copy(screenShareSafe = true), work = null)
        assertEquals(WorkTileLook.SCREEN_SHARE_SAFE, WorkTileLook.of(TileFixtures.glance(safe)).notice)

        val ended = TileFixtures.state(mode = TileFixtures.modes.copy(until = TileFixtures.at(9, 0)))
        val look = WorkTileLook.of(TileFixtures.glance(ended, reachable = false))
        assertNull(look.meeting)
        assertEquals(WorkTileLook.ONLY_IN_WORK, look.notice)
    }

    @Test
    fun `a mode tap waiting hides work at once`() {
        val left = WorkTileLook.of(TileFixtures.glance(TileFixtures.state(), listOf(WatchAction.CycleMode("a", at, from = "work"))))
        assertNull(left.meeting)
        assertEquals(WorkTileLook.ONLY_IN_WORK, left.notice)

        // Back into Work by taps: what the phone sends then isn't known yet.
        val off = TileFixtures.state(mode = TileFixtures.modes.copy(current = "off"), work = null)
        val back = WorkTileLook.of(TileFixtures.glance(off, listOf(WatchAction.CycleMode("a", at, from = "off"))))
        assertEquals(TileGlance.WAITING_FOR_PHONE, back.notice)
    }

    @Test
    fun `before any state`() {
        assertEquals(TileGlance.WAITING_FOR_PHONE, WorkTileLook.of(TileFixtures.glance(null)).notice)
    }

    @Test
    fun `the look changes by itself at each meeting's start and at the mode's end`() {
        val state = TileFixtures.state(mode = TileFixtures.modes.copy(until = TileFixtures.at(18, 0)))

        assertEquals(
            listOf(Instant.ofEpochMilli(TileFixtures.at(14, 0)), Instant.ofEpochMilli(TileFixtures.at(18, 0))),
            WorkTileLook.changesAfter(TileFixtures.glance(state))
        )
    }
}
