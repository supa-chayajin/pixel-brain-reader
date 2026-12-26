package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDaily
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDue
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDueChores
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDueItem
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TodayLookTest {

    private val at = TileFixtures.at(10, 0)

    /** The day of a 15.0 phone. */
    private val full = TileFixtures.state(
        daily = TileFixtures.daily, mood = TileFixtures.mood,
        vitals = TileFixtures.vitals.copy(hrvMs = 42, restingHeartRate = 58)
    )

    private fun look(state: WatchState? = full, pending: List<WatchAction> = emptyList(), reachable: Boolean? = true) =
        TodayLook.of(TileFixtures.glance(state, pending, reachable))

    private fun daily(change: WatchDaily.() -> WatchDaily) = full.copy(daily = TileFixtures.daily.change())

    private inline fun <reified T : TodayLook.Block> TodayLook.block(): T = blocks.filterIsInstance<T>().single()

    private val TodayLook.tasks get() = block<TodayLook.Tasks>()

    @Test
    fun `before today's state, it waits for the phone`() {
        assertEquals(TodayLook("Thursday 17 December", emptyList(), TileGlance.WAITING_FOR_PHONE, null), look(state = null))
        // Yesterday's state is not today's: nothing of it shows.
        assertEquals(TileGlance.WAITING_FOR_PHONE, look(full.copy(day = "2026-12-16")).notice)
        assertTrue(look(full.copy(day = "2026-12-16")).blocks.isEmpty())
    }

    @Test
    fun `the whole of Daily, in the phone's order`() {
        assertEquals(
            listOf(
                TodayLook.Weather::class, TodayLook.Vitals::class, TodayLook.Tasks::class, TodayLook.Habits::class,
                TodayLook.Timeline::class, TodayLook.Gratitude::class, TodayLook.Mantra::class, TodayLook.Due::class
            ),
            look().blocks.map { it::class }
        )
        assertEquals(
            listOf(TodayLook.Mantra::class, TodayLook.Due::class, TodayLook.Tasks::class),
            look(daily { copy(blocks = listOf(WatchBlockKeys.MANTRA, WatchBlockKeys.DUE, WatchBlockKeys.TASKS)) }).blocks.map { it::class }
        )
        // A block of a newer phone's is skipped, a key sent twice shows once.
        assertEquals(1, look(daily { copy(blocks = listOf("garden", WatchBlockKeys.TASKS, WatchBlockKeys.TASKS)) }).blocks.size)
    }

    @Test
    fun `a block with nothing in it is left out`() {
        val bare = TileFixtures.state(tasks = WatchTasks(), habits = WatchHabits(), vitals = null, daily = WatchDaily(blocks = WatchBlockKeys.DEFAULT, due = WatchDue(), mantra = " "))

        assertEquals(listOf(TodayLook.Vitals(TodayLook.Mood(null, "No check-in yet", "Tap to add one", marked = false, tappable = true), emptyList(), null)), look(bare).blocks)
        assertTrue(look(bare.copy(readOnly = true)).blocks.isEmpty())
    }

    @Test
    fun `an older phone's page is the tasks, the habits, the mood and the health it sends`() {
        val look = look(TileFixtures.state(mood = TileFixtures.mood))

        assertEquals(listOf(TodayLook.Vitals::class, TodayLook.Tasks::class, TodayLook.Habits::class), look.blocks.map { it::class })
    }

    @Test
    fun `the day's forecast`() {
        assertEquals(TodayLook.Weather("🌧️", "10°", "Rainy"), look().block<TodayLook.Weather>())
    }

    @Test
    fun `the last check-in, the health figures and the recovery`() {
        assertEquals(
            TodayLook.Vitals(
                mood = TodayLook.Mood("🙂", "Good", "09:20 · 2 today", marked = false, tappable = true),
                figures = listOf(
                    TodayLook.Figure("7h12", "sleep", "Slept 7h12 last night"),
                    TodayLook.Figure("6,430", "steps", "6,430 steps"),
                    TodayLook.Figure("42 ms", "HRV", "Heart rate variability 42 milliseconds"),
                    TodayLook.Figure("58", "resting HR", "Resting heart rate 58")
                ),
                recovery = "Recovery: as usual"
            ),
            look().block<TodayLook.Vitals>()
        )
    }

    @Test
    fun `steps read over an hour ago say when, a figure not measured is left out`() {
        val late = TodayLook.of(TileFixtures.glance(full.copy(vitals = WatchVitals(steps = 6430, measuredAt = TileFixtures.at(8, 0)))))

        assertEquals(listOf(TodayLook.Figure("6,430", "steps at 08:00", "6,430 steps, read at 08:00")), late.block<TodayLook.Vitals>().figures)
        assertNull(late.block<TodayLook.Vitals>().recovery)
    }

    @Test
    fun `a check-in made here shows at once, marked and counted`() {
        val mood = look(pending = listOf(WatchAction.LogMood("a", at, score = 5))).block<TodayLook.Vitals>().mood

        assertEquals(TodayLook.Mood("🤩", "Great", "10:00 · 3 today", marked = true, tappable = true), mood)
    }

    @Test
    fun `neither mood nor health under screen-share safe`() {
        val safe = full.copy(mode = TileFixtures.modes.copy(screenShareSafe = true), vitals = null)

        assertTrue(look(safe, listOf(WatchAction.LogMood("a", at, score = 5))).blocks.none { it is TodayLook.Vitals })
    }

    @Test
    fun `the tasks, open first, with their time and the counts`() {
        val tasks = look().tasks

        assertEquals(
            listOf(
                TodayLook.Task("t1", "Call the plumber", null, done = false, marked = false, tappable = true),
                TodayLook.Task("t2", "Book the dentist", "14:00", done = false, marked = false, tappable = true),
                TodayLook.Task("t3", "Pay the rent", null, done = true, marked = false, tappable = true)
            ),
            tasks.items
        )
        assertEquals("1/3", tasks.count)
        assertEquals(0, tasks.more)
        assertEquals("1/2", look().block<TodayLook.Habits>().count)
        assertNull(look().notice)
    }

    @Test
    fun `the tasks and habits the phone didn't list are counted`() {
        val look = look(full.copy(tasks = TileFixtures.tasks.copy(open = 5), habits = TileFixtures.habits.copy(total = 4)))

        assertEquals("1/6", look.tasks.count)
        assertEquals(3, look.tasks.more)
        assertEquals(2, look.block<TodayLook.Habits>().more)
    }

    @Test
    fun `a tick waiting for the phone shows done at once, marked, moved down and counted`() {
        val tasks = look(pending = listOf(WatchAction.ToggleTask("a", at, "t1", done = true))).tasks

        assertEquals(listOf("t2", "t1", "t3"), tasks.items.map { it.id })
        assertEquals(TodayLook.Task("t1", "Call the plumber", null, done = true, marked = true, tappable = true), tasks.items[1])
        assertEquals("2/3", tasks.count)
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
        val habits = look(full.copy(phoneVersionCode = 140000L)).habits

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
        assertEquals("2/2", look.block<TodayLook.Habits>().count)
    }

    @Test
    fun `a habit the phone counts itself shows, never tappable`() {
        val habits = WatchHabits(done = 0, total = 1, items = listOf(WatchHabit("h3", "Steps", automatic = true)))
        val habit = look(full.copy(habits = habits)).habits.single()

        assertTrue(habit.automatic)
        assertFalse(habit.tappable)
    }

    @Test
    fun `the timeline, what has started quieter`() {
        val timeline = look(daily { copy(earlier = 3) }).block<TodayLook.Timeline>()

        assertEquals(listOf(true, false, false), timeline.entries.map { it.past })
        assertEquals(TodayLook.Entry("14:00", "Dentist", past = false), timeline.entries[1])
        assertEquals(3, timeline.earlier)
        // An entry at this very minute has started.
        assertTrue(TodayLook.of(TileFixtures.glance(full, now = Instant.ofEpochMilli(TileFixtures.at(14, 0)))).block<TodayLook.Timeline>().entries[1].past)
    }

    @Test
    fun `what's due says since when, the chores in one line`() {
        val due = WatchDue(
            items = listOf(WatchDueItem("Renew the passport", "Papers", 2), WatchDueItem("Water the plants", "", 1), WatchDueItem("Send the form", "Garden", 0)),
            more = 4,
            chores = WatchDueChores(6, "Kitchen, Bathroom", 9)
        )
        val block = look(daily { copy(due = due) }).block<TodayLook.Due>()

        assertEquals(
            listOf(
                TodayLook.DueRow("Renew the passport", "Papers", "2 days late", late = true),
                TodayLook.DueRow("Water the plants", "", "1 day late", late = true),
                TodayLook.DueRow("Send the form", "Garden", "today", late = false),
                TodayLook.DueRow("6 chores due", "Kitchen, Bathroom", "9 days late", late = true)
            ),
            block.items
        )
        assertEquals(4, block.more)
        assertEquals(
            listOf(TodayLook.DueRow("1 chore due", "Kitchen", "today", late = false)),
            look(daily { copy(due = WatchDue(chores = WatchDueChores(1, "Kitchen", 0))) }).block<TodayLook.Due>().items
        )
    }

    @Test
    fun `the gratitude and the mantra`() {
        assertEquals(TodayLook.Gratitude(listOf("Coffee on the balcony")), look().block<TodayLook.Gratitude>())
        assertEquals(TodayLook.Mantra("One thing at a time"), look().block<TodayLook.Mantra>())
    }

    @Test
    fun `a read-only phone shows everything and offers nothing`() {
        val look = look(full.copy(readOnly = true))

        assertEquals(TileGlance.READ_ONLY, look.notice)
        assertEquals(8, look.blocks.size)
        assertTrue(look.tasks.items.none { it.tappable })
        assertTrue(look.habits.none { it.tappable })
        assertFalse(look.block<TodayLook.Vitals>().mood!!.tappable)
        // Without a check-in yet, none is offered.
        assertNull(look(full.copy(readOnly = true, mood = TileFixtures.mood.copy(today = WatchMoodToday()))).block<TodayLook.Vitals>().mood)
    }

    @Test
    fun `the phone away says so`() {
        assertEquals(null, look().away)
        assertTrue(look(reachable = false).away!!.startsWith("Phone away"))
    }

    @Test
    fun `long labels are cut to one line`() {
        val tasks = TileFixtures.tasks.copy(items = listOf(WatchTask("t9", "x".repeat(200))))

        assertTrue(look(full.copy(tasks = tasks)).tasks.items.single().label.length <= 60)
    }

    @Test
    fun `the page moves on as each entry starts`() {
        val changes = TodayLook.changesAfter(TileFixtures.glance(full)).map { it.truncatedTo(java.time.temporal.ChronoUnit.MINUTES) }.sorted()

        assertEquals(listOf(TileFixtures.at(10, 30), TileFixtures.at(14, 0), TileFixtures.at(18, 30)).map(Instant::ofEpochMilli), changes)
        assertTrue(TodayLook.changesAfter(TileFixtures.glance(null)).isEmpty())
    }
}
