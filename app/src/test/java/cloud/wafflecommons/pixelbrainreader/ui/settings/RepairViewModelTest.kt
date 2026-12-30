package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultListFile
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Repair's two tools say what they came to wherever the owner is (15.1's SR). */
@OptIn(ExperimentalCoroutinesApi::class)
class RepairViewModelTest {

    /** The tool's work, until it ends. */
    private val ended = CompletableDeferred<Unit>()
    private val habits = mockk<HabitRepository> {
        coEvery { syncWithFileSystem() } coAnswers { ended.await() }
        coEvery { performBulkConfigSync() } coAnswers {
            ended.await()
            listOf(VaultListFile.CHORES)
        }
    }
    private val chores = mockk<ChoreRepository> { coEvery { syncWithFileSystem() } returns Unit }
    private val store = ViewModelStore()
    private val said = mutableListOf<String>()

    /** The chores left as they are, as the page says it. */
    private val choresLeft = writeBackMessage(WriteBackOutcome.Done(listOf(VaultListFile.CHORES)))

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        ended.cancel()
        store.clear()
        Dispatchers.resetMain()
    }

    private fun page() = RepairViewModel(habits, chores).also { store.put("page", it) }

    @Test
    fun `while its page is open, the page says it`() = runTest {
        val page = page()
        page.reload { said += it }
        assertTrue(page.running.value)

        ended.complete(Unit)

        assertEquals(RepairResult("Reloaded habits, rooms and chores from the vault."), page.results.first())
        assertFalse(page.running.value)

        page.writeBack { said += it }
        assertEquals("long enough to be read: it asks for a reload first", RepairResult(choresLeft, long = true), page.results.first())
        assertTrue(said.isEmpty())
    }

    @Test
    fun `its page closed meanwhile, a reload is said`() {
        page().reload { said += it }
        store.clear()
        assertTrue(said.isEmpty())

        ended.complete(Unit)

        assertEquals(listOf("Reloaded habits, rooms and chores from the vault."), said)
    }

    @Test
    fun `its page closed meanwhile, a tool that fails is said`() {
        page().writeBack { said += it }
        store.clear()

        ended.completeExceptionally(IOException("disk"))

        assertEquals(listOf("Writing back failed."), said)
    }

    @Test
    fun `its page closed meanwhile, what a write-back left alone is said`() {
        page().writeBack { said += it }
        store.clear()

        ended.complete(Unit)

        assertEquals(listOf(choresLeft), said)
    }
}
