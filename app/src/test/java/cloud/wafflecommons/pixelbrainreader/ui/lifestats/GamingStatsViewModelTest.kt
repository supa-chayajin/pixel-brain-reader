package cloud.wafflecommons.pixelbrainreader.ui.lifestats

import cloud.wafflecommons.pixelbrainreader.data.games.GamingCard
import cloud.wafflecommons.pixelbrainreader.data.games.GamingInsights
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStatsRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** Life Stats' gaming (13.6, GV3): read each day and after each games write; a failed read hides it. */
@OptIn(ExperimentalCoroutinesApi::class)
class GamingStatsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val today = MutableStateFlow(LocalDate.of(2026, 12, 2))
    private val ticks = MutableStateFlow(0)
    private val repository: GamingStatsRepository = mockk()
    private val clock: AppClock = mockk()
    private var viewModel: GamingStatsViewModel? = null

    private val card = GamingCard(weekMinutes = 90, monthMinutes = 90)
    private val sleep = GamingInsights.Result(GamingInsights.Outcome.SLEEP, 20, 10, 10, -0.3, 400.0, 450.0)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { clock.today } returns today
        every { repository.changes } returns ticks
        coEvery { repository.card(any(), any()) } returns card
        coEvery { repository.insights(any(), any()) } returns listOf(sleep)
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
    }

    private fun viewModel() = GamingStatsViewModel(repository, clock).also { viewModel = it }

    @Test
    fun `the card and the rows are read, then again after a games write and on a new day`() = runTest(testDispatcher) {
        val vm = viewModel()
        assertEquals(GamingStatsViewModel.CardState.Loading, vm.card.value)
        runCurrent()
        assertEquals(GamingStatsViewModel.CardState.Shown(card), vm.card.value)
        assertEquals(listOf(sleep), vm.insights.value)

        ticks.value = 1
        runCurrent()
        today.value = LocalDate.of(2026, 12, 3)
        runCurrent()
        coVerify(exactly = 2) { repository.card(LocalDate.of(2026, 12, 2), any()) }
        coVerify(exactly = 1) { repository.card(LocalDate.of(2026, 12, 3), any()) }
    }

    @Test
    fun `no game page or a failed read hides the card, and a failed read gives no rows`() = runTest(testDispatcher) {
        coEvery { repository.card(any(), any()) } returns null
        val vm = viewModel()
        runCurrent()
        assertEquals(GamingStatsViewModel.CardState.Hidden, vm.card.value)

        coEvery { repository.card(any(), any()) } throws IllegalStateException("unreadable")
        coEvery { repository.insights(any(), any()) } throws IllegalStateException("unreadable")
        ticks.value = 1
        runCurrent()
        assertEquals(GamingStatsViewModel.CardState.Hidden, vm.card.value)
        assertTrue(vm.insights.value.isEmpty())
    }
}
