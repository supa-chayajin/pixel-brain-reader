package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileEntity
import cloud.wafflecommons.pixelbrainreader.data.remote.FileHistory
import cloud.wafflecommons.pixelbrainreader.data.remote.GitFileAges
import com.google.gson.Gson
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** [VaultDiscoveryRepository.resolveLink] (15.0's MV, R32): a path that is gone leads where its file went. */
class VaultDiscoveryResolveLinkTest {

    private val paths = mutableListOf<String>()
    private val fileDao: FileDao = mockk {
        coEvery { getAllPaths() } answers { paths.toList() }
        coEvery { getFile(any()) } answers {
            val path = firstArg<String>()
            val name = path.substringAfterLast('/')
            if (path in paths) FileEntity(path = path, name = name, type = if ('.' in name) "file" else "dir", downloadUrl = null) else null
        }
    }
    private var history = FileHistory()
    private val ages: GitFileAges = mockk { coEvery { history() } answers { history } }
    private val repository = VaultDiscoveryRepository(
        context = mockk(relaxed = true),
        fileDao = fileDao,
        fileSearchDao = mockk(relaxed = true),
        database = mockk(relaxed = true),
        gson = Gson(),
        gitFileAges = dagger.Lazy { ages }
    )

    @Test
    fun `a path that exists is itself, and git's history is never read`() = runBlocking {
        paths += listOf("00_Inbox/Plan.md", "30_Areas/Plan.md")

        assertEquals("00_Inbox/Plan.md", repository.resolveLink("00_Inbox/Plan")?.path)
        coVerify(exactly = 0) { ages.history() }
    }

    @Test
    fun `a gone path leads where git says its file went`() = runBlocking {
        paths += listOf("30_Areas/Roadmap.md", "40_Archives/Plan.md")
        history = FileHistory(formerPaths = mapOf("30_Areas/Roadmap.md" to listOf("00_Inbox/Plan.md")))

        assertEquals("30_Areas/Roadmap.md", repository.resolveLink("00_Inbox/Plan")?.path)
        assertEquals("30_Areas/Roadmap.md", repository.resolveLink("00_Inbox/Plan.md")?.path)
    }

    @Test
    fun `without a move in the history, a gone path opens the only entry of its name`() = runBlocking {
        paths += listOf("30_Areas/Plan.md", "30_Areas/Other.md")
        assertEquals("30_Areas/Plan.md", repository.resolveLink("00_Inbox/Plan")?.path)

        paths += "40_Archives/Plan.md"
        assertNull(repository.resolveLink("00_Inbox/Plan"))
    }

    @Test
    fun `a history that can't be read still finds the only entry of the name`() = runBlocking {
        paths += "30_Areas/Plan.md"
        coEvery { ages.history() } throws IOException("walk failed")

        assertEquals("30_Areas/Plan.md", repository.resolveLink("00_Inbox/Plan")?.path)
    }

    @Test
    fun `a bare name keeps its first match and never reads the history`() = runBlocking {
        paths += listOf("30_Areas/Plan.md", "40_Archives/Plan.md")

        assertEquals("30_Areas/Plan.md", repository.resolveLink("Plan")?.path)
        assertNull(repository.resolveLink("Gone"))
        coVerify(exactly = 0) { ages.history() }
    }
}
