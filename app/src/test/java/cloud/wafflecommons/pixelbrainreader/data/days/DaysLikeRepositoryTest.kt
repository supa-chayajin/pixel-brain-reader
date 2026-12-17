package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorTableSignature
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The reader's Days like this (13.6, the owner's answer of 2026-12-02): a past daily note's similar days. */
class DaysLikeRepositoryTest {

    private val today = LocalDate.of(2026, 12, 2)
    private val asked = today.minusDays(10)
    private val facts: DayFactsReader = mockk()
    private val store: RoomDayVectorStore = mockk()
    private val dao: DayVectorDao = mockk()
    private val engine: VectorSearchEngine = mockk(relaxed = true)
    private val modes: ModesRepository = mockk()
    private val repository = DaysLikeRepository(facts, store, dao, engine, modes)

    private fun row(day: LocalDate, variant: DayVariant, x: Float, y: Float) = StoredDayVector(day, variant, floatArrayOf(x, y))

    private fun stored(vararg rows: StoredDayVector) {
        coEvery { dao.signature() } returns DayVectorTableSignature(rows.size, 1L, rows.size.toLong())
        coEvery { store.all() } returns rows.toList()
        coEvery { facts.factsFor(any()) } answers { firstArg<Collection<LocalDate>>().associateWith { DayFacts(it) } }
    }

    @Test
    fun `a past day is compared through its stored vector, and the model never loads`() = runTest {
        stored(
            row(asked, DayVariant.PUBLIC, 1f, 0f),
            row(today.minusDays(3), DayVariant.PUBLIC, 0.9f, 0.1f),
            row(today.minusDays(20), DayVariant.PUBLIC, 0f, 1f),
            // A private vector counts only with the switch on and the journal open.
            row(today.minusDays(5), DayVariant.WITH_PRIVATE, 1f, 0f)
        )
        coEvery { facts.privateAllowed() } returns false

        val result = repository.likeDay(asked, today, Visibility())

        // The day itself and the one under the floor never come back.
        assertEquals(listOf(today.minusDays(3)), (result as DaysLikeResult.Found).days.map { it.day })
        coVerify(exactly = 0) { engine.embed(any()) }
    }

    @Test
    fun `an archived day comes back with its archived note, the one its row and Chat's chip open`() = runTest {
        val archived = today.minusDays(40)
        val path = "90_Archives/91_Journal/2026/10/$archived.md"
        stored(
            row(asked, DayVariant.PUBLIC, 1f, 0f),
            row(archived, DayVariant.PUBLIC, 0.9f, 0.1f)
        )
        coEvery { facts.factsFor(any()) } answers {
            firstArg<Collection<LocalDate>>().associateWith { if (it == archived) DayFacts(it, path = path) else DayFacts(it) }
        }
        coEvery { facts.privateAllowed() } returns false

        val result = repository.likeDay(asked, today, Visibility())

        assertEquals(listOf(path), (result as DaysLikeResult.Found).days.map { it.facts.path })
    }

    @Test
    fun `with private notes allowed, the day's private variant asks and the private days answer`() = runTest {
        stored(
            row(asked, DayVariant.PUBLIC, 0f, 1f),
            row(asked, DayVariant.WITH_PRIVATE, 1f, 0f),
            row(today.minusDays(5), DayVariant.WITH_PRIVATE, 1f, 0f)
        )
        coEvery { facts.privateAllowed() } returns true

        val result = repository.likeDay(asked, today, Visibility())

        assertEquals(listOf(today.minusDays(5)), (result as DaysLikeResult.Found).days.map { it.day })
    }

    @Test
    fun `a day without a vector, or nothing indexed yet, says the days appear once indexed`() = runTest {
        stored(row(today.minusDays(3), DayVariant.PUBLIC, 1f, 0f))
        coEvery { facts.factsFor(listOf(asked)) } returns mapOf(asked to DayFacts(asked, moodAverage = 3.0))
        coEvery { facts.privateAllowed() } returns false
        assertEquals(DaysLikeResult.NotIndexed, repository.likeDay(asked, today, Visibility()))

        stored()
        assertEquals(DaysLikeResult.NotIndexed, repository.likeDay(asked, today, Visibility()))
    }

    @Test
    fun `a day with nothing written says so, instead of waiting for a vector it never gets`() = runTest {
        stored(row(today.minusDays(3), DayVariant.PUBLIC, 1f, 0f))
        coEvery { facts.privateAllowed() } returns false
        assertEquals(DaysLikeResult.NothingWritten, repository.likeDay(asked, today, Visibility()))
    }

    @Test
    fun `no day over the floor is an empty answer, not a wait`() = runTest {
        stored(row(asked, DayVariant.PUBLIC, 1f, 0f), row(today.minusDays(3), DayVariant.PUBLIC, 0f, 1f))
        coEvery { facts.privateAllowed() } returns false

        assertEquals(DaysLikeResult.Found(emptyList()), repository.likeDay(asked, today, Visibility()))
    }
}
