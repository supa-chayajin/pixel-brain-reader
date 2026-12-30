package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffRepository
import cloud.wafflecommons.pixelbrainreader.data.work.HandoffDraft
import cloud.wafflecommons.pixelbrainreader.data.work.HandoffDrafts
import cloud.wafflecommons.pixelbrainreader.data.work.HandoffPlace
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** The hand-off composer keeps what was typed until it is sent (15.0: a tap on a tab closes it over Daily). */
@OptIn(ExperimentalCoroutinesApi::class)
class HandoffViewModelTest {

    private val projects = mockk<ProjectRepository> { coEvery { projects() } returns emptyList() }
    private val handoffs = mockk<DeskHandoffRepository> { coEvery { add(any(), any(), any(), any()) } returns Unit }
    private val drafts = HandoffDrafts()
    private val store = ViewModelStore()
    private var sent = 0

    /** What was said over whatever is on screen, once the composer had closed. */
    private val said = mutableListOf<String>()
    private val say: (String) -> Unit = { said += it }

    private val project = mockk<ProjectSummary> {
        every { root } returns ROOT
        every { title } returns "A project"
    }
    private val place = HandoffPlace(ROOT, "")

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    /** The composer opened (again): a page of its own each time. */
    private fun composer() = HandoffViewModel(projects, handoffs, drafts).also { store.put("composer", it) }

    @Test
    fun `what was typed is found again where it was typed, and nowhere else`() {
        composer().typed(place, HandoffDraft(ROOT, "question", "Which of the two?"))

        val again = composer()

        assertEquals(HandoffDraft(ROOT, "question", "Which of the two?"), again.unsent(place))
        assertNull(again.unsent(HandoffPlace(null, "")))
        assertNull(again.unsent(HandoffPlace(ROOT, "[[A note]]")))
    }

    @Test
    fun `only what was given, or nothing at all, is no draft`() {
        val given = HandoffPlace(ROOT, "question: [[A game]] — ")
        val composer = composer()

        composer.typed(given, HandoffDraft(ROOT, "question", "[[A game]] — why?"))
        composer.typed(given, HandoffDraft(ROOT, "question", "[[A game]] — "))
        assertNull(composer.unsent(given))

        composer.typed(place, HandoffDraft(ROOT, null, "Something"))
        composer.typed(place, HandoffDraft(ROOT, null, "  "))
        assertNull(composer.unsent(place))
    }

    @Test
    fun `sent, it is forgotten`() {
        val composer = composer()
        composer.typed(place, HandoffDraft(ROOT, "tâche", "Read the log"))

        composer.send(place, project, "tâche", "Read the log", say) { sent++ }

        coVerify(exactly = 1) { handoffs.add(ROOT, "A project", "tâche: Read the log", any()) }
        assertEquals(1, sent)
        assertNull(composer.unsent(place))
    }

    @Test
    fun `not saved, it is kept`() {
        coEvery { handoffs.add(any(), any(), any(), any()) } throws IOException("disk")
        val composer = composer()
        composer.typed(place, HandoffDraft(ROOT, null, "Read the log"))

        composer.send(place, project, null, "Read the log", say) { sent++ }

        assertEquals(0, sent)
        assertEquals("Read the log", composer.unsent(place)?.text)
        assertEquals("the composer says it", emptyList<String>(), said)
    }

    @Test
    fun `its page closed while it is saved, it is saved all the same and closes no other page`() {
        val saved = CompletableDeferred<Unit>()
        coEvery { handoffs.add(any(), any(), any(), any()) } coAnswers { saved.await() }
        val composer = composer()
        composer.typed(place, HandoffDraft(ROOT, null, "Read the log"))
        composer.send(place, project, null, "Read the log", say) { sent++ }

        store.clear()
        saved.complete(Unit)

        assertEquals(0, sent)
        assertNull(drafts.of(place))
    }

    @Test
    fun `its page closed while it is saved, one that fails is said and kept (15_1's SR)`() {
        val saved = CompletableDeferred<Unit>()
        coEvery { handoffs.add(any(), any(), any(), any()) } coAnswers { saved.await() }
        val composer = composer()
        composer.typed(place, HandoffDraft(ROOT, null, "Read the log"))
        composer.send(place, project, null, "Read the log", say) { sent++ }

        store.clear()
        saved.completeExceptionally(IOException("disk"))

        assertEquals(listOf("Couldn't save the hand-off: disk"), said)
        assertEquals("Read the log", drafts.of(place)?.text)
    }

    private companion object {
        const val ROOT = "20_Projects/a_project"
    }
}
