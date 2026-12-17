package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.utils.SafeFileProvider
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A game page's own folder after "Not a game" (14.1, Q90): deleted only when it holds nothing, never
 * outside the vault, never on a read-only device; on a real folder through the real path guard.
 */
class AssetRepositoryFolderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val discovery = mockk<VaultDiscoveryRepository>(relaxed = true)
    private lateinit var filesDir: File
    private lateinit var repository: AssetRepository

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        filesDir = temp.newFolder("files")
        File(filesDir, "vault").mkdirs()
        val context = mockk<Context> { every { this@mockk.filesDir } returns this@AssetRepositoryFolderTest.filesDir }
        repository = AssetRepository(context, mockk(relaxed = true), discovery, SafeFileProvider(context), mockk())
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun vaultFile(path: String) = File(filesDir, "vault/$path")

    @Test
    fun `an empty folder goes, and the index hears of it`() = runTest {
        vaultFile("30_Areas/Games/Ring").mkdirs()

        assertTrue(repository.deleteFolderIfEmpty("30_Areas/Games/Ring"))

        assertFalse(vaultFile("30_Areas/Games/Ring").exists())
        assertTrue(vaultFile("30_Areas/Games").isDirectory)
        coVerify(exactly = 1) { discovery.scanSingleFile("30_Areas/Games/Ring") }
    }

    @Test
    fun `a folder holding anything stays, a guide's subfolder included`() = runTest {
        vaultFile("30_Areas/Games/Ring/Builds").mkdirs()
        vaultFile("30_Areas/Games/Lake").mkdirs()
        vaultFile("30_Areas/Games/Lake/notes.md").writeText("# Lake\n")

        assertFalse(repository.deleteFolderIfEmpty("30_Areas/Games/Ring"))
        assertFalse(repository.deleteFolderIfEmpty("30_Areas/Games/Lake"))

        assertTrue(vaultFile("30_Areas/Games/Ring/Builds").isDirectory)
        assertTrue(vaultFile("30_Areas/Games/Lake/notes.md").isFile)
        coVerify(exactly = 0) { discovery.scanSingleFile(any()) }
    }

    @Test
    fun `a file, a missing folder, a path outside the vault and a read-only device are refused`() = runTest {
        vaultFile("30_Areas/Games").mkdirs()
        vaultFile("30_Areas/Games/Ring.md").writeText("# Ring\n")
        File(filesDir, "elsewhere").mkdirs()

        assertFalse(repository.deleteFolderIfEmpty("30_Areas/Games/Ring.md"))
        assertFalse(repository.deleteFolderIfEmpty("30_Areas/Games/Gone"))
        assertFalse(repository.deleteFolderIfEmpty("../elsewhere"))
        assertTrue(File(filesDir, "elsewhere").isDirectory)

        vaultFile("30_Areas/Games/Empty").mkdirs()
        VaultWriteGate.readOnly = true
        assertFalse(repository.deleteFolderIfEmpty("30_Areas/Games/Empty"))
        assertTrue(vaultFile("30_Areas/Games/Empty").isDirectory)
        assertTrue(vaultFile("30_Areas/Games/Ring.md").isFile)
    }
}
