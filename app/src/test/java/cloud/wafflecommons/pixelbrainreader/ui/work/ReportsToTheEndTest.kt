package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceRepository
import cloud.wafflecommons.pixelbrainreader.data.work.LeaveRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/**
 * A report, a handover or a briefing being written survives its page (15.0): a tap on another tab closes
 * what was opened over Daily, and used to stop the writing with it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportsToTheEndTest {

    private val modes = mockk<ModesRepository> { every { visibility } returns MutableStateFlow(mockk<Visibility>()) }
    private val evidence = mockk<EvidenceRepository>()
    private val leave = mockk<LeaveRepository>()
    private val store = ViewModelStore()

    /** The path written, once it is. */
    private val written = CompletableDeferred<String>()
    private val opened = mutableListOf<String>()
    private val said = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { evidence.write(any(), any(), any()) } coAnswers { written.await() }
        coEvery { leave.createHandover(any(), any(), any(), any()) } coAnswers { written.await() }
    }

    @After
    fun tearDown() {
        written.cancel()
        store.clear()
        Dispatchers.resetMain()
    }

    private fun <T : ViewModel> page(viewModel: T): T = viewModel.also { store.put("page", it) }

    private fun report() = page(EvidenceViewModel(evidence, mockk(), modes))

    private fun leavePage() = page(LeaveViewModel(leave, modes, mockk()))

    private fun LeaveViewModel.handover() =
        createHandover("10_Work", LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3), withSummary = true, open = { opened += it }, say = { said += it })

    @Test
    fun `the report opens while its page is there`() {
        report().write(withSummary = true, open = { opened += it }, say = { said += it })

        written.complete("00_Inbox/Report.md")

        assertEquals(listOf("00_Inbox/Report.md"), opened)
        assertTrue(said.isEmpty())
    }

    @Test
    fun `its page closed meanwhile, the report is written and said, never opened over another page`() {
        report().write(withSummary = true, open = { opened += it }, say = { said += it })
        store.clear()
        assertTrue(said.isEmpty())

        written.complete("00_Inbox/Report.md")

        assertEquals(listOf("Your report is written: Report.md"), said)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `a report that fails after its page closed is said`() {
        report().write(withSummary = true, open = { opened += it }, say = { said += it })
        store.clear()

        written.completeExceptionally(IOException("disk"))

        assertEquals(listOf("Couldn't write the report: disk"), said)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `a handover, the same`() {
        leavePage().handover()
        store.clear()

        written.complete("00_Inbox/Handover.md")

        assertEquals(listOf("Your handover is written: Handover.md"), said)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `the handover opens while its page is there`() {
        leavePage().handover()

        written.complete("00_Inbox/Handover.md")

        assertEquals(listOf("00_Inbox/Handover.md"), opened)
        assertTrue(said.isEmpty())
    }
}
