package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** "What moves my mood" on the tab (13.5, MD10–MD12). */
@OptIn(ExperimentalCoroutinesApi::class)
class MoodPatternsViewModelTest {

    private val today: LocalDate = LocalDate.of(2026, 11, 25)

    private val testDispatcher = StandardTestDispatcher()
    private val rows = MutableStateFlow<List<MoodEntity>>(emptyList())
    private val scanned = MutableStateFlow(true)
    private val months = MutableStateFlow(6)
    private val days = MutableStateFlow(today)

    private val repository: MoodRepository = mockk(relaxed = true)
    private val tagRepository: MoodTagRepository = mockk(relaxed = true)
    private val preferences: UserPreferencesRepository = mockk(relaxed = true)
    private val clock: AppClock = mockk()
    private var viewModel: MoodPatternsViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { repository.getMoodFlow() } returns rows
        every { repository.scanned } returns scanned
        every { tagRepository.tags } returns MutableStateFlow(listOf(MoodTag("Baking", null, "activities"), MoodTag("Seaside", null, "places")))
        every { tagRepository.aliases } returns MutableStateFlow(emptyMap())
        every { preferences.moodPatternsMonths } returns months
        coEvery { preferences.setMoodPatternsMonths(any()) } coAnswers { months.value = firstArg() }
        every { clock.today } returns days
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
    }

    private fun viewModel() = MoodPatternsViewModel(repository, tagRepository, preferences, clock).also { viewModel = it }

    /** Sixty days of one check-in each, ending yesterday. */
    private fun sixtyDays(): List<MoodEntity> = (1L..60L).flatMap { back ->
        val date = today.minusDays(back)
        val id = String.format(Locale.ROOT, "d%07d", back)
        MoodRows.of(date, listOf(MoodEntryDto("09:00", (back % 5 + 1).toInt(), "x", if (back % 2 == 0L) listOf("Baking") else emptyList(), null, id)))
    }

    private fun TestScope.watch(vm: MoodPatternsViewModel) {
        backgroundScope.launch { vm.state.collect { } }
    }

    /** Waits on a real thread: the patterns are computed on Dispatchers.Default. */
    private suspend fun MoodPatternsViewModel.awaitState(predicate: (MoodPatternsState) -> Boolean): MoodPatternsState =
        withContext(Dispatchers.Default) { withTimeout(5_000) { state.first { predicate(it) } } }

    @Test
    fun `the window comes from the device setting and the patterns end yesterday`() = runTest(testDispatcher) {
        months.value = 3
        rows.value = sixtyDays()
        val vm = viewModel()
        watch(vm)

        val state = vm.awaitState { !it.loading && it.result != null }

        assertEquals(3, state.months)
        val result = state.result!!
        assertEquals(today.minusDays(1), result.to)
        assertEquals(today.minusDays(1).minusMonths(3).plusDays(1), result.from)
    }

    @Test
    fun `a new window shows loading, then its patterns`() = runTest(testDispatcher) {
        rows.value = sixtyDays()
        val vm = viewModel()
        // Every state the page sees, in order (collected on the test dispatcher, so none is skipped:
        // the loading line is set before the computation even starts).
        val seen = mutableListOf<MoodPatternsState>()
        backgroundScope.launch { vm.state.collect { seen += it } }
        val six = vm.awaitState { !it.loading && it.result != null }
        assertEquals(6, six.months)

        vm.setWindow(12)
        val twelve = vm.awaitState { !it.loading && it.months == 12 }
        advanceUntilIdle()

        assertEquals(today.minusDays(1).minusMonths(12).plusDays(1), twelve.result!!.from)
        val asked = seen.indexOfFirst { it.months == 12 }
        // The new window is asked for: loading, the last result still shown until the new one is read.
        assertTrue(seen[asked].loading)
        assertEquals(six.result, seen[asked].result)
        assertEquals(twelve, seen.last())
    }

    @Test
    fun `an empty table before the first scan stays loading`() = runTest(testDispatcher) {
        scanned.value = false
        val vm = viewModel()
        watch(vm)
        advanceUntilIdle()

        val waiting = vm.state.value
        assertTrue(waiting.loading)
        assertNull(waiting.result)

        scanned.value = true
        val read = vm.awaitState { !it.loading }
        assertTrue(read.result!!.tags.compared.isEmpty())
    }
}
