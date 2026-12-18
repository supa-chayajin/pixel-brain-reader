package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePaths
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePlaces
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDeviceWrites
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/** 15.0's MV: the move on disk alone, which NoteMoves commits once with the links it rewrote. */
class FileRepositoryMoveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var vault: File
    private lateinit var repository: FileRepository

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        vault = File(tmp.root, "vault").apply { mkdirs() }
        val context = mockk<Context> { every { filesDir } returns tmp.root }
        repository = FileRepository(
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), GitSyncCoordinator(), mockk(relaxed = true),
            context, { mockk(relaxed = true) }, { mockk(relaxed = true) }
        )
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun write(path: String) = File(vault, path).apply { parentFile?.mkdirs(); writeText(path) }

    @Test
    fun `a second device moves and deletes only where it may write`() = runBlocking {
        write("00_Inbox/Plan.md")
        write("30_Areas/Mission log/2026-12.md")
        write("20_Projects/App/Notes.md")
        val today = LocalDate.of(2026, 12, 18)
        VaultWriteGate.follow(DeviceKind.SECOND)
        VaultWriteGate.places = object : SecondDevicePlaces {
            override fun allows(path: String) = SecondDevicePaths.allows(path, today, null, null)
            override fun allowsFolder(folder: String) = SecondDevicePaths.allowsFolder(folder, today, null, null)
        }
        try {
            assertTrue("no permit", repository.moveOnDisk("00_Inbox/Plan.md", "30_Areas/Plan.md").isFailure)
            SecondDeviceWrites.permitted {
                assertTrue(repository.moveOnDisk("00_Inbox/Plan.md", "30_Areas/Plan.md").isSuccess)
                assertTrue("into the phone's data", repository.moveOnDisk("30_Areas/Plan.md", "10_Journal/data/Plan.md").isFailure)
                assertTrue("out of the mission log", repository.moveOnDisk("30_Areas/Mission log/2026-12.md", "30_Areas/2026-12.md").isFailure)
                assertTrue("a folder holding the mission log", repository.moveOnDisk("30_Areas", "40_Resources/Areas").isFailure)
                assertTrue(repository.moveOnDisk("20_Projects/App", "40_Resources/App").isSuccess)
                assertTrue(repository.deleteFile("30_Areas/Mission log/2026-12.md").isFailure)
                assertTrue(repository.deleteFile("30_Areas").isFailure)
            }
            assertTrue(File(vault, "30_Areas/Mission log/2026-12.md").exists())
            assertTrue(File(vault, "30_Areas/Plan.md").exists())
            assertTrue(File(vault, "40_Resources/App/Notes.md").exists())
        } finally {
            VaultWriteGate.follow(DeviceKind.PHONE)
            VaultWriteGate.places = SecondDevicePlaces.NONE
        }
    }

    @Test
    fun `a note and a folder move, their new parents made, and the files under a path are listed`() = runBlocking {
        write("00_Inbox/Plan.md")
        write("20_Projects/App/Notes.md")
        write("20_Projects/App/img/a.png")

        assertTrue(repository.moveOnDisk("00_Inbox/Plan.md", "30_Areas/Deep/Plan.md").isSuccess)
        assertEquals("00_Inbox/Plan.md", File(vault, "30_Areas/Deep/Plan.md").readText())
        assertFalse(File(vault, "00_Inbox/Plan.md").exists())
        assertTrue(repository.moveOnDisk("20_Projects/App", "40_Archives/App").isSuccess)

        assertEquals(listOf("40_Archives/App/Notes.md", "40_Archives/App/img/a.png"), repository.filesUnder("40_Archives/App"))
        assertEquals(listOf("30_Areas/Deep/Plan.md"), repository.filesUnder("30_Areas/Deep/Plan.md"))
        assertEquals(emptyList<String>(), repository.filesUnder("00_Inbox/Plan.md"))
    }

    @Test
    fun `refused - a taken name, a missing source, outside the vault, git's folder, a read-only device`() = runBlocking {
        write("a.md")
        write("b.md")
        write(".git/config")

        assertTrue(repository.moveOnDisk("a.md", "b.md").isFailure)
        assertTrue(repository.moveOnDisk("missing.md", "c.md").isFailure)
        assertTrue(repository.moveOnDisk("a.md", "../escaped.md").isFailure)
        assertTrue(repository.moveOnDisk(".git/config", "config").isFailure)
        assertTrue(repository.moveOnDisk("a.md", ".git/a.md").isFailure)
        assertEquals(emptyList<String>(), repository.filesUnder(".git"))
        assertEquals(emptyList<String>(), repository.filesUnder(".."))
        VaultWriteGate.readOnly = true
        assertTrue(repository.moveOnDisk("a.md", "c.md").isFailure)

        assertEquals("b.md", File(vault, "b.md").readText())
        assertTrue(File(vault, "a.md").isFile)
        assertFalse(File(tmp.root, "escaped.md").exists())
    }
}
