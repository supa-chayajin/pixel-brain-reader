package cloud.wafflecommons.pixelbrainreader.data.meetings

import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.search.FullTextHit
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MeetingRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** What a meeting's page shows of its prep, and what its note gets (15.1's MT): the shared screen shortens the first alone. */
class MeetingPrepRepositoryTest {

    private val day = LocalDate.of(2026, 12, 29)
    private val entry = TimelineEntryEntity(id = "e", date = day, time = LocalTime.of(10, 30), content = "[Work] Planning", googleEventId = "g")
    private val work = "20_Projects/21_Work/Planning.md"
    private var rule = Visibility(mode = ContextMode.WORK, workFolders = listOf("20_Projects/21_Work"))
    private val files = mutableMapOf("30_Areas/Planning.md" to "# Planning\n\n## Ordre du jour\n")

    private val vectors = mockk<VectorSearchEngine> { coEvery { search(any(), any(), any(), any()) } returns emptyList() }

    private fun repository(): MeetingPrepRepository {
        val dao = mockk<DailyDashboardDao> { coEvery { getTimelineEntry("e") } returns entry }
        val discovery = mockk<VaultDiscoveryRepository> { coEvery { fullTextHits(any(), any(), any()) } returns listOf(FullTextHit(work, 1.0, "the plan")) }
        val log = mockk<MissionLogRepository> {
            coEvery { entriesBetween(any(), any()) } returns listOf(LogEntry(day.minusDays(3).atTime(9, 0), LogKind.DECISION, "Planning stays on Tuesdays"))
        }
        val modes = mockk<ModesRepository> { coEvery { currentVisibility() } answers { rule } }
        val fileRepository = mockk<FileRepository> {
            coEvery { readFile(any()) } answers { files[firstArg()] }
            coEvery { saveFileLocally(any(), any()) } answers { files[firstArg()] = secondArg() }
        }
        val meetings = mockk<MeetingRepository> { coEvery { create(any(), any(), any(), any(), any()) } returns "30_Areas/Planning.md" }
        val clock = mockk<AppClock> { every { today } returns MutableStateFlow(day) }
        return MeetingPrepRepository(
            dao, mockk(relaxed = true), discovery, vectors, log, mockk<ProjectRepository> { coEvery { projects() } returns emptyList() },
            modes, fileRepository, meetings, clock
        )
    }

    @Before
    fun setUp() = VaultWriteGate.follow(DeviceKind.PHONE)

    @After
    fun tearDown() = VaultWriteGate.follow(DeviceKind.PHONE)

    @Test
    fun `a note written while the screen is shared holds the notes and decisions the page hides`() = runTest {
        rule = rule.copy(screenShareSafe = true)
        val shown = repository().prep("e")!!
        assertTrue("the shared screen's page", shown.notes.isEmpty() && shown.decisions.isEmpty())

        repository().writeMinutes(shown)
        val note = files.getValue("30_Areas/Planning.md")
        assertTrue(note, note.contains("[[${work.removeSuffix(".md")}]]") && note.contains("Planning stays on Tuesdays"))
    }

    @Test
    fun `outside Work mode the note follows the mode's rule, shared or not`() = runTest {
        for (shared in listOf(false, true)) {
            files["30_Areas/Planning.md"] = "# Planning\n\n## Ordre du jour\n"
            rule = Visibility(mode = ContextMode.PERSONAL, workFolders = listOf("20_Projects/21_Work"), screenShareSafe = shared)
            repository().writeMinutes(repository().prep("e")!!)
            val note = files.getValue("30_Areas/Planning.md")
            assertFalse("shared: $shared", note.contains("Tuesdays") || note.contains("21_Work"))
        }
        assertEquals(emptyList<Any>(), repository().prep("e", forNote = true)!!.notes)
    }
}
