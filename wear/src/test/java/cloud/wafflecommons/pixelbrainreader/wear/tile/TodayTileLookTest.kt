package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDue
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.wear.tile.TodayTileLook.Count
import cloud.wafflecommons.pixelbrainreader.wear.tile.TodayTileLook.Mood
import cloud.wafflecommons.pixelbrainreader.wear.tile.TodayTileLook.Next
import cloud.wafflecommons.pixelbrainreader.wear.tile.TodayTileLook.Number
import cloud.wafflecommons.pixelbrainreader.wear.tile.TodayTileLook.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TodayTileLookTest {

    private val at = TileFixtures.at(10, 0)

    /** The day of a 15.0 phone. */
    private val full = TileFixtures.state(daily = TileFixtures.daily, mood = TileFixtures.mood)

    private fun look(state: WatchState? = full, pending: List<WatchAction> = emptyList(), reachable: Boolean? = true, now: Instant = TileFixtures.now) =
        TodayTileLook.of(TileFixtures.glance(state, pending, reachable, now))

    private fun TodayTileLook.labels() = rows.map { row -> row.map { it.label } }

    @Test
    fun `every figure of the day, in two rows`() {
        val look = look()

        assertEquals("🌧️ 10°", look.weather)
        assertEquals("Thu 17 Dec", look.date)
        assertEquals(
            listOf(
                listOf(
                    Count(1, 3, "tasks", marked = false),
                    Count(1, 2, "habits", marked = false),
                    Number("7", "due", "7 due today or overdue", Tone.WARM)
                ),
                listOf(
                    Mood("🙂", "09:20", "Last check-in at 09:20: Good", marked = false, tappable = true),
                    Number("7h12", "sleep", "Slept 7h12 last night", Tone.PLAIN),
                    Number("6,430", "steps", "6,430 steps", Tone.PLAIN)
                )
            ),
            look.rows
        )
        assertEquals(Next("Next · 14:00", "Dentist", tap = null), look.next)
        assertNull(look.notice)
        assertNull(look.away)
    }

    @Test
    fun `a task that comes next can be ticked, an event can't`() {
        val afternoon = look(now = Instant.ofEpochMilli(TileFixtures.at(14, 30)))
        // 14:00's task is late: it stays until it's ticked.
        assertEquals(Next("To do · 14:00", "Book the dentist", Tap.TickTask("t2")), afternoon.next)

        val timed = full.copy(tasks = TileFixtures.tasks.copy(items = listOf(WatchTask("t2", "Book the dentist", time = "13:00"))))
        assertEquals(Next("Next · 13:00", "Book the dentist", Tap.TickTask("t2")), look(timed).next)
    }

    @Test
    fun `a tick waiting shows done at once, marked, and what comes next moves on`() {
        val state = full.copy(daily = TileFixtures.daily.copy(timeline = emptyList()))
        assertEquals(Next("Next · 14:00", "Book the dentist", Tap.TickTask("t2")), look(state).next)

        val look = look(state, listOf(WatchAction.ToggleTask("a", at, taskId = "t2", done = true)))

        assertEquals(Count(2, 3, "tasks", marked = true), look.rows[0][0])
        assertEquals("2 of 3 tasks done, waiting for the phone", look.rows[0][0].description)
        assertEquals(Next("Next", "Call the plumber", Tap.TickTask("t1")), look.next)
        assertEquals(Count(1, 2, "habits", marked = false), look.rows[0][1])
    }

    @Test
    fun `a check-in made here shows at once, marked`() {
        val look = look(pending = listOf(WatchAction.LogMood("a", at, score = 5)))

        assertEquals(Mood("🤩", "10:00", "Last check-in at 10:00: Great, waiting for the phone", marked = true, tappable = true), look.rows[1][0])
    }

    @Test
    fun `before the day's first check-in, a plus`() {
        val look = look(full.copy(mood = TileFixtures.mood.copy(today = WatchMoodToday())))

        assertEquals(Mood("+", "mood", "No check-in yet today. Tap to add one", marked = false, tappable = true), look.rows[1][0])
    }

    @Test
    fun `nothing due is a plain zero`() {
        val look = look(full.copy(daily = TileFixtures.daily.copy(due = WatchDue())))

        assertEquals(Number("0", "due", "0 due today or overdue", Tone.PLAIN), look.rows[0][2])
    }

    @Test
    fun `steps read over an hour ago are quieter, and say when`() {
        val look = look(now = Instant.ofEpochMilli(TileFixtures.at(11, 0)))

        assertEquals(Number("6,430", "steps", "6,430 steps, read at 09:30", Tone.QUIET), look.rows[1][2])
    }

    @Test
    fun `a figure not measured says so, and health never read leaves the mood alone`() {
        val unmeasured = look(full.copy(vitals = WatchVitals()))
        assertEquals(Number("--", "sleep", "Sleep not measured", Tone.QUIET), unmeasured.rows[1][1])
        assertEquals(Number("--", "steps", "Steps not read", Tone.QUIET), unmeasured.rows[1][2])

        assertEquals(listOf(listOf("tasks", "habits", "due"), listOf("09:20")), look(full.copy(vitals = null)).labels())
    }

    @Test
    fun `only the blocks the mode shows`() {
        fun with(vararg blocks: String) = look(full.copy(daily = TileFixtures.daily.copy(blocks = blocks.toList())))

        val work = with(WatchBlockKeys.TASKS, WatchBlockKeys.TIMELINE)
        assertNull(work.weather)
        assertEquals(listOf(listOf("tasks")), work.labels())
        assertEquals("Dentist", work.next?.label)

        val self = with(WatchBlockKeys.WEATHER, WatchBlockKeys.VITALS)
        assertEquals("🌧️ 10°", self.weather)
        assertEquals(listOf(listOf("09:20", "sleep", "steps")), self.labels())
        assertEquals(Next("Next", "Nothing planned", null), self.next)
    }

    @Test
    fun `neither mood nor health under screen-share safe`() {
        val safe = full.copy(mode = TileFixtures.modes.copy(screenShareSafe = true), vitals = null)

        assertEquals(listOf(listOf("tasks", "habits", "due")), look(safe).labels())
        // Not even a check-in made here since.
        assertEquals(listOf(listOf("tasks", "habits", "due")), look(safe, listOf(WatchAction.LogMood("a", at, score = 5))).labels())
    }

    @Test
    fun `an older phone sends no forecast and nothing due`() {
        val look = look(TileFixtures.state())

        assertNull(look.weather)
        assertEquals(listOf(listOf("tasks", "habits"), listOf("mood", "sleep", "steps")), look.labels())
        assertEquals(Next("Next · 14:00", "Book the dentist", Tap.TickTask("t2")), look.next)
    }

    @Test
    fun `no task left says so, when nothing comes next`() {
        fun next(tasks: WatchTasks) = look(TileFixtures.state(tasks = tasks)).next

        val done = WatchTasks(open = 0, done = 2, items = listOf(WatchTask("t1", "A", done = true), WatchTask("t2", "B", done = true)))
        assertEquals(Next("Tasks", "All done", null), next(done))
        assertEquals(Next("Next", "Nothing planned", null), next(WatchTasks()))
        // Open tasks the phone didn't list (a list is 20 at most): counted, never "All done".
        assertEquals(Next("Tasks", "2 open", null), next(WatchTasks(open = 2, done = 1, items = listOf(WatchTask("t3", "C", done = true)))))
    }

    @Test
    fun `a read-only phone shows everything and offers no tap`() {
        val look = look(full.copy(readOnly = true, daily = TileFixtures.daily.copy(timeline = emptyList())))

        assertEquals(Count(1, 3, "tasks", marked = false), look.rows[0][0])
        assertEquals(false, (look.rows[1][0] as Mood).tappable)
        assertEquals(Next("Next · 14:00", "Book the dentist", null), look.next)
        assertEquals(TileGlance.READ_ONLY, look.notice)

        // No check-in to show, none to offer.
        assertEquals(listOf("sleep", "steps"), look(TileFixtures.state(readOnly = true)).labels()[1])
    }

    @Test
    fun `before any state, and never yesterday's figures`() {
        val none = look(null)
        assertEquals("Thu 17 Dec", none.date)
        assertTrue(none.rows.isEmpty())
        assertNull(none.next)
        assertEquals(TileGlance.WAITING_FOR_PHONE, none.notice)

        val yesterday = look(full.copy(day = "2026-12-16"), reachable = false)
        assertNull(yesterday.weather)
        assertTrue(yesterday.rows.isEmpty())
        assertEquals(TileGlance.WAITING_FOR_PHONE, yesterday.notice)
        assertEquals("Phone away · 09:55", yesterday.away)
    }

    @Test
    fun `it moves on by itself when what comes next does`() {
        val changes = TodayTileLook.changesAfter(TileFixtures.glance(full))

        // The dentist at 14:00 (its task is then late), the cinema an hour before it starts and once it has; the steps' hour.
        assertEquals(
            listOf(TileFixtures.at(10, 30), TileFixtures.at(14, 0), TileFixtures.at(17, 30), TileFixtures.at(18, 30)).map(Instant::ofEpochMilli),
            changes.map { it.truncatedTo(java.time.temporal.ChronoUnit.MINUTES) }.sorted()
        )
        assertTrue(TodayTileLook.changesAfter(TileFixtures.glance(null)).isEmpty())
    }

    @Test
    fun `a ring never runs past full`() {
        assertEquals(1f, Count(5, 3, "tasks", false).progress, 0f)
        assertEquals(0f, Count(0, 0, "tasks", false).progress, 0f)
        assertEquals("1/2", Count(1, 2, "habits", true).text)
        assertTrue(Count(1, 2, "habits", true).description.endsWith("waiting for the phone"))
    }

    @Test
    fun `no owner's words yet, the score says it`() {
        val state = full.copy(mood = WatchMood(today = TileFixtures.mood.today))

        assertEquals("Last check-in at 09:20: 4 out of 5", look(state).rows[1][0].description)
    }
}
