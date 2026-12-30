package cloud.wafflecommons.pixelbrainreader.ui.meetings

import androidx.lifecycle.SavedStateHandle
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingPrepRepository
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingPrepResult
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.people.PeopleRepository
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultSession
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The prep's page follows the mode and screen-share safe while it's open (15.1's MT). */
@OptIn(ExperimentalCoroutinesApi::class)
class MeetingPrepViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val visible = MutableStateFlow(Visibility())
    private val repository: MeetingPrepRepository = mockk()
    private lateinit var viewModel: MeetingPrepViewModel

    private val entry = TimelineEntryEntity(
        id = "e", date = LocalDate.of(2026, 12, 29), time = LocalTime.of(10, 30), content = "[Work] Planning", googleEventId = "g"
    )

    private fun prep(workHidden: Boolean) =
        MeetingPrepResult(entry, "Planning", notes = emptyList(), decisions = emptyList(), workHidden = workHidden, workLabel = "Pro", projectRoot = null)

    private fun open(): MeetingPrepViewModel {
        val session = mockk<PrivateVaultSession>(relaxed = true)
        every { session.unlocked } returns MutableStateFlow(false)
        val people = mockk<PeopleRepository>(relaxed = true)
        every { people.people } returns MutableStateFlow(null)
        val preferences = mockk<UserPreferencesRepository>(relaxed = true)
        every { preferences.personLinks } returns flowOf(null)
        val modes = mockk<ModesRepository>()
        every { modes.visibility } returns visible
        coEvery { modes.currentVisibility() } answers { visible.value }
        return MeetingPrepViewModel(
            SavedStateHandle(mapOf("entry" to "e")), repository, people, session, mockk(), mockk(), preferences, mockk(), modes
        )
    }

    private fun shown(): MeetingPrepResult? = (viewModel.state.value as? MeetingPrepViewModel.PrepState.Ready)?.prep

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        viewModel.cancelAndAwait(dispatcher.scheduler)
        Dispatchers.resetMain()
    }

    @Test
    fun `an open page is read again when the screen starts and stops being shared, and when the mode changes`() = runTest(dispatcher) {
        coEvery { repository.prep("e") } returnsMany listOf(prep(false), prep(true), prep(false), prep(true))
        viewModel = open()
        backgroundScope.launch { viewModel.shared.collect { } }
        assertEquals(prep(false), shown())
        assertFalse(viewModel.shared.value)

        visible.value = Visibility(screenShareSafe = true)
        assertTrue(viewModel.shared.value)
        assertEquals(prep(true), shown())

        visible.value = Visibility()
        assertFalse(viewModel.shared.value)
        assertEquals(prep(false), shown())

        visible.value = Visibility(mode = ContextMode.PERSONAL)
        assertEquals(prep(true), shown())

        // Nothing it shows depends on this one: not read again.
        visible.value = Visibility(mode = ContextMode.OFF)
        coVerify(exactly = 4) { repository.prep("e") }
    }

    @Test
    fun `an open page keeps its meeting when a sync has replaced the day's lines, a new one says it is gone`() = runTest(dispatcher) {
        coEvery { repository.prep("e") } returnsMany listOf(prep(false), null)
        viewModel = open()
        visible.value = Visibility(screenShareSafe = true)
        assertEquals("the page itself hides what it holds", prep(false), shown())
        viewModel.cancelAndAwait(dispatcher.scheduler)

        coEvery { repository.prep("e") } returns null
        viewModel = open()
        assertEquals(MeetingPrepViewModel.PrepState.Gone, viewModel.state.value)
    }

    @Test
    fun `the note written while the screen is shared waits to be opened`() = runTest(dispatcher) {
        coEvery { repository.prep("e") } returns prep(false)
        coEvery { repository.writeMinutes(any()) } returns "10_Journal/Planning.md"
        val opened = mutableListOf<String>()
        viewModel = open()
        viewModel.writeMinutes(opened::add)
        assertEquals(listOf("10_Journal/Planning.md"), opened)
        assertNull(viewModel.written.value)

        visible.value = Visibility(screenShareSafe = true)
        viewModel.writeMinutes(opened::add)
        assertEquals("its name is the meeting's", 1, opened.size)
        assertEquals("10_Journal/Planning.md", viewModel.written.value)
    }
}
