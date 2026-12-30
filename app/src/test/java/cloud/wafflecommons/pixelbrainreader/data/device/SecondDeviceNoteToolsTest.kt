package cloud.wafflecommons.pixelbrainreader.data.device

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingPrepRepository
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingPrepResult
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.NoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.BoardRepository
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffRepository
import cloud.wafflecommons.pixelbrainreader.data.work.DraftWriter
import cloud.wafflecommons.pixelbrainreader.data.work.MeetingRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectAction
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectTodoRepository
import cloud.wafflecommons.pixelbrainreader.data.work.Workshop
import cloud.wafflecommons.pixelbrainreader.data.work.WorkshopRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 15.0's SD6: a second device's note tools (hand-offs, TODO answers, meetings, a workshop's
 * synthesis, boards) write their notes inside its permit and only where its places allow, as the
 * lowest writers check them; the read-only device writes nothing.
 */
class SecondDeviceNoteToolsTest {

    /** The vault, in memory: every write goes through the gate as `SafeFileProvider.atomicWrite` does. */
    private val inMemoryVault = mutableMapOf<String, String>()
    private val day = LocalDate.of(2026, 12, 18)

    private val notes = mockk<NoteRepository> {
        coEvery { getNoteContent(any()) } answers { inMemoryVault[firstArg()] }
        coEvery { saveNote(any(), any()) } answers { writeThroughGate(firstArg(), secondArg()) }
    }
    private val fileRepository = mockk<FileRepository> {
        coEvery { readFile(any()) } answers { inMemoryVault[firstArg()] }
        coEvery { fileExists(any()) } answers { inMemoryVault.containsKey(firstArg()) }
        coEvery { saveFileLocally(any(), any()) } answers { writeThroughGate(firstArg(), secondArg()) }
    }
    private val draftWriter = mockk<DraftWriter> {
        coEvery { write(any(), any()) } answers {
            writeThroughGate(firstArg(), secondArg())
            firstArg()
        }
    }
    private val modes = mockk<ModesRepository> { every { config } returns MutableStateFlow(ModesConfig()) }

    private fun writeThroughGate(path: String, content: String) {
        VaultWriteGate.check(path)
        inMemoryVault[path] = content
    }

    @Before
    fun becomeSecondDevice() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        // The phone's places, simplified: the journal's folder.
        VaultWriteGate.places = object : SecondDevicePlaces {
            override fun allows(path: String) = !path.startsWith("10_Journal/")
            override fun allowsFolder(folder: String) = !folder.startsWith("10_Journal")
        }
    }

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
    }

    @Test
    fun `a second device writes a hand-off and ticks it in its project`() = runTest {
        val repository = DeskHandoffRepository(notes, mockk(relaxed = true))

        repository.add("20_Projects/21_App", "App", "relire la PR", LocalDateTime.of(2026, 12, 18, 11, 0))
        val item = DeskHandoffFormat.items(inMemoryVault.getValue("20_Projects/21_App/Handoff.md")).single()

        assertTrue(repository.complete("20_Projects/21_App", item, day))
        assertTrue(inMemoryVault.getValue("20_Projects/21_App/Handoff.md").contains("- [x] "))
    }

    @Test
    fun `a second device answers a question of a project's live TODO`() = runTest {
        inMemoryVault["20_Projects/21_App/TODO.md"] = "# TODO\n\n- [ ] Quelle base choisir ?\n"
        val question = ProjectAction(
            path = "20_Projects/21_App/TODO.md",
            text = "Quelle base choisir ?",
            due = null,
            mine = false,
            sourceLine = "- [ ] Quelle base choisir ?"
        )

        assertTrue(ProjectTodoRepository(notes, mockk(relaxed = true)).answer(question, "SQLite", day))
        assertTrue(inMemoryVault.getValue("20_Projects/21_App/TODO.md").contains("SQLite"))
    }

    @Test
    fun `a second device writes a meeting note and ticks its own actions`() = runTest {
        val contents = mockk<FileContentDao> {
            coEvery { contentsUnder("") } answers { inMemoryVault.map { (path, content) -> PathContent(path, content) } }
        }
        val meetings = MeetingRepository(contents, mockk(relaxed = true), modes, fileRepository, mockk(relaxed = true))

        val path = meetings.create("Point d'équipe", day, LocalTime.of(10, 0), durationMinutes = 30, participants = null)
        inMemoryVault[path] = inMemoryVault.getValue(path) + "\n- [ ] @moi envoyer le compte rendu\n"
        meetings.complete(meetings.myActions().single { "envoyer" in it.text })

        assertTrue(inMemoryVault.getValue(path).contains("- [x] @moi envoyer le compte rendu"))
    }

    @Test
    fun `a second device's meeting note from a prep leaves the phone's board alone`() = runTest {
        val dashboard = mockk<DailyDashboardRepository>(relaxed = true)
        val meetings = MeetingRepository(mockk(relaxed = true), mockk(relaxed = true), modes, fileRepository, mockk(relaxed = true))
        val prep = MeetingPrepRepository(
            mockk { coEvery { getTimelineEntry(any()) } returns null }, dashboard, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), modes, fileRepository, meetings, mockk(relaxed = true)
        )
        val result = MeetingPrepResult(
            entry = TimelineEntryEntity(date = day, time = LocalTime.of(10, 0), content = "[Agenda] Point d'équipe"),
            topic = "Point d'équipe",
            notes = emptyList(),
            decisions = emptyList(),
            workHidden = false,
            workLabel = "Work",
            projectRoot = null
        )

        val path = prep.writeMinutes(result)

        assertTrue(inMemoryVault.getValue(path).contains("## Préparation"))
        coVerify(exactly = 0) { dashboard.addTimelineEntry(any(), any(), any()) }
    }

    @Test
    fun `a second device writes a workshop's synthesis beside its meeting, the read-only device nothing`() = runTest {
        val meeting = "30_Areas/Réunions/2026-12-18 Atelier.md"
        inMemoryVault[meeting] = "---\ntitle: \"Atelier\"\n---\n# Atelier\n\n## Ordre du jour\n\n- Idées\n"
        val preferences = mockk<UserPreferencesRepository>(relaxed = true) { every { workshopDraft } returns flowOf(null) }
        val workshop = WorkshopRepository(preferences, fileRepository, draftWriter, mockk(relaxed = true), mockk(relaxed = true))
        val draft = Workshop.Draft(meeting, "Atelier", Workshop.steps(listOf("Idées"), 60))

        val path = workshop.finish(draft, day, withSummary = false)

        assertEquals(Workshop.synthesisPath(meeting), path)
        assertTrue(inMemoryVault.getValue(meeting).contains(path.substringAfterLast('/').removeSuffix(".md")))

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        inMemoryVault.clear()
        inMemoryVault[meeting] = "# Atelier\n"
        val refused = runCatching { workshop.finish(draft, day, withSummary = false) }.exceptionOrNull()
        assertTrue(refused is ReadOnlyDeviceException)
        assertEquals(setOf(meeting), inMemoryVault.keys)
    }

    @Test
    fun `a second device exports a board's synthesis into its inbox, the read-only device nothing`() = runTest {
        val contents = mockk<FileContentDao> { coEvery { contentsUnder(any()) } returns emptyList() }
        val boards = BoardRepository(contents, fileRepository, mockk(relaxed = true), draftWriter)

        val path = boards.exportSynthesis("20_Projects/21_App/Board")
        assertTrue(path.startsWith("00_Inbox/Synthèse "))
        assertTrue(inMemoryVault.containsKey(path))

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        inMemoryVault.clear()
        val refused = runCatching { boards.exportSynthesis("20_Projects/21_App/Board") }.exceptionOrNull()
        assertTrue(refused is ReadOnlyDeviceException)
        assertTrue(inMemoryVault.isEmpty())
    }
}
