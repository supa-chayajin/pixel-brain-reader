package cloud.wafflecommons.pixelbrainreader.data.daily

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** [DueTodayRepository.dueFlow] (15.0): what's due as it changes, without reading every note at each save. */
@OptIn(ExperimentalCoroutinesApi::class)
class DueTodayRepositoryTest {

    private val today = LocalDate.of(2026, 12, 26)
    private val signature = MutableStateFlow("2:10:15")
    private val contents = mockk<FileContentDao>()
    private val files = mockk<FileDao> { every { notesSignatureFlow() } returns signature }
    private val chores = mockk<ChoreRepository> {
        every { getAllChoresStream() } returns flowOf(emptyList())
        every { getAllRoomsStream() } returns flowOf(emptyList())
    }
    private val repository = DueTodayRepository(contents, chores, files)

    private fun note(vararg actions: String) = listOf(
        PathContent("Garden.md", "# Garden\n\n" + actions.joinToString("\n") { "- [ ] @moi $it 📅 2026-12-20" })
    )

    init {
        coEvery { contents.contentsUnder("") } returns note("Call the bank")
    }

    /** Lets a read on the I/O threads come back, without the clock of the test moving. */
    private fun TestScope.settle(until: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            runCurrent()
            if (until()) return
            Thread.sleep(5)
        }
    }

    @Test
    fun `the first answer comes at once, and the next hello's from the last read`() = runTest {
        assertEquals(listOf("Call the bank"), repository.dueFlow(today, Visibility()).first().map { it.text })
        assertEquals(listOf("Call the bank"), repository.dueFlow(today, Visibility()).first().map { it.text })

        assertEquals(0L, testScheduler.currentTime)
        coVerify(exactly = 1) { contents.contentsUnder("") }
    }

    @Test
    fun `another day or another mode is read again`() = runTest {
        repository.dueFlow(today, Visibility()).first()
        repository.dueFlow(today.plusDays(1), Visibility()).first()
        repository.dueFlow(today.plusDays(1), Visibility(screenShareSafe = true)).first()

        coVerify(exactly = 3) { contents.contentsUnder("") }
    }

    @Test
    fun `a burst of saves is one read, once it has settled`() = runTest {
        val seen = mutableListOf<List<String>>()
        val follow = launch { repository.dueFlow(today, Visibility()).collect { items -> seen += items.map { it.text } } }
        settle { seen.size == 1 }

        coEvery { contents.contentsUnder("") } returns note("Call the bank", "Water the plants")
        repeat(4) {
            signature.value = "2:1$it:2$it"
            advanceTimeBy(5_000)
        }
        coVerify(exactly = 1) { contents.contentsUnder("") }

        advanceTimeBy(15_000)
        settle { seen.size == 2 }
        coVerify(exactly = 2) { contents.contentsUnder("") }
        assertEquals(listOf("Call the bank", "Water the plants"), seen.last())
        follow.cancel()
    }
}
