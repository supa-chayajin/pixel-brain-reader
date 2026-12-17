package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayTileLookTest {

    private val at = TileFixtures.at(10, 0)

    @Test
    fun `the counts, the next task to tick and the mode to move on`() {
        val look = TodayTileLook.of(TileFixtures.glance(TileFixtures.state()))

        assertEquals(TodayTileLook.Count(1, 3, "tasks", marked = false), look.tasks)
        assertEquals("1/3", look.tasks?.text)
        assertEquals(1f / 3, look.tasks!!.progress, 0.0001f)
        assertEquals("1 of 3 tasks done", look.tasks?.description)
        assertEquals("1/2", look.habits?.text)
        assertEquals(TodayTileLook.Next("Next", "Call the plumber", Tap.TickTask("t1")), look.next)
        assertEquals(TodayTileLook.Mode("Work", "work", marked = false, tap = Tap.CycleMode("work")), look.mode)
        assertNull(look.notice)
        assertNull(look.away)
    }

    @Test
    fun `a tick waiting shows done at once, marked, and the next task moves on`() {
        val tick = WatchAction.ToggleTask("a", at, taskId = "t1", done = true)
        val look = TodayTileLook.of(TileFixtures.glance(TileFixtures.state(), listOf(tick)))

        assertEquals(TodayTileLook.Count(2, 3, "tasks", marked = true), look.tasks)
        assertEquals("2 of 3 tasks done, waiting for the phone", look.tasks?.description)
        assertEquals(TodayTileLook.Next("Next · 14:00", "Book the dentist", Tap.TickTask("t2")), look.next)
        assertFalse(look.habits!!.marked)
    }

    @Test
    fun `a mode tap waiting shows the next mode, marked`() {
        val look = TodayTileLook.of(TileFixtures.glance(TileFixtures.state(), listOf(WatchAction.CycleMode("a", at, from = "work"))))

        assertEquals(TodayTileLook.Mode("Perso", "home", marked = true, tap = Tap.CycleMode("personal")), look.mode)
        assertEquals("Mode: Perso, waiting for the phone. Tap for the next mode", look.mode?.description)
    }

    @Test
    fun `no task left to tick says so`() {
        val done = WatchTasks(open = 0, done = 2, items = listOf(WatchTask("t1", "A", done = true), WatchTask("t2", "B", done = true)))
        assertEquals(TodayTileLook.Next("Tasks", "All done", null), TodayTileLook.of(TileFixtures.glance(TileFixtures.state(tasks = done))).next)

        assertEquals(TodayTileLook.Next("Tasks", "None today", null), TodayTileLook.of(TileFixtures.glance(TileFixtures.state(tasks = WatchTasks()))).next)

        // Open tasks the phone didn't list (a list is 20 at most): counted, never "All done".
        val unlisted = WatchTasks(open = 2, done = 1, items = listOf(WatchTask("t3", "C", done = true)))
        assertEquals(TodayTileLook.Next("Tasks", "2 open", null), TodayTileLook.of(TileFixtures.glance(TileFixtures.state(tasks = unlisted))).next)
    }

    @Test
    fun `a read-only phone shows everything and offers no tap`() {
        val look = TodayTileLook.of(TileFixtures.glance(TileFixtures.state(readOnly = true)))

        assertEquals("1/3", look.tasks?.text)
        assertEquals(TodayTileLook.Next("Next", "Call the plumber", null), look.next)
        assertNull(look.mode)
        assertEquals(TileGlance.READ_ONLY, look.notice)
    }

    @Test
    fun `before any state, and never yesterday's counts`() {
        val none = TodayTileLook.of(TileFixtures.glance(null))
        assertNull(none.tasks)
        assertEquals(TileGlance.WAITING_FOR_PHONE, none.notice)

        val yesterday = TodayTileLook.of(TileFixtures.glance(TileFixtures.state(day = "2026-12-16"), reachable = false))
        assertNull(yesterday.tasks)
        assertNull(yesterday.mode)
        assertEquals(TileGlance.WAITING_FOR_PHONE, yesterday.notice)
        assertEquals("Phone away · 09:55", yesterday.away)
    }

    @Test
    fun `a ring never runs past full`() {
        assertEquals(1f, TodayTileLook.Count(5, 3, "tasks", false).progress, 0f)
        assertEquals(0f, TodayTileLook.Count(0, 0, "tasks", false).progress, 0f)
        assertTrue(TodayTileLook.Count(1, 2, "habits", true).description.endsWith("waiting for the phone"))
    }
}
