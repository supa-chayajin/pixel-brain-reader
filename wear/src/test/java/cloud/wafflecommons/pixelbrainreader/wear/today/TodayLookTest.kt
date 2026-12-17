package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModes
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayLookTest {

    private val at = TileFixtures.at(10, 0)

    private fun look(state: WatchState? = TileFixtures.state(), pending: List<WatchAction> = emptyList(), reachable: Boolean? = true) =
        TodayLook.of(TileFixtures.glance(state, pending, reachable))

    @Test
    fun `before today's state, it waits for the phone`() {
        assertEquals(TodayLook(null, emptyList(), emptyList(), null, null, TileGlance.WAITING_FOR_PHONE, null), look(state = null))
        // Yesterday's state is not today's: nothing of it shows.
        assertEquals(TileGlance.WAITING_FOR_PHONE, look(TileFixtures.state(day = "2026-12-16")).notice)
    }

    @Test
    fun `the tasks, open first, with their time and the counts`() {
        val look = look()

        assertEquals(
            listOf(
                TodayLook.Task("t1", "Call the plumber", null, done = false, marked = false, tappable = true),
                TodayLook.Task("t2", "Book the dentist", "14:00", done = false, marked = false, tappable = true),
                TodayLook.Task("t3", "Pay the rent", null, done = true, marked = false, tappable = true)
            ),
            look.tasks
        )
        assertEquals("1/3", look.taskCount)
        assertEquals("1/2", look.habitCount)
        assertNull(look.notice)
    }

    @Test
    fun `a tick waiting for the phone shows done at once, marked, moved down and counted`() {
        val look = look(pending = listOf(WatchAction.ToggleTask("a", at, "t1", done = true)))

        assertEquals(listOf("t2", "t1", "t3"), look.tasks.map { it.id })
        assertEquals(TodayLook.Task("t1", "Call the plumber", null, done = true, marked = true, tappable = true), look.tasks[1])
        assertEquals("2/3", look.taskCount)
    }

    @Test
    fun `a measurable habit carries its number on a 14_1 phone, a plain one only its tick`() {
        val habits = look().habits

        assertEquals(HabitNumber(1500.0, 2000.0, "ml", 250.0), habits[0].number)
        assertNull(habits[1].number)
        assertTrue(habits[1].done)
        assertTrue(habits.all { it.tappable })
    }

    @Test
    fun `a 14_0 phone reads no number, so the measurable habit is a plain tick`() {
        val habits = look(TileFixtures.state().copy(phoneVersionCode = 140000L)).habits

        assertNull(habits[0].number)
        assertTrue(habits[0].tappable)
    }

    @Test
    fun `a number waiting for the phone shows at once, marked, done once it reaches the target`() {
        val look = look(pending = listOf(WatchAction.SetHabitValue("a", at, "h1", 2000.0)))

        val water = look.habits[0]
        assertEquals(2000.0, water.number?.value ?: 0.0, 0.0)
        assertTrue(water.done)
        assertTrue(water.marked)
        assertEquals("2/2", look.habitCount)
    }

    @Test
    fun `a habit the phone counts itself shows, never tappable`() {
        val habits = WatchHabits(done = 0, total = 1, items = listOf(WatchHabit("h3", "Steps", automatic = true)))
        val habit = look(TileFixtures.state(habits = habits)).habits.single()

        assertTrue(habit.automatic)
        assertFalse(habit.tappable)
    }

    @Test
    fun `the mode with the one a tap moves to, marked while a change waits`() {
        assertEquals(TodayLook.Mode("work", "Work", "work", "Perso", marked = false), look().mode)

        assertEquals(
            TodayLook.Mode("personal", "Perso", "home", "Off", marked = true),
            look(pending = listOf(WatchAction.CycleMode("a", at, from = "work"))).mode
        )
    }

    @Test
    fun `a mode this version doesn't know shows, with nothing to move to`() {
        val modes = WatchModes(current = "custom", styles = TileFixtures.modes.styles + cloud.wafflecommons.pixelbrainreader.bridge.WatchModeStyle("custom", "Garden", "park"))

        assertEquals(TodayLook.Mode("custom", "Garden", "park", null, marked = false), look(TileFixtures.state(mode = modes)).mode)
    }

    @Test
    fun `a read-only phone shows everything and offers nothing`() {
        val look = look(TileFixtures.state(readOnly = true))

        assertNull(look.mode)
        assertEquals(TileGlance.READ_ONLY, look.notice)
        assertTrue(look.tasks.none { it.tappable })
        assertTrue(look.habits.none { it.tappable })
    }

    @Test
    fun `the phone away says so`() {
        assertEquals(null, look().away)
        assertTrue(look(reachable = false).away!!.startsWith("Phone away"))
    }

    @Test
    fun `long labels are cut to one line`() {
        val long = "x".repeat(200)
        val tasks = TileFixtures.tasks.copy(items = listOf(cloud.wafflecommons.pixelbrainreader.bridge.WatchTask("t9", long)))

        assertTrue(look(TileFixtures.state(tasks = tasks)).tasks.single().label.length <= 60)
    }
}
