package cloud.wafflecommons.pixelbrainreader.data.work

import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The work settings that name a folder follow a move (15.0's MV, R36), read from disk, written only then. */
class FollowMoveWritersTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val disk = mutableMapOf<String, String>()
    private val files: FileRepository = mockk(relaxed = true) {
        coEvery { readFile(any()) } answers { disk[firstArg()] }
        coEvery { saveFileLocally(any(), any()) } answers { disk[firstArg()] = secondArg() }
        coEvery { fileExists(any()) } answers { disk.containsKey(firstArg()) }
    }
    private val push: VaultPushScheduler = mockk(relaxed = true)
    private val modes: ModesRepository = mockk(relaxed = true) { every { config } returns MutableStateFlow(ModesConfig()) }
    private val boards = BoardRepository(mockk(relaxed = true), files, push, mockk(relaxed = true))
    private val missionLog = MissionLogRepository(mockk(relaxed = true), files, mockk(relaxed = true), mockk(relaxed = true), push, dagger.Lazy { modes })
    private val meetings = MeetingRepository(mockk(relaxed = true), missionLog, modes, files, push)

    @Test
    fun `a board's folder and its limits follow a move, and nothing is written when no board moved`() = runBlocking {
        val path = BoardRepository.CONFIG_PATH
        disk[path] = json.encodeToString(
            BoardsConfig.serializer(),
            BoardsConfig(listOf("20_Projects/App", "30_Areas/Home"), mapOf("20_Projects/App" to mapOf("IN_PROGRESS" to 3)))
        )

        boards.followMove("00_Inbox/Plan.md", "30_Areas/Plan.md")
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }

        boards.followMove("20_Projects/App", "40_Archives/App")
        val config = json.decodeFromString(BoardsConfig.serializer(), disk.getValue(path))
        assertEquals(listOf("40_Archives/App", "30_Areas/Home"), config.boards)
        assertEquals(mapOf("40_Archives/App" to mapOf("IN_PROGRESS" to 3)), config.wip)
    }

    @Test
    fun `an unreadable boards file is left as it is`() = runBlocking {
        disk[BoardRepository.CONFIG_PATH] = "{ not json"

        boards.followMove("20_Projects/App", "40_Archives/App")

        assertEquals("{ not json", disk[BoardRepository.CONFIG_PATH])
    }

    @Test
    fun `the mission log's folder follows a move when its settings name one`() = runBlocking {
        val path = MissionLogRepository.SETTINGS_PATH
        disk[path] = json.encodeToString(MissionLogSettings.serializer(), MissionLogSettings(folder = "30_Areas/Mission log"))

        missionLog.followMove("00_Inbox", "40_Archives/Inbox")
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }

        missionLog.followMove("30_Areas", "40_Archives/Areas")
        assertEquals("40_Archives/Areas/Mission log", json.decodeFromString(MissionLogSettings.serializer(), disk.getValue(path)).folder)
    }

    @Test
    fun `the mission log's default folder follows a move too, written into its settings`() = runBlocking {
        val path = MissionLogRepository.SETTINGS_PATH

        missionLog.followMove("00_Inbox", "40_Archives/Inbox")
        assertNull(disk[path])

        // No settings file and no work folders: the log is in 30_Areas/Mission log, and an entry after the move goes along.
        missionLog.followMove("30_Areas", "40_Archives/Areas")
        assertEquals("40_Archives/Areas/Mission log", json.decodeFromString(MissionLogSettings.serializer(), disk.getValue(path)).folder)
        assertEquals("40_Archives/Areas/Mission log", missionLog.reloadSettings().folder)
    }

    @Test
    fun `a work folder's move moves the log's default with it, and nothing is written`() = runBlocking {
        val workFolders = MutableStateFlow(ModesConfig(workFolders = listOf("21_Work")))
        every { modes.config } returns workFolders
        assertEquals("21_Work/Mission log", missionLog.reloadSettings().folder)

        // The modes follow first: the default is already the new work folder's.
        workFolders.value = ModesConfig(workFolders = listOf("25_Work"))
        missionLog.followMove("21_Work", "25_Work")

        assertNull(disk[MissionLogRepository.SETTINGS_PATH])
        assertEquals("25_Work/Mission log", missionLog.settings.value.folder)
    }

    @Test
    fun `an unreadable mission log or meetings settings file is left as it is`() = runBlocking {
        disk[MissionLogRepository.SETTINGS_PATH] = "{ not json"
        disk[MeetingRepository.SETTINGS_PATH] = "{ not json"

        missionLog.followMove("30_Areas", "40_Archives/Areas")
        meetings.followMove("30_Areas", "40_Archives/Areas")

        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }
    }

    @Test
    fun `the meetings' folder follows a move, set or by default`() = runBlocking {
        val path = MeetingRepository.SETTINGS_PATH
        val byDefault = MeetingFormat.defaultFolder(emptyList())
        meetings.followMove("00_Inbox", "40_Archives/Inbox")
        assertNull(disk[path])

        // No setting: the default folder moved, so the setting now names where it went.
        val area = byDefault.substringBefore('/')
        meetings.followMove(area, "40_Archives/$area")
        assertEquals("40_Archives/$byDefault", json.decodeFromString(MeetingSettings.serializer(), disk.getValue(path)).folder)

        disk[path] = """{"folder":"21_Work/Meetings"}"""
        meetings.followMove("21_Work", "25_Work")
        assertEquals("25_Work/Meetings", json.decodeFromString(MeetingSettings.serializer(), disk.getValue(path)).folder)
    }
}
