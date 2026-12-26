package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDaily
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoment
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class UpNextTest {

    private fun state(tasks: List<WatchTask> = emptyList(), timeline: List<WatchMoment> = emptyList(), blocks: List<String> = WatchBlockKeys.DEFAULT) =
        WatchState(day = "2026-12-17", tasks = WatchTasks(open = tasks.size, items = tasks), daily = WatchDaily(blocks = blocks, timeline = timeline))

    private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)

    @Test
    fun `the first thing to come, an entry or a task`() {
        val day = state(listOf(WatchTask("t1", "Call the plumber", "16:30")), listOf(WatchMoment("09:10", "Walk"), WatchMoment("14:00", "Dentist"), WatchMoment("18:30", "Cinema")))

        assertEquals(UpNext("Dentist", "14:00", null, late = false), UpNext.of(day, at(10)))
        assertEquals(UpNext("Call the plumber", "16:30", "t1", late = false), UpNext.of(day, at(14)))
    }

    @Test
    fun `an entry goes before a task at the same time`() {
        val day = state(listOf(WatchTask("t1", "Prepare the bag", "14:00")), listOf(WatchMoment("14:00", "Dentist")))

        assertEquals("Dentist", UpNext.of(day, at(10))?.text)
    }

    @Test
    fun `a late task stays until something starts within the hour`() {
        val day = state(listOf(WatchTask("t1", "Call the plumber", "16:30")), listOf(WatchMoment("18:30", "Cinema")))

        assertEquals(UpNext("Call the plumber", "16:30", "t1", late = true), UpNext.of(day, at(16, 30)))
        assertEquals("Call the plumber", UpNext.of(day, at(17, 29))?.text)
        assertEquals(UpNext("Cinema", "18:30", null, late = false), UpNext.of(day, at(17, 30)))
        // Once it has started, the task is still to do.
        assertEquals(UpNext("Call the plumber", "16:30", "t1", late = true), UpNext.of(day, at(18, 30)))
    }

    @Test
    fun `the latest of the late tasks, then the ones before it`() {
        val tasks = listOf(WatchTask("t1", "Post the letter", "09:00"), WatchTask("t2", "Call the plumber", "11:00"))

        assertEquals("t2", UpNext.of(state(tasks), at(12))?.taskId)
        assertEquals("t1", UpNext.of(state(listOf(tasks[0], tasks[1].copy(done = true))), at(12))?.taskId)
    }

    @Test
    fun `a task without a time comes after everything with one`() {
        val free = WatchTask("t1", "Buy bread")

        assertEquals("Cinema", UpNext.of(state(listOf(free), listOf(WatchMoment("18:30", "Cinema"))), at(9))?.text)
        assertEquals(UpNext("Buy bread", null, "t1", late = false), UpNext.of(state(listOf(free), listOf(WatchMoment("18:30", "Cinema"))), at(19)))
        // A time the phone wrote in another way is no time, never a crash.
        assertEquals(UpNext("Buy bread", null, "t1", late = false), UpNext.of(state(listOf(free.copy(time = "soon"))), at(9)))
    }

    @Test
    fun `nothing left, and nothing of a block the mode hides`() {
        assertNull(UpNext.of(state(timeline = listOf(WatchMoment("09:10", "Walk"))), at(10)))
        assertNull(UpNext.of(state(listOf(WatchTask("t1", "A", "11:00", done = true))), at(10)))

        val day = listOf(WatchTask("t1", "Call the plumber", "16:30")) to listOf(WatchMoment("14:00", "Dentist"))
        assertEquals("Call the plumber", UpNext.of(state(day.first, day.second, listOf(WatchBlockKeys.TASKS)), at(10))?.text)
        assertEquals("Dentist", UpNext.of(state(day.first, day.second, listOf(WatchBlockKeys.TIMELINE)), at(10))?.text)
        assertNull(UpNext.of(state(day.first, day.second, listOf(WatchBlockKeys.HABITS)), at(10)))
    }

    @Test
    fun `an older phone's tasks count, without the rest of Daily`() {
        val old = WatchState(day = "2026-12-17", tasks = WatchTasks(open = 1, items = listOf(WatchTask("t1", "Call the plumber", "16:30"))))

        assertEquals("t1", UpNext.of(old, at(10))?.taskId)
    }

    @Test
    fun `it changes only when the answer does`() {
        val day = state(
            listOf(WatchTask("t1", "Call the plumber", "16:30"), WatchTask("t2", "Buy bread")),
            listOf(WatchMoment("09:10", "Walk"), WatchMoment("14:00", "Dentist"), WatchMoment("18:30", "Cinema"))
        )

        // Dentist, the task from 14:00 (late at 16:30), Cinema an hour before it, then the task again.
        assertEquals(listOf(at(14), at(16, 30), at(17, 30), at(18, 30)), UpNext.changesAfter(day, at(10)))
        assertEquals(emptyList<LocalTime>(), UpNext.changesAfter(day, at(19)))
    }

    @Test
    fun `an entry just after midnight never counts an hour of the day before`() {
        val day = state(listOf(WatchTask("t1", "A", "00:10")), listOf(WatchMoment("00:30", "Night train")))

        assertEquals("Night train", UpNext.of(day, at(0, 15))?.text)
        assertEquals(listOf(at(0, 10), at(0, 30)), UpNext.changesAfter(day, at(0, 0)))
    }
}
