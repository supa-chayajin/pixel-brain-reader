package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.ai.ChatScopeRepository
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.BoardRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MeetingRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectArrangement
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectArrangementRepository
import cloud.wafflecommons.pixelbrainreader.data.work.Workshop
import cloud.wafflecommons.pixelbrainreader.data.work.WorkshopRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** [MoveFollowers] (15.0's MV, the owner's R36): what names a moved path follows it. */
class MoveFollowersTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val echoes: EchoReviewStore = mockk(relaxed = true)
    private val games: GamesRepository = mockk(relaxed = true)
    private val gameSessions: GameSessionController = mockk(relaxed = true)
    private val preferences: UserPreferencesRepository = mockk(relaxed = true)
    private val workshops: WorkshopRepository = mockk(relaxed = true)
    private val chatScope: ChatScopeRepository = mockk(relaxed = true)
    private val projects: ProjectArrangementRepository = mockk(relaxed = true)
    private val modes: ModesRepository = mockk(relaxed = true)
    private val boards: BoardRepository = mockk(relaxed = true)
    private val missionLog: MissionLogRepository = mockk(relaxed = true)
    private val meetings: MeetingRepository = mockk(relaxed = true)
    private val fileRepository: FileRepository = mockk(relaxed = true)
    private val followers = MoveFollowers(
        dagger.Lazy { echoes }, dagger.Lazy { games }, dagger.Lazy { gameSessions }, dagger.Lazy { preferences },
        dagger.Lazy { workshops }, dagger.Lazy { chatScope }, dagger.Lazy { projects }, dagger.Lazy { modes },
        dagger.Lazy { boards }, dagger.Lazy { missionLog }, dagger.Lazy { meetings }, fileRepository
    )

    @Test
    fun `a second device follows on itself alone, the phone's files left to the phone`() = runBlocking {
        VaultWriteGate.follow(DeviceKind.SECOND)
        try {
            followers.follow("20_Projects/App", "40_Archives/App", today)
        } finally {
            VaultWriteGate.follow(DeviceKind.PHONE)
        }

        coVerify(exactly = 0) { echoes.followMove(any(), any()) }
        coVerify(exactly = 0) { games.followMove(any(), any()) }
        coVerify(exactly = 0) { gameSessions.followMove(any(), any()) }
        coVerify(exactly = 0) { projects.update(any()) }
        coVerify(exactly = 0) { modes.followMove(any(), any()) }
        coVerify(exactly = 0) { boards.followMove(any(), any()) }
        coVerify(exactly = 0) { missionLog.followMove(any(), any()) }
        coVerify(exactly = 0) { meetings.followMove(any(), any()) }
        coVerify { preferences.updateInboxSnoozed(any()) }
        coVerify { workshops.update(any()) }
        verify { chatScope.followMove("20_Projects/App", "40_Archives/App") }
    }

    @Test
    fun `every part is asked to follow the move`() = runBlocking {
        followers.follow("20_Projects/App", "40_Archives/App", today)

        coVerify { echoes.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { games.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { gameSessions.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { modes.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { boards.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { missionLog.followMove("20_Projects/App", "40_Archives/App") }
        coVerify { meetings.followMove("20_Projects/App", "40_Archives/App") }
        verify { chatScope.followMove("20_Projects/App", "40_Archives/App") }
    }

    @Test
    fun `the projects' pins, the Inbox's snoozes and the workshop draft follow, the rest kept`() = runBlocking {
        val projectChange = slot<(ProjectArrangement) -> ProjectArrangement>()
        coEvery { projects.update(capture(projectChange)) } returns null
        val snoozeChange = slot<(Set<String>) -> Set<String>>()
        coEvery { preferences.updateInboxSnoozed(capture(snoozeChange)) } returns Unit
        val draftChange = slot<(Workshop.Draft?) -> Workshop.Draft?>()
        coEvery { workshops.update(capture(draftChange)) } returns Unit

        followers.follow("20_Projects/App", "40_Archives/App", today)

        assertEquals(
            ProjectArrangement(pinned = listOf("40_Archives/App", "20_Projects/Web"), hidden = listOf("40_Archives/App/Sub")),
            projectChange.captured(
                ProjectArrangement(pinned = listOf("20_Projects/App", "20_Projects/Web"), hidden = listOf("20_Projects/App/Sub"))
            )
        )
        assertEquals(
            setOf("2026-12-20|40_Archives/App/Idea.md", "2026-12-21|00_Inbox/Other.md"),
            snoozeChange.captured(setOf("2026-12-20|20_Projects/App/Idea.md", "2026-12-21|00_Inbox/Other.md"))
        )
        val draft = Workshop.Draft(notePath = "20_Projects/App/Kickoff.md", title = "Kickoff", steps = emptyList())
        assertEquals("40_Archives/App/Kickoff.md", draftChange.captured(draft)?.notePath)
        assertNull(draftChange.captured(null))
    }

    @Test
    fun `a part that fails leaves the others to follow`() = runBlocking {
        coEvery { echoes.followMove(any(), any()) } throws IOException("disk")
        coEvery { games.followMove(any(), any()) } throws IllegalStateException("links")

        followers.follow("00_Inbox/Plan.md", "30_Areas/Plan.md", today)

        coVerify { gameSessions.followMove("00_Inbox/Plan.md", "30_Areas/Plan.md") }
        coVerify { meetings.followMove("00_Inbox/Plan.md", "30_Areas/Plan.md") }
        verify { chatScope.followMove("00_Inbox/Plan.md", "30_Areas/Plan.md") }
    }

    @Test
    fun `a renamed game page takes the past week's Timeline lines with it`() = runBlocking {
        val page = "30_Areas/Games/Ring/Ring of Ash.md"
        coEvery { fileRepository.readFile(page) } returns "---\ngame_template: souls-like\n---\n# Ring of Ash\n"
        coEvery { games.sessionsBetween(today.minusDays(7), today) } returns listOf(
            GameSessionRecord("m1", "2026-12-15", "20:00", 30, GameSessionRecord.SOURCE_MANUAL, page = page),
            GameSessionRecord("p1", "2026-12-17", "21:00", 45, GameSessionRecord.SOURCE_PSN, titleId = "PPSA1")
        )

        followers.follow("30_Areas/Games/Ring/Ring.md", page, today)

        coVerify {
            gameSessions.refreshDays(setOf(LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 17)), any(), any(), setOf("Ring"))
        }
    }

    @Test
    fun `a game page moved under its name, or another note renamed, leaves the Timeline alone`() = runBlocking {
        coEvery { fileRepository.readFile(any()) } returns "---\ngame_template: souls-like\n---\n"
        coEvery { fileRepository.readFile("30_Areas/Plan 2.md") } returns "# Plan\n"

        followers.follow("30_Areas/Games/Ring/Ring.md", "40_Archives/Games/Ring/Ring.md", today)
        followers.follow("30_Areas/Plan.md", "30_Areas/Plan 2.md", today)

        coVerify(exactly = 0) { gameSessions.refreshDays(any(), any(), any(), any()) }
    }
}
