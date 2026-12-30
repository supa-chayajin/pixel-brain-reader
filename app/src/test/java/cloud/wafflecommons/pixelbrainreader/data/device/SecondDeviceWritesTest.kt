package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/** 15.0's SD2: where a second device may write, and the permit that opens it. */
class SecondDeviceWritesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val today = LocalDate.of(2026, 12, 18)
    private val id = "0a1b2c3d"
    private val privateFolder = VaultSchema.PEOPLE_FOLDER.substringBefore('/')

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
    }

    private fun allows(path: String, log: String? = null) = SecondDevicePaths.allows(path, today, id, log?.let { listOf(it) })

    private fun folder(path: String, log: String? = null) = SecondDevicePaths.allowsFolder(path, today, id, log?.let { listOf(it) })

    @Test
    fun `notes and attachments outside the phone's places`() {
        for (path in listOf(
            "00_Inbox/Idea.md", "20_Projects/21_App/Notes/Plan.md", "30_Areas/Health.md", "99_System/Assets/photo.jpg",
            "90_Archives/91_Journal/2025/2025-12-18.md", "10_Journal/2026-12-17.md", "10_Journal/Weekly/2026-W50.md",
            "Top level.md", "/00_Inbox/./Idea.md"
        )) {
            assertTrue(path, allows(path))
        }
    }

    @Test
    fun `never the phone's data, settings, private notes or today's note, whatever the case`() {
        for (path in listOf(
            "10_Journal/data/habits/config.json", "10_journal/Data/habits/log_2026.json", "10_Journal/system/boards.json",
            "$privateFolder/Journal.md.enc", "${privateFolder.lowercase()}/x.md", "10_Journal/2026-12-18.md",
            "10_JOURNAL/2026-12-18.MD", "10_Journal/data/devices/notes.md", "10_Journal/data/devices/ffffffff/chores.json"
        )) {
            assertFalse(path, allows(path))
        }
    }

    @Test
    fun `its own folder, and only with a real id`() {
        assertTrue(allows("10_Journal/data/devices/0a1b2c3d/habits/log_2026.json"))
        assertFalse(SecondDevicePaths.allows("10_Journal/data/devices/0a1b2c3d/chores.json", today, null, null))
        assertFalse(SecondDevicePaths.allows("10_Journal/data/devices/chores.json", today, "", null))
        assertFalse(SecondDevicePaths.allows("10_Journal/data/devices/x/chores.json", today, "x", null))
    }

    @Test
    fun `the mission log's folder, its default while the settings can't say`() {
        assertFalse(allows("30_Areas/Mission log/2026-12.md"))
        assertFalse(allows("30_Areas/Mission log/Décisions/ADR 1.md"))
        assertTrue(allows("30_Areas/Mission log/2026-12.md", log = "20_Projects/21_Work/Log"))
        assertFalse(allows("20_Projects/21_Work/Log/2026-12.md", log = "20_Projects/21_Work/Log"))
        assertFalse(allows("20_projects/21_work/log/2026-12.md", log = "20_Projects/21_Work/Log/"))
        assertTrue("a sibling sharing its name's start", allows("20_Projects/21_Work/Logbook.md", log = "20_Projects/21_Work/Log"))
    }

    @Test
    fun `a path that climbs or hides is refused`() {
        for (path in listOf("", "/", "../outside.md", "00_Inbox/../10_Journal/data/x.json", ".git/config", "00_Inbox/.obsidian/x", ".gitignore")) {
            assertFalse(path, allows(path))
        }
    }

    @Test
    fun `a folder moves or goes only when none of the phone's places lies inside`() {
        assertTrue(folder("30_Areas/Health"))
        assertTrue(folder("10_Journal/Weekly"))
        assertTrue(folder("10_Journal/data/devices/0a1b2c3d"))
        assertFalse("data, settings and today's note", folder("10_Journal"))
        assertFalse("the mission log", folder("30_Areas"))
        assertTrue(folder("30_Areas", log = "20_Projects/Log"))
        assertFalse(folder("10_Journal/data/devices"))
        assertFalse(folder("10_Journal/data"))
        assertFalse(folder(privateFolder))
        assertFalse(folder(".git"))
    }

    @Test
    fun `a second device writes only inside the permit and only where it may`() = runTest {
        VaultWriteGate.follow(DeviceKind.SECOND)
        VaultWriteGate.places = inboxOnly
        assertThrows(ReadOnlyDeviceException::class.java) { VaultWriteGate.check("00_Inbox/Idea.md") }
        SecondDeviceWrites.permitted {
            VaultWriteGate.check("00_Inbox/Idea.md")
            withContext(Dispatchers.IO) { VaultWriteGate.check("00_Inbox/Other.md") }
            assertThrows(ReadOnlyDeviceException::class.java) { VaultWriteGate.check("10_Journal/data/x.json") }
            assertThrows("the plain check stays closed", ReadOnlyDeviceException::class.java) { VaultWriteGate.check() }
            assertTrue(VaultWriteGate.refuses())
            assertFalse(VaultWriteGate.refusesChange(files = listOf("00_Inbox/a.md", "00_Inbox/b.md")))
            assertTrue(VaultWriteGate.refusesChange(files = listOf("00_Inbox/a.md", "30_Areas/b.md")))
            assertTrue("no folder is the inbox's", VaultWriteGate.refusesChange(files = emptyList(), folders = listOf("00_Inbox/x")))
        }
    }

    @Test
    fun `a read-only device stays closed inside the permit`() = runTest {
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        VaultWriteGate.places = everywhere
        SecondDeviceWrites.permitted {
            assertThrows(ReadOnlyDeviceException::class.java) { VaultWriteGate.check("00_Inbox/Idea.md") }
            assertThrows(ReadOnlyDeviceException::class.java) { VaultWriteGate.checkOpenable() }
        }
    }

    @Test
    fun `the phone writes anywhere, permit or not`() = runTest {
        VaultWriteGate.check("10_Journal/data/x.json")
        VaultWriteGate.checkFolder("10_Journal")
        VaultWriteGate.checkOpenable()
        SecondDeviceWrites.permitted { VaultWriteGate.check("10_Journal/system/boards.json") }
    }

    @Test
    fun `the permit stays with its coroutine`() = runTest {
        assertFalse(SecondDeviceWrites.active)
        SecondDeviceWrites.permitted {
            assertTrue(SecondDeviceWrites.active)
            assertTrue(withContext(Dispatchers.IO) { SecondDeviceWrites.active })
            val elsewhere = CoroutineScope(Dispatchers.IO).async { SecondDeviceWrites.active }
            assertFalse(elsewhere.await())
        }
        assertFalse(SecondDeviceWrites.active)
    }

    @Test
    fun `a screen offers a second device its notes, the phone everything and the read-only device nothing`() {
        VaultWriteGate.places = inboxOnly
        assertTrue(VaultWriteGate.allowsNote("10_Journal/system/boards.json"))
        assertFalse(VaultWriteGate.refusesNote(null))
        assertEquals(VaultWriteGate.REFUSAL_MESSAGE, VaultWriteGate.refusalMessage)

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertTrue("outside a permit too: a screen only offers", VaultWriteGate.allowsNote("00_Inbox/Idea.md"))
        assertTrue("a note not named yet", VaultWriteGate.allowsNote(null))
        assertFalse(VaultWriteGate.allowsNote("30_Areas/Health.md"))
        assertTrue(VaultWriteGate.refusesNote("30_Areas/Health.md"))
        assertFalse("a permit is still needed to write", VaultWriteGate.permits("00_Inbox/Idea.md"))
        assertEquals(VaultWriteGate.SECOND_DEVICE_REFUSAL, VaultWriteGate.refusalMessage)

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertFalse(VaultWriteGate.allowsNote("00_Inbox/Idea.md"))
        assertTrue(VaultWriteGate.refusesNote(null))
        assertEquals(VaultWriteGate.REFUSAL_MESSAGE, VaultWriteGate.refusalMessage)
    }

    @Test
    fun `a screen offers a second device only the folders where it may write a note`() {
        VaultWriteGate.places = inboxOnly
        assertTrue("the phone writes anywhere", VaultWriteGate.allowsNoteIn("30_Areas"))

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertTrue(VaultWriteGate.allowsNoteIn("00_Inbox"))
        assertTrue(VaultWriteGate.allowsNoteIn("/00_Inbox/"))
        assertFalse(VaultWriteGate.allowsNoteIn("30_Areas"))
        assertFalse("the vault's root", VaultWriteGate.allowsNoteIn(""))

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertFalse(VaultWriteGate.allowsNoteIn("00_Inbox"))
    }

    @Test
    fun `a screen's offer reads the mission log's folder as the last write read it`() {
        inVault(MissionLogRepository.SETTINGS_PATH, """{"folder": "20_Projects/21_Work/Log"}""")
        val policy = policy()
        val logNote = "20_Projects/21_Work/Log/2026-12.md"

        assertTrue("nothing read yet: the default folder", policy.offers(logNote))
        assertFalse(policy.offers("30_Areas/Mission log/2026-12.md"))
        assertFalse("a write reads the settings", policy.allows(logNote))
        assertFalse(policy.offers(logNote))
        assertTrue(policy.offers("30_Areas/Mission log/2026-12.md"))
    }

    @Test
    fun `without settings the mission log is where the phone puts it, a file and a folder alike (15_1's ML)`() = runTest {
        val modesConfig = ModesConfig(workFolders = listOf("20_Projects/21_Work", "20_Projects/22_Other"))
        inVault(ModesRepository.PATH, Json.encodeToString(ModesConfig.serializer(), modesConfig))
        // The phone, from the same modes and no settings either.
        val phone = MissionLogRepository(
            mockk(relaxed = true), mockk<FileRepository> { coEvery { readFile(any()) } returns null }, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), dagger.Lazy { mockk<ModesRepository> { every { config } returns MutableStateFlow(modesConfig) } }
        )
        val log = phone.reloadSettings().folder
        val policy = policy()

        assertFalse(policy.allows("$log/2026-12.md"))
        assertFalse(policy.allowsFolder(log))
        assertFalse("the folder that holds it", policy.allowsFolder("20_Projects/21_Work"))
        assertFalse("a screen doesn't offer it either", policy.offers("$log/2026-12.md"))
        assertTrue("the work folder's other notes", policy.allows("20_Projects/21_Work/Plan.md"))
    }

    @Test
    fun `when it can't tell where the mission log is, a second device writes in neither place`() {
        val work = "20_Projects/21_Work/Mission log/2026-12.md"
        val area = "30_Areas/Mission log/2026-12.md"
        val policy = policy()

        inVault(ModesRepository.PATH, """{"workFolders": ["20_Projects/21_Work"]}""")
        inVault(MissionLogRepository.SETTINGS_PATH, "{ not json")
        assertFalse(policy.allows(work))
        assertFalse(policy.allows(area))
        assertFalse(policy.offers(work))

        inVault(ModesRepository.PATH, "{ not json")
        assertFalse(policy.allows(area))

        inVault(MissionLogRepository.SETTINGS_PATH, """{"folder": "20_Projects/21_Work/Mission log"}""")
        assertFalse(policy.allows(work))
        assertTrue("its settings say where", policy.allows(area))
    }

    /** The device's vault, its folder made at the first file. */
    private val filesDir: File by lazy { temp.newFolder("files") }

    private fun inVault(path: String, text: String) =
        File(filesDir, "vault/$path").apply { parentFile?.mkdirs() }.writeText(text)

    private fun policy() = SecondDevicePolicy(
        mockk<Context> { every { filesDir } returns this@SecondDeviceWritesTest.filesDir },
        mockk<DeviceRole> { every { deviceId() } returns this@SecondDeviceWritesTest.id }
    )

    private val inboxOnly = object : SecondDevicePlaces {
        override fun allows(path: String) = path.startsWith("00_Inbox/")
        override fun allowsFolder(folder: String) = false
    }

    private val everywhere = object : SecondDevicePlaces {
        override fun allows(path: String) = true
        override fun allowsFolder(folder: String) = true
    }
}
