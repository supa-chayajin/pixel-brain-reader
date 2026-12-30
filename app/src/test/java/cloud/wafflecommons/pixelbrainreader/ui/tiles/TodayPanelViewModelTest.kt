package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklist
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklistSource
import cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchHabitRow
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** The Today tile's panel (15.1's QT): its order, its ticks, its numbers. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayPanelViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val appScope = CoroutineScope(dispatcher + Job())
    private val toggles: DayToggles = mockk()
    private val source: DayChecklistSource = mockk()
    private val written = mutableListOf<String>()

    private fun habit(id: String, done: Boolean = false, automatic: Boolean = false, target: Double? = null, value: Double = 0.0) =
        WatchHabitRow(id, id.uppercase(), done, automatic, target, if (target != null) "ml" else "", value)

    private fun task(id: String, done: Boolean = false) = DailyTaskEntity(id = id, scheduledDate = "2026-12-30", label = id.uppercase(), isDone = done)

    private fun list(habits: List<WatchHabitRow>, tasks: List<DailyTaskEntity> = emptyList()) = DayChecklist(LocalDate.of(2026, 12, 30), habits, tasks)

    private val day = MutableStateFlow(
        list(
            habits = listOf(habit("read", done = true), habit("steps", automatic = true), habit("water", target = 2000.0, value = 500.0), habit("stretch")),
            tasks = listOf(task("mail", done = true), task("bins"))
        )
    )
    private val date = MutableStateFlow(LocalDate.of(2026, 12, 30))
    private val clock: AppClock = mockk(relaxed = true)
    private lateinit var viewModel: TodayPanelViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        VaultWriteGate.follow(DeviceKind.PHONE)
        every { source.of(any()) } returns day
        every { clock.today } returns date
        coEvery { toggles.toggleHabit(any(), any(), any(), any()) } answers { written += "${secondArg<String>()} ${thirdArg<Boolean>()}"; DayToggles.Outcome.DONE }
        coEvery { toggles.toggleTask(any(), any(), any(), any()) } answers { written += "${secondArg<String>()} ${thirdArg<Boolean>()}"; DayToggles.Outcome.DONE }
        coEvery { toggles.setHabitValue(any(), any(), any()) } answers { written += "${secondArg<String>()} ${thirdArg<Double>()}"; DayToggles.Outcome.DONE }
        viewModel = TodayPanelViewModel(source, clock, toggles, appScope)
    }

    @After
    fun tearDown() {
        viewModel.cancelAndAwait()
        Dispatchers.resetMain()
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    private val habits get() = viewModel.rows.value!!.habits
    private val tasks get() = viewModel.rows.value!!.tasks

    @Test
    fun `what is left comes first, and Health Connect's habits stay out`() {
        assertEquals(listOf("water", "stretch", "read"), habits.map { it.id })
        assertEquals(listOf("bins", "mail"), tasks.map { it.id })
        assertEquals("what the tile counts", 2 to 1, day.value.habitsLeft to day.value.tasksLeft)
    }

    @Test
    fun `a tick is written, and its row stays where it is`() {
        viewModel.tickHabit(habits[0], true)
        viewModel.tickTask(tasks[0], true)
        assertEquals(listOf("water true", "bins true"), written)
        day.value = list(
            habits = listOf(habit("read", done = true), habit("water", done = true, target = 2000.0, value = 2000.0), habit("stretch")),
            tasks = listOf(task("mail", done = true), task("bins", done = true))
        )
        assertEquals(listOf("water", "stretch", "read"), habits.map { it.id })
        assertEquals(listOf("bins", "mail"), tasks.map { it.id })
        assertTrue(habits[0].done && tasks[0].done)
        coVerify { toggles.toggleHabit(LocalDate.of(2026, 12, 30), "water", true, knownOnly = true) }
    }

    @Test
    fun `quick presses each count, before anything is read back`() {
        repeat(3) { viewModel.count(habits[0], up = true) }
        assertEquals(1250.0, habits[0].count!!.value, 0.0)
        assertFalse(habits[0].done)
        repeat(3) { viewModel.count(habits[0], up = true) }
        assertTrue("reached", habits[0].done)
        viewModel.count(habits[0], up = false)
        assertFalse(habits[0].done)
        assertEquals(listOf("750.0", "1000.0", "1250.0", "1500.0", "1750.0", "2000.0", "1750.0").map { "water $it" }, written)
    }

    @Test
    fun `a number never goes under zero, and a tick takes it back`() {
        repeat(3) { viewModel.count(habits[0], up = false) }
        assertEquals(0.0, habits[0].count!!.value, 0.0)
        viewModel.tickHabit(habits[0], true)
        assertEquals("the number shown is the written one again", 500.0, habits[0].count!!.value, 0.0)
        viewModel.count(habits[1], up = true)
        assertEquals("not a counted habit: nothing to press", "water true", written.last())
    }

    @Test
    fun `two quick taps are written in their order`() {
        val slow = CompletableDeferred<Unit>()
        coEvery { toggles.toggleTask(any(), "bins", true, any()) } coAnswers { slow.await(); written += "bins true"; DayToggles.Outcome.DONE }
        val row = tasks[0]
        viewModel.tickTask(row, true)
        viewModel.tickTask(row, false)
        assertEquals(emptyList<String>(), written)
        slow.complete(Unit)
        assertEquals(listOf("bins true", "bins false"), written)
    }

    @Test
    fun `another device writes nothing`() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        viewModel.tickHabit(habits[0], true)
        viewModel.count(habits[0], up = true)
        viewModel.tickTask(tasks[0], true)
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun `a slip on a counted habit gives its number back`() {
        fun water(value: Double) = list(listOf(habit("water", done = value >= 2000.0, target = 2000.0, value = value)))
        day.value = water(500.0)
        viewModel.tickHabit(habits[0], true)
        day.value = water(2000.0)
        assertTrue(habits[0].done)
        viewModel.tickHabit(habits[0], false)
        assertEquals("not zero", listOf("water true", "water 500.0"), written)
        assertEquals(500.0, habits[0].count!!.value, 0.0)

        // The next press counts from the number given back.
        written.clear()
        viewModel.count(habits[0], up = true)
        assertEquals(750.0, habits[0].count!!.value, 0.0)
        assertEquals(listOf("water 750.0"), written)
    }

    @Test
    fun `a counted habit past its target comes back whole`() {
        day.value = list(listOf(habit("water", done = true, target = 2000.0, value = 2250.0)))
        viewModel.tickHabit(habits[0], false)
        day.value = list(listOf(habit("water", target = 2000.0, value = 0.0)))
        viewModel.tickHabit(habits[0], true)
        assertEquals(listOf("water false", "water 2250.0"), written)
    }

    @Test
    fun `a panel left open past midnight turns to the new day`() {
        val tomorrow = LocalDate.of(2026, 12, 31)
        val next = MutableStateFlow(DayChecklist(tomorrow, listOf(habit("read")), listOf(task("bins"))))
        every { source.of(tomorrow) } returns next
        date.value = tomorrow
        assertEquals(tomorrow, viewModel.rows.value!!.day)
        viewModel.tickTask(tasks[0], true)
        coVerify(exactly = 1) { toggles.toggleTask(tomorrow, "bins", true, knownOnly = true) }
        coVerify(exactly = 0) { toggles.toggleTask(LocalDate.of(2026, 12, 30), any(), any(), any()) }
    }
}
