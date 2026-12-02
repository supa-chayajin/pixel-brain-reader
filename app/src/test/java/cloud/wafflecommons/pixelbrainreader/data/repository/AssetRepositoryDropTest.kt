package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.capture.ImageShrinker
import cloud.wafflecommons.pixelbrainreader.data.capture.ShrunkImage
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyDeviceException
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * A dropped image on its way into the vault (13.6, L4): copied out of the other app, shrunk when it
 * pays, saved where any dropped file goes; what can't or needn't shrink lands as it came.
 */
class AssetRepositoryDropTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val discovery = mockk<VaultDiscoveryRepository>(relaxed = true)
    private val shrinker = mockk<ImageShrinker>()
    private val note = "20_Projects/Alpha/Plan.md"
    private val original = ByteArray(4_096) { (it % 251).toByte() }
    private lateinit var filesDir: File
    private lateinit var repository: AssetRepository

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        filesDir = temp.newFolder("files")
        File(filesDir, "vault").mkdirs()
        val context = mockk<Context> { every { this@mockk.filesDir } returns this@AssetRepositoryDropTest.filesDir }
        repository = AssetRepository(context, mockk(relaxed = true), discovery, mockk(relaxed = true), shrinker)
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun vaultFile(path: String) = File(filesDir, "vault/$path")

    private fun stagingLeft(): List<String> = File(filesDir, "vault_staging").list().orEmpty().toList()

    @Test
    fun `a shrunk image lands as its smaller JPEG, and the copy is cleared`() = runTest {
        var seen: ByteArray? = null
        every { shrinker.shrink(any(), "image/png") } answers {
            seen = firstArg<File>().readBytes()
            ShrunkImage(byteArrayOf(1, 2, 3), "image/jpeg")
        }

        val path = repository.saveDroppedImage(note, "image/png", "board.png") { original.inputStream() }!!

        assertTrue(path, path.startsWith("99_System/Assets/Pasted image "))
        assertTrue(path, path.endsWith(".jpg"))
        assertArrayEquals(byteArrayOf(1, 2, 3), vaultFile(path).readBytes())
        // The shrinker read a copy of what the other app gave.
        assertArrayEquals(original, seen)
        assertEquals(emptyList<String>(), stagingLeft())
        coVerify(exactly = 1) { discovery.scanSingleFile(path) }
    }

    @Test
    fun `an image that needn't shrink lands as it came`() = runTest {
        every { shrinker.shrink(any(), any()) } returns null

        val path = repository.saveDroppedImage(note, "image/png", "board.png") { original.inputStream() }!!

        assertTrue(path, path.endsWith(".png"))
        assertArrayEquals(original, vaultFile(path).readBytes())
        assertEquals(emptyList<String>(), stagingLeft())
    }

    @Test
    fun `a shrinker that fails never fails the drop`() = runTest {
        every { shrinker.shrink(any(), any()) } throws IOException("not an image")

        val path = repository.saveDroppedImage(note, "image/png", "board.png") { original.inputStream() }!!

        assertArrayEquals(original, vaultFile(path).readBytes())
        assertEquals(emptyList<String>(), stagingLeft())
    }

    @Test
    fun `nothing to read saves nothing`() = runTest {
        val path = repository.saveDroppedImage(note, "image/png", "board.png") { null }

        assertNull(path)
        verify(exactly = 0) { shrinker.shrink(any(), any()) }
        coVerify(exactly = 0) { discovery.scanSingleFile(any()) }
        assertEquals(emptyList<String>(), vaultFile("99_System/Assets").list().orEmpty().toList())
        assertEquals(emptyList<String>(), stagingLeft())
    }

    @Test
    fun `a read-only device keeps nothing`() = runTest {
        VaultWriteGate.readOnly = true
        try {
            repository.saveDroppedImage(note, "image/png", "board.png") { original.inputStream() }
            fail("expected a refusal")
        } catch (expected: ReadOnlyDeviceException) {
            // Refused before the copy.
        }
        verify(exactly = 0) { shrinker.shrink(any(), any()) }
        assertEquals(emptyList<String>(), stagingLeft())
    }
}
