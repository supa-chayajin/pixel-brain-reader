package cloud.wafflecommons.pixelbrainreader.ui.daily

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.days.DayGame
import cloud.wafflecommons.pixelbrainreader.data.days.DayLine
import cloud.wafflecommons.pixelbrainreader.data.days.DayNote
import cloud.wafflecommons.pixelbrainreader.data.days.DaysLikeRepository
import cloud.wafflecommons.pixelbrainreader.data.days.SimilarDay
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class DaysLikeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val day = LocalDate.of(2026, 12, 2)
    private val today = MutableStateFlow(day)
    private val foregroundEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val visibility = MutableStateFlow(Visibility(mode = ContextMode.PERSONAL))
    private val repository: DaysLikeRepository = mockk()
    private var viewModel: DaysLikeViewModel? = null

    private val lake = SimilarDay(
        DayFacts(
            day = LocalDate.of(2026, 11, 12),
            note = DayNote(moments = listOf("Lake walk")),
            moodAverage = 4.4,
            moodTags = listOf("outdoors"),
            games = listOf(DayGame("Pixel Farm", 30))
        ),
        score = 0.81f
    )
    private val quiet = SimilarDay(DayFacts(day = LocalDate.of(2026, 10, 3), sleepMinutes = 480), score = 0.62f)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    private fun create(): DaysLikeViewModel {
        val clock = mockk<AppClock>()
        every { clock.today } returns today
        every { clock.foregroundEvents } returns foregroundEvents
        val modes = mockk<ModesRepository>()
        every { modes.visibility } returns visibility
        return DaysLikeViewModel(repository, modes, clock).also { viewModel = it }
    }

    /** The block shows (on screen, or the fold open), and Daily collects it. */
    private fun kotlinx.coroutines.test.TestScope.showing(vm: DaysLikeViewModel) {
        vm.setShown(true)
        backgroundScope.launch { vm.days.collect {} }
    }

    @Test
    fun `each similar day becomes a row that opens its note`() = runTest(testDispatcher) {
        coEvery { repository.likeToday(day, any()) } returns listOf(lake, quiet)

        val vm = create()
        showing(vm)
        advanceUntilIdle()

        val shown = vm.days.value!!
        assertEquals(day, shown.today)
        assertEquals(
            listOf(
                DaysLikeRow(LocalDate.of(2026, 11, 12), "10_Journal/2026-11-12.md", 4.4, "Lake walk · outdoors · 🎮 Pixel Farm"),
                DaysLikeRow(LocalDate.of(2026, 10, 3), "10_Journal/2026-10-03.md", null, "Slept 8 h 00")
            ),
            shown.rows
        )
        assertEquals(false, shown.moodHidden)
    }

    @Test
    fun `screen-share safe hides the mood, its tags and the health figures`() = runTest(testDispatcher) {
        visibility.value = Visibility(mode = ContextMode.PERSONAL, screenShareSafe = true)
        coEvery { repository.likeToday(day, any()) } returns listOf(lake, quiet)

        val vm = create()
        showing(vm)
        advanceUntilIdle()

        val shown = vm.days.value!!
        assertTrue(shown.moodHidden)
        assertEquals(listOf(null, null), shown.rows.map { it.moodAverage })
        assertEquals(listOf("Lake walk · 🎮 Pixel Farm", DayLine.NOTHING), shown.rows.map { it.line })
    }

    @Test
    fun `a read-only device shows nothing and never asks`() = runTest(testDispatcher) {
        VaultWriteGate.readOnly = true

        val vm = create()
        showing(vm)
        advanceUntilIdle()

        assertEquals(emptyList<DaysLikeRow>(), vm.days.value!!.rows)
        coVerify(exactly = 0) { repository.likeToday(any(), any()) }
    }

    @Test
    fun `a failure hides the block instead of failing Daily`() = runTest(testDispatcher) {
        coEvery { repository.likeToday(any(), any()) } throws IllegalStateException("no model")

        val vm = create()
        showing(vm)
        advanceUntilIdle()

        assertEquals(emptyList<DaysLikeRow>(), vm.days.value!!.rows)
    }

    @Test
    fun `a folded block computes nothing and never loads the model, opening the fold reads it`() = runTest(testDispatcher) {
        coEvery { repository.likeToday(any(), any()) } returns listOf(lake)

        val vm = create()
        backgroundScope.launch { vm.days.collect {} }
        vm.reload()
        foregroundEvents.tryEmit(Unit)
        advanceUntilIdle()
        coVerify(exactly = 0) { repository.likeToday(any(), any()) }
        assertEquals(null, vm.days.value)

        vm.setShown(true)
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.likeToday(day, any()) }
        assertEquals(1, vm.days.value!!.rows.size)
    }

    @Test
    fun `folding the block again cancels a read under way`() = runTest(testDispatcher) {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        var cancelled = false
        coEvery { repository.likeToday(any(), any()) } coAnswers {
            started.complete(Unit)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                cancelled = true
            }
        }

        val vm = create()
        showing(vm)
        advanceUntilIdle()
        assertTrue(started.isCompleted)

        vm.setShown(false)
        advanceUntilIdle()
        assertTrue(cancelled)
    }

    @Test
    fun `screen-share safe hides the mood at once, without waiting for a new read`() = runTest(testDispatcher) {
        var reads = 0
        coEvery { repository.likeToday(any(), any()) } coAnswers {
            reads++
            if (reads == 1) listOf(lake) else kotlinx.coroutines.awaitCancellation()
        }

        val vm = create()
        showing(vm)
        advanceUntilIdle()
        assertEquals(4.4, vm.days.value!!.rows.single().moodAverage)

        // The new read never ends here: the rows hide all the same.
        visibility.value = Visibility(mode = ContextMode.PERSONAL, screenShareSafe = true)
        advanceUntilIdle()
        val shown = vm.days.value!!
        assertTrue(shown.moodHidden)
        assertEquals(null, shown.rows.single().moodAverage)
        assertEquals("Lake walk · 🎮 Pixel Farm", shown.rows.single().line)
    }

    @Test
    fun `Daily showing again and a new day read the days again`() = runTest(testDispatcher) {
        coEvery { repository.likeToday(any(), any()) } returns listOf(lake)

        val vm = create()
        showing(vm)
        advanceUntilIdle()
        vm.reload()
        advanceUntilIdle()
        coVerify(exactly = 2) { repository.likeToday(day, any()) }

        today.value = day.plusDays(1)
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.likeToday(day.plusDays(1), any()) }
        assertEquals(day.plusDays(1), vm.days.value!!.today)
    }
}
