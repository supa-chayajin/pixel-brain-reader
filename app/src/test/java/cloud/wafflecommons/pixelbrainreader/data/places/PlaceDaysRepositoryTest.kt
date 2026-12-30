package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.ai.AskedTime
import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.days.DayFactsReader
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** The days spent in each place (15.0's EC): read from the daily notes and today's board, for Wrapped and Chat. */
class PlaceDaysRepositoryTest {

    private val today = LocalDate.of(2026, 12, 19)
    private val contents: FileContentDao = mockk()
    private val dashboard: DailyDashboardRepository = mockk()
    private val facts: DayFactsReader = mockk()
    private val modes: ModesRepository = mockk()
    private val visibility = MutableStateFlow(Visibility())

    private fun note(vararg places: String) =
        "---\ndate: x\nplaces:\n" + places.joinToString("") { "  - \"$it\"\n" } + "---\n\n# Day\n"

    private val repository = PlaceDaysRepository(contents, dashboard, facts, modes)

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        every { modes.visibility } returns visibility
        val listing = listOf(
            PathContent("10_Journal/2026-03-01.md", note("Tokyo · Shibuya")),
            // A day archived AND live: the live note wins (R21).
            PathContent("90_Archives/91_Journal/2026/04/2026-04-02.md", note("Nantes")),
            PathContent("10_Journal/2026-04-02.md", note("Kyoto")),
            // A note that only mentions the word, and today's stale note.
            PathContent("20_Projects/Trip.md", "places: everywhere"),
            PathContent("10_Journal/2026-12-19.md", note("Lyon"))
        )
        // As the query does: the rows whose path runs from low (included) to high (excluded).
        coEvery { contents.contentsContainingBetween(any(), any(), "places:") } answers {
            val low = firstArg<String>()
            val high = secondArg<String>()
            listing.filter { it.path >= low && it.path < high }
        }
        coEvery { contents.pathsUnder("10_Journal/") } returns
            listOf("10_Journal/2026-03-01.md", "10_Journal/2026-04-02.md", "10_Journal/2026-05-05.md", "10_Journal/2026-12-19.md")
        coEvery { contents.pathsUnder("90_Archives/91_Journal/") } returns listOf("90_Archives/91_Journal/2026/04/2026-04-02.md")
        every { dashboard.getDashboard(today) } returns flowOf(DailyDashboardEntity(date = today, places = "Paris\nParis · Le Marais"))
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `each day's places from its daily note, the live one first, and today's from the board`() = runTest {
        assertEquals(
            mapOf(
                LocalDate.of(2026, 3, 1) to listOf("Tokyo · Shibuya"),
                LocalDate.of(2026, 4, 2) to listOf("Kyoto"),
                today to listOf("Paris", "Paris · Le Marais")
            ),
            repository.placesByDay(null, today, today, Visibility())
        )
        // A range leaves the other days out; a day without a board keeps its note's places.
        every { dashboard.getDashboard(today) } returns flowOf(null)
        assertEquals(
            mapOf(LocalDate.of(2026, 4, 2) to listOf("Kyoto"), today to listOf("Lyon")),
            repository.placesByDay(LocalDate.of(2026, 4, 1), today, today, Visibility())
        )
    }

    @Test
    fun `only the daily folders' notes are read, each as a range on the path`() = runTest {
        repository.placesByDay(null, today, today, Visibility())
        // '0' follows '/': every path under the folder, and nothing past it.
        coVerify(exactly = 1) { contents.contentsContainingBetween("10_Journal/", "10_Journal0", "places:") }
        coVerify(exactly = 1) {
            contents.contentsContainingBetween("90_Archives/91_Journal/", "90_Archives/91_Journal0", "places:")
        }
        coVerify(exactly = 2) { contents.contentsContainingBetween(any(), any(), any()) }
        assertTrue("10_Journal/" < "10_Journal/zz.md" && "10_Journal/zz.md" < "10_Journal0" && "10_JournalA" > "10_Journal0")
    }

    @Test
    fun `a place removed from today's board is gone before the burn`() = runTest {
        every { dashboard.getDashboard(today) } returns flowOf(DailyDashboardEntity(date = today, places = ""))
        assertTrue(today !in repository.placesByDay(null, today, today, Visibility()))
    }

    @Test
    fun `no place question under screen-share safe, nor on a device whose AI is off`() = runTest {
        assertEquals("Tokyo", repository.match("what was I thinking in Tokyo?", today)?.place)

        visibility.value = Visibility(screenShareSafe = true)
        assertNull(repository.match("what was I thinking in Tokyo?", today))

        visibility.value = Visibility()
        VaultWriteGate.readOnly = true
        assertNull(repository.match("what was I thinking in Tokyo?", today))
        // One read per daily folder, for the first question only.
        coVerify(exactly = 2) { contents.contentsContainingBetween(any(), any(), any()) }
    }

    @Test
    fun `a question that isn't about my own time there never reads the notes' text (R46)`() = runTest {
        assertNull(repository.match("Who's my dentist in Tokyo?", today))
        assertNull(repository.match("Quel est mon dentiste à Paris ?", today))
        coVerify(exactly = 0) { contents.contentsContainingBetween(any(), any(), any()) }
    }

    @Test
    fun `a month named keeps its days alone, none when the notes have none there (CM)`() = runTest {
        val march = LocalDate.of(2026, 3, 1)
        assertEquals(listOf(march), repository.match("What did I do in Tokyo in March?", today)?.days)
        assertEquals(AskedTime(2026, 3), repository.match("J'ai fait quoi à Tokyo en mars ?", today)?.asked)
        assertEquals("a year too, begun before the first place kept", listOf(march), repository.match("What did I do in Tokyo in 2026?", today)?.days)

        val may = repository.match("What did I do in Tokyo in May?", today)!!
        assertEquals("Tokyo", may.place)
        assertTrue("no day there that month", may.days.isEmpty())
        assertNull("no month asked", repository.match("What did I do in Tokyo?", today)!!.asked)
    }

    @Test
    fun `a month from before the notes kept places asks the notes (CM)`() = runTest {
        // The first place kept is on 1 March 2026: nothing says where I was in February, or in 2025.
        assertNull(repository.match("What did I do in Tokyo in February?", today))
        assertNull(repository.match("J'ai fait quoi à Tokyo en 2025 ?", today))
    }

    @Test
    fun `the context reads the latest days, today from its board, and keeps their notes as the sources`() = runTest {
        val match = repository.match("Mes journées à Paris ?", today)!!
        val march = LocalDate.of(2026, 3, 1)
        coEvery { facts.factsFor(emptyList()) } returns emptyMap()
        coEvery { facts.todayFacts(today) } returns DayFacts(today)

        val found = repository.chatContext(match, today)!!

        assertEquals("Paris", found.place)
        assertEquals(listOf("10_Journal/2026-12-19.md"), found.sources)
        assertTrue(found.context, found.context.startsWith("[Journée du samedi 19 décembre 2026 — Paris, Paris · Le Marais]"))

        // A past day through its facts (an archived note is a source as it is).
        val tokyo = repository.match("what did I do in Shibuya?", today)!!
        coEvery { facts.factsFor(listOf(march)) } returns mapOf(march to DayFacts(march, path = "90_Archives/91_Journal/2026/03/2026-03-01.md"))
        assertEquals(listOf("90_Archives/91_Journal/2026/03/2026-03-01.md"), repository.chatContext(tokyo, today)?.sources)
    }
}
