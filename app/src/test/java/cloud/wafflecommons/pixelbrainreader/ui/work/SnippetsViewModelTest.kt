package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.work.RunbookRun
import cloud.wafflecommons.pixelbrainreader.data.work.RunbookRuns
import cloud.wafflecommons.pixelbrainreader.data.work.Runbooks
import cloud.wafflecommons.pixelbrainreader.data.work.SnippetRepository
import cloud.wafflecommons.pixelbrainreader.data.work.StepResult
import cloud.wafflecommons.pixelbrainreader.data.work.StepStatus
import cloud.wafflecommons.pixelbrainreader.data.work.WorkNote
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime

/** A runbook opens where it was left until its incident log is written (15.1's KT). */
@OptIn(ExperimentalCoroutinesApi::class)
class SnippetsViewModelTest {

    private val repository = mockk<SnippetRepository>()
    private val runs = RunbookRuns()
    private val store = ViewModelStore()
    private val opened = mutableListOf<String>()
    private val said = mutableListOf<String>()
    private val say: (String) -> Unit = { said += it }

    private val runbook = WorkNote.from(PATH, TEXT)
    private val steps = Runbooks.steps(PATH, TEXT)
    private val started = LocalDateTime.of(2026, 12, 29, 14, 5)
    private val run = RunbookRun(started, results = listOf(StepResult(steps[0], StepStatus.DONE, started, "Port 80")), notes = "It was slow")

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    /** The runbook's page opened (again): one of its own each time, the one before closed. */
    private fun page() = SnippetsViewModel(repository, runs).also { store.put("runbook", it) }

    private fun finish(page: SnippetsViewModel) = page.finish(runbook, run, say) { opened += it }

    @Test
    fun `left before the end, the run is found again`() {
        page().played(PATH, steps, run)

        assertEquals(run, page().unfinished(PATH, steps))
    }

    @Test
    fun `its incident log written, the run is forgotten and the log opens`() {
        coEvery { repository.writeIncident(any(), any(), any(), any()) } returns LOG
        val page = page()
        page.played(PATH, steps, run)

        finish(page)

        coVerify(exactly = 1) { repository.writeIncident(runbook, started, run.results, "It was slow") }
        assertEquals(listOf(LOG), opened)
        assertNull(page.unfinished(PATH, steps))
        assertTrue(said.isEmpty())
    }

    @Test
    fun `not written, the run is kept and the page says it`() {
        coEvery { repository.writeIncident(any(), any(), any(), any()) } throws IOException("disk")
        val page = page()
        page.played(PATH, steps, run)

        finish(page)

        assertEquals("Couldn't write the incident log: disk", runBlocking { withTimeout(5_000) { page.messages.first() } })
        assertEquals(run, page.unfinished(PATH, steps))
        assertEquals("it can be asked again", false, page.writing.value)
        assertTrue(opened.isEmpty() && said.isEmpty())
    }

    @Test
    fun `its page closed meanwhile, the log is written and said, never opened over another page`() {
        val written = CompletableDeferred<String>()
        coEvery { repository.writeIncident(any(), any(), any(), any()) } coAnswers { written.await() }
        val page = page()
        page.played(PATH, steps, run)
        finish(page)

        store.clear()
        written.complete(LOG)

        assertEquals(listOf("Your incident log is written: Incident Restart.md"), said)
        assertTrue(opened.isEmpty())
        assertNull(runs.of(PATH, steps))
    }

    @Test
    fun `asked twice, the log is written once`() {
        val written = CompletableDeferred<String>()
        coEvery { repository.writeIncident(any(), any(), any(), any()) } coAnswers { written.await() }
        val page = page()

        finish(page)
        finish(page)
        written.complete(LOG)

        coVerify(exactly = 1) { repository.writeIncident(any(), any(), any(), any()) }
        assertEquals(listOf(LOG), opened)
    }

    @Test
    fun `the page says where the run goes on, and since when`() {
        val today = LocalDate.of(2026, 12, 29)
        val line = resumedLine(run, steps.size, today)
        assertTrue(line, line.startsWith("Resumed at step 2 of 2, started at "))

        val over = resumedLine(run.copy(results = run.results + run.results), steps.size, today.plusDays(1))
        assertTrue(over, over.startsWith("Resumed with every step played, started on "))
    }

    private companion object {
        const val PATH = "40_Resources/Runbooks/Restart.md"
        const val LOG = "00_Inbox/Incident Restart.md"
        const val TEXT = "# Restart\n\n## Stop the server\n\nWait for it.\n\n## Start it again\n"
    }
}
