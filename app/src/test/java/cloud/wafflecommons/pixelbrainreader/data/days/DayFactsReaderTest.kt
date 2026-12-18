package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** DA (15.0): the days' facts come from the live daily notes and the archived ones, each from its own note. */
class DayFactsReaderTest {

    private val today = LocalDate.of(2026, 12, 17)
    private val live = LocalDate.of(2026, 12, 10)
    private val archived = LocalDate.of(2025, 10, 18)
    private val nowhere = LocalDate.of(2025, 10, 19)
    private val archivedPath = "90_Archives/91_Journal/2025/10/2025-10-18.md"

    private val dao: FileContentDao = mockk(relaxed = true) {
        coEvery { contentsUnder(any()) } returns emptyList()
        coEvery { pathsUnder(any()) } returns emptyList()
        coEvery { getContent(any()) } returns null
    }

    // Every other part (moods, health, games, work folders, private notes) is guarded: relaxed mocks leave it out.
    private val reader = DayFactsReader(
        fileContentDao = dao,
        moodRepository = mockk(relaxed = true),
        moodTagRepository = mockk(relaxed = true),
        healthMetricsRepository = mockk(relaxed = true),
        gamesRepository = mockk(relaxed = true),
        modesRepository = mockk(relaxed = true),
        dashboardDao = mockk(relaxed = true),
        gratitudeDao = mockk(relaxed = true),
        scratchDao = mockk(relaxed = true),
        userPreferences = mockk(relaxed = true),
        privateVaultSession = mockk(relaxed = true),
        cryptoManager = mockk(relaxed = true),
        safeFileProvider = mockk(relaxed = true)
    )

    /** A daily note whose Journal section holds one open task, as the app burns it. */
    private fun journal(task: String) = "## 📓 Journal\n- [ ] $task\n"

    @Test
    fun `the past days come from both folders, one note per day, the live one first`() = runTest {
        coEvery { dao.contentsUnder("10_Journal/") } returns listOf(
            PathContent("10_Journal/$live.md", journal("live")),
            PathContent("10_Journal/Weekly/2026-W50.md", "# week"),
            // Today is never a past day.
            PathContent("10_Journal/$today.md", journal("today"))
        )
        coEvery { dao.contentsUnder("90_Archives/91_Journal/") } returns listOf(
            PathContent(archivedPath, journal("archived")),
            PathContent("90_Archives/91_Journal/2026/12/$live.md", journal("an older copy")),
            PathContent("90_Archives/91_Journal/2025/10/Notes.md", "# notes")
        )

        val days = reader.pastDays(today)

        assertEquals(listOf(live, archived), days.map { it.day })
        assertEquals(listOf("10_Journal/$live.md", archivedPath), days.map { it.path })
        // Each day's writing is its own note's: the live note's, never the archive's older copy.
        assertEquals(listOf(listOf("live"), listOf("archived")), days.map { it.note.tasks })
    }

    @Test
    fun `an archived day's facts carry its archived note, a day without a note the live path`() = runTest {
        coEvery { dao.getContent("10_Journal/$live.md") } returns journal("live")
        coEvery { dao.pathsUnder("90_Archives/91_Journal/") } returns listOf(archivedPath, "90_Archives/91_Journal/2025/10/Notes.md")
        coEvery { dao.getContent(archivedPath) } returns journal("archived")

        val facts = reader.factsFor(listOf(live, archived, nowhere))

        assertEquals("10_Journal/$live.md", facts.getValue(live).path)
        assertEquals(archivedPath, facts.getValue(archived).path)
        assertEquals("10_Journal/$nowhere.md", facts.getValue(nowhere).path)
        assertEquals(listOf("live"), facts.getValue(live).note.tasks)
        assertEquals(listOf("archived"), facts.getValue(archived).note.tasks)
        assertEquals(emptyList<String>(), facts.getValue(nowhere).note.tasks)
    }

    @Test
    fun `the archive is listed only when a day isn't live`() = runTest {
        coEvery { dao.getContent("10_Journal/$live.md") } returns journal("live")

        reader.factsFor(listOf(live))

        coVerify(exactly = 0) { dao.pathsUnder("90_Archives/91_Journal/") }
    }
}
