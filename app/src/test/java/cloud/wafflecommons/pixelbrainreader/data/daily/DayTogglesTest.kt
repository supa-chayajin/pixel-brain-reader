package cloud.wafflecommons.pixelbrainreader.data.daily

import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.model.HabitType
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class DayTogglesTest {

    private val habits = mockk<HabitRepository>(relaxed = true)
    private val dashboard = mockk<DailyDashboardRepository>(relaxed = true)
    private val grantXp = mockk<GrantXpUseCase>(relaxed = true)
    private val toggles = DayToggles(habits, dashboard, grantXp)

    private val day = LocalDate.of(2026, 12, 12)
    private val reading = HabitConfig(id = "reading", title = "Read", type = HabitType.BOOLEAN)
    private val steps = HabitConfig(id = "steps", title = "Steps", type = HabitType.MEASURABLE, targetValue = 8000.0, autoSource = "steps")
    private val water = HabitConfig(id = "water", title = "Water", type = HabitType.MEASURABLE, targetValue = 6.0)

    @Before
    fun setUp() {
        coEvery { habits.getHabitConfigs() } returns listOf(reading, steps, water)
        coEvery { habits.getLogsForYear(2026) } returns emptyMap()
    }

    @Test
    fun `ticking a habit logs it completed and grants its XP once`() = runTest {
        val logged = slot<HabitLogEntry>()
        coEvery { habits.logHabit(day, capture(logged)) } returns Unit

        assertEquals(DayToggles.Outcome.DONE, toggles.toggleHabit(day, "water", done = true))

        assertEquals(HabitLogEntry("water", "2026-12-12", 6.0, HabitStatus.COMPLETED, logged.captured.timestamp), logged.captured)
        // Its value, the target: a measurable habit's full XP, not a partial one's (14.1).
        coVerify(exactly = 1) { grantXp.execute("water", XpActionType.HABIT_DONE, 6.0) }
    }

    @Test
    fun `a habit already completed that day is written again without XP`() = runTest {
        coEvery { habits.getLogsForYear(2026) } returns mapOf("reading" to listOf(HabitLogEntry("reading", "2026-12-12", 1.0, HabitStatus.COMPLETED)))

        toggles.toggleHabit(day, "reading", done = true)

        coVerify(exactly = 1) { habits.logHabit(day, any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `a completion on another day doesn't hold today's XP back`() = runTest {
        coEvery { habits.getLogsForYear(2026) } returns mapOf("reading" to listOf(HabitLogEntry("reading", "2026-12-11", 1.0, HabitStatus.COMPLETED)))

        toggles.toggleHabit(day, "reading", done = true)

        coVerify(exactly = 1) { grantXp.execute("reading", XpActionType.HABIT_DONE) }
    }

    @Test
    fun `unticking writes skipped at zero and grants nothing`() = runTest {
        val logged = slot<HabitLogEntry>()
        coEvery { habits.logHabit(day, capture(logged)) } returns Unit

        toggles.toggleHabit(day, "reading", done = false)

        assertEquals(HabitStatus.SKIPPED, logged.captured.status)
        assertEquals(0.0, logged.captured.value, 0.0)
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `an automatic habit is never toggled`() = runTest {
        assertEquals(DayToggles.Outcome.AUTOMATIC, toggles.toggleHabit(day, "steps", done = true))
        assertEquals(DayToggles.Outcome.AUTOMATIC, toggles.toggleHabit(day, "steps", done = true, knownOnly = true))

        coVerify(exactly = 0) { habits.logHabit(any(), any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `the widget toggles a habit it can't find as a plain one, the watch never does`() = runTest {
        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.toggleHabit(day, "gone", done = true, knownOnly = true))
        coVerify(exactly = 0) { habits.logHabit(any(), any()) }

        assertEquals(DayToggles.Outcome.DONE, toggles.toggleHabit(day, "gone", done = true))
        coVerify(exactly = 1) { habits.logHabit(day, match { it.habitId == "gone" && it.value == 1.0 }) }
    }

    @Test
    fun `the watch never toggles an archived habit`() = runTest {
        coEvery { habits.getHabitConfigs() } returns listOf(reading.copy(archived = true))

        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.toggleHabit(day, "reading", done = true, knownOnly = true))
    }

    @Test
    fun `configs that can't be read stop the watch's toggle, not the widget's`() = runTest {
        coEvery { habits.getHabitConfigs() } throws IOException("disk")

        assertEquals(DayToggles.Outcome.DONE, toggles.toggleHabit(day, "reading", done = true))
        val failure = runCatching { toggles.toggleHabit(day, "reading", done = true, knownOnly = true) }.exceptionOrNull()

        assertEquals(IOException::class, failure?.let { it::class })
    }

    @Test
    fun `XP that fails never undoes the tick`() = runTest {
        coEvery { grantXp.execute(any(), any(), any()) } throws IllegalStateException("profile")

        assertEquals(DayToggles.Outcome.DONE, toggles.toggleHabit(day, "reading", done = true))
        coVerify(exactly = 1) { habits.logHabit(day, any()) }
    }

    @Test
    fun `a habit's number is written as the Habits screen writes it, XP once at its target`() = runTest {
        val logged = mutableListOf<HabitLogEntry>()
        coEvery { habits.logHabit(day, capture(logged)) } returns Unit

        assertEquals(DayToggles.Outcome.DONE, toggles.setHabitValue(day, "water", 3.0))
        assertEquals(DayToggles.Outcome.DONE, toggles.setHabitValue(day, "water", 6.5))
        assertEquals(DayToggles.Outcome.DONE, toggles.setHabitValue(day, "water", 0.0))

        assertEquals(listOf(3.0 to HabitStatus.PARTIAL, 6.5 to HabitStatus.COMPLETED, 0.0 to HabitStatus.SKIPPED), logged.map { it.value to it.status })
        assertEquals(listOf("water"), logged.map { it.habitId }.distinct())
        assertEquals(listOf("2026-12-12"), logged.map { it.date }.distinct())
        coVerify(exactly = 1) { grantXp.execute("water", XpActionType.HABIT_DONE, 6.5) }
    }

    @Test
    fun `a habit's number already completed that day earns nothing again`() = runTest {
        coEvery { habits.getLogsForYear(2026) } returns mapOf("water" to listOf(HabitLogEntry("water", "2026-12-12", 6.0, HabitStatus.COMPLETED)))

        toggles.setHabitValue(day, "water", 7.0)

        coVerify(exactly = 1) { habits.logHabit(day, any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `a number for a habit without a target, an automatic one or an unknown one writes nothing`() = runTest {
        coEvery { habits.getHabitConfigs() } returns listOf(reading, steps, water, water.copy(id = "old", archived = true))

        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.setHabitValue(day, "reading", 1.0))
        assertEquals(DayToggles.Outcome.AUTOMATIC, toggles.setHabitValue(day, "steps", 9000.0))
        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.setHabitValue(day, "old", 1.0))
        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.setHabitValue(day, "gone", 1.0))
        coVerify(exactly = 0) { habits.logHabit(any(), any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `ticking a task grants its XP once, by the board's live state`() = runTest {
        every { dashboard.getLiveTasks(day) } returns flowOf(listOf(task("t1", done = false)))

        assertEquals(DayToggles.Outcome.DONE, toggles.toggleTask(day, "t1", done = true))

        coVerify(exactly = 1) { dashboard.toggleTask("t1", true) }
        coVerify(exactly = 1) { grantXp.execute("t1", XpActionType.TASK_DONE) }
    }

    @Test
    fun `a task already done is written again without XP, and unticking grants nothing`() = runTest {
        every { dashboard.getLiveTasks(day) } returns flowOf(listOf(task("t1", done = true)))

        toggles.toggleTask(day, "t1", done = true)
        toggles.toggleTask(day, "t1", done = false)

        coVerify(exactly = 1) { dashboard.toggleTask("t1", true) }
        coVerify(exactly = 1) { dashboard.toggleTask("t1", false) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `the watch only toggles a task on the day's board`() = runTest {
        every { dashboard.getLiveTasks(day) } returns flowOf(listOf(task("t1", done = false)))

        assertEquals(DayToggles.Outcome.UNKNOWN, toggles.toggleTask(day, "elsewhere", done = true, knownOnly = true))

        coVerify(exactly = 0) { dashboard.toggleTask(any(), any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    private fun task(id: String, done: Boolean) = DailyTaskEntity(id = id, scheduledDate = "2026-12-12", label = "Task $id", isDone = done)
}
