package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyMoodData
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodSummary
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import cloud.wafflecommons.pixelbrainreader.ui.utils.UiEvent
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalCoroutinesApi::class)
class MoodViewModelTest {

    private val repository: MoodRepository = mockk(relaxed = true)
    private val moodTagRepository: MoodTagRepository = mockk(relaxed = true)
    private val appClock: AppClock = mockk(relaxed = true)
    private val emojiSet = MutableStateFlow<MoodEmojiSet>(MoodEmojiSets.CLASSIC)
    private val gamificationPreferences: GamificationPreferences = mockk(relaxed = true)
    private val todayFlow = MutableStateFlow(LocalDate.of(2026, 1, 4))
    private lateinit var viewModel: MoodViewModel
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { appClock.today } returns todayFlow
        every { moodTagRepository.tags } returns MutableStateFlow(listOf(MoodTag("Work"), MoodTag("Sport", "fitness_center")))
        every { moodTagRepository.aliases } returns MutableStateFlow(emptyMap())
        every { gamificationPreferences.moodEmojiSetFlow } returns emojiSet
        every { gamificationPreferences.moodScoreWordsFlow } returns flowOf(MoodScoreWords.DEFAULT)
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) viewModel.cancelAndAwait()
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    private fun newViewModel() = MoodViewModel(repository, moodTagRepository, appClock, gamificationPreferences).also { viewModel = it }

    @Test
    fun loadMood_UpdatesState() = runTest {
        val date = LocalDate.of(2026, 1, 4)
        val mockData = DailyMoodData(date.toString(), emptyList(), MoodSummary(4.0, "🙂"))
        every { repository.getDailyMood(any()) } returns flowOf(mockData)

        val vm = newViewModel()
        vm.loadMood(date)
        advanceUntilIdle()

        assertEquals(mockData, vm.uiState.value.moodData)
        verify { repository.getDailyMood(date) }
    }

    @Test
    fun addMoodEntry_SavesTheFaceOfTheDevicesEmojiSet() = runTest {
        every { repository.getDailyMood(any()) } returns flowOf(null)
        coEvery { repository.addEntry(any(), any()) } just Runs
        emojiSet.value = MoodEmojiSets.byId("weather")

        val vm = newViewModel()
        vm.addMoodEntry(5, emptyList(), "", LocalDateTime.of(2026, 1, 4, 9, 0))
        advanceUntilIdle()

        coVerify { repository.addEntry(LocalDate.of(2026, 1, 4), match { it.label == "☀️" && it.score == 5 && it.time == "09:00" }) }
        assertEquals(MoodEmojiSets.byId("weather"), vm.emojiSet.value)
    }

    @Test
    fun addMoodEntry_HandsTheMoodMeterPartToTheWriter() = runTest {
        every { repository.getDailyMood(any()) } returns flowOf(null)
        coEvery { repository.addEntry(any(), any()) } just Runs

        val vm = newViewModel()
        vm.addMoodEntry(3, emptyList(), "", LocalDateTime.of(2026, 1, 4, 9, 0), MoodMeterChoice(MoodEnergy.LOW, MoodQuadrant.DRAINED, listOf("empty")))
        advanceUntilIdle()

        coVerify { repository.addEntry(any(), match { it.energy == "low" && it.quadrant == "drained" && it.feelings == listOf("empty") }) }
    }

    @Test
    fun addMoodEntry_WithoutAMomentTakesTheTimeAtTheCall() = runTest {
        every { repository.getDailyMood(any()) } returns flowOf(null)
        coEvery { repository.addEntry(any(), any()) } just Runs
        val vm = newViewModel()
        val events = mutableListOf<UiEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiEvent.toList(events) }
        val minute = DateTimeFormatter.ofPattern("HH:mm")

        val before = LocalDateTime.now()
        vm.addMoodEntry(4, listOf("Work"), "", null)
        advanceUntilIdle()
        val after = LocalDateTime.now()

        coVerify {
            repository.addEntry(
                match { it == before.toLocalDate() || it == after.toLocalDate() },
                match { it.score == 4 && it.time in setOf(before.format(minute), after.format(minute)) && it.activities == listOf("Work") }
            )
        }
        assertEquals(listOf<UiEvent>(UiEvent.ShowToast("Check-in saved")), events)
    }

    @Test
    fun addMoodEntry_RefusesAFutureMoment() = runTest {
        every { repository.getDailyMood(any()) } returns flowOf(null)
        val vm = newViewModel()
        val events = mutableListOf<UiEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiEvent.toList(events) }

        vm.addMoodEntry(3, emptyList(), "", LocalDateTime.now().plusHours(2))
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.addEntry(any(), any()) }
        assertTrue(events.contains(UiEvent.ShowToast("Pick a time that has passed")))
    }

    @Test
    fun addMoodEntry_SaysPlainlyWhenItCantSave() = runTest {
        every { repository.getDailyMood(any()) } returns flowOf(null)
        coEvery { repository.addEntry(any(), any()) } throws java.io.IOException("disk full at /some/path")
        val vm = newViewModel()
        val events = mutableListOf<UiEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiEvent.toList(events) }

        vm.addMoodEntry(2, emptyList(), "", LocalDateTime.of(2026, 1, 4, 9, 0))
        advanceUntilIdle()

        // No emoji, no exception text.
        assertEquals(listOf<UiEvent>(UiEvent.ShowToast("Couldn't save the check-in")), events)
    }

    @Test
    fun selectDate_UpdatesState() = runTest {
        val date = LocalDate.of(2026, 1, 5)
        every { repository.getDailyMood(any()) } returns flowOf(null)

        val vm = newViewModel()
        vm.selectDate(date)
        advanceUntilIdle()

        assertEquals(date, vm.uiState.value.selectedDate)
        verify { repository.getDailyMood(date) }
    }
}
