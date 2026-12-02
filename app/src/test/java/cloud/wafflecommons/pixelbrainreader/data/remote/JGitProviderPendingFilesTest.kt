package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitGuard
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictResolver
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.util.SystemReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 13.6 (WM4): Settings › Vault & device › Changed files reads what this clone holds that GitHub
 * doesn't — the commits not pushed and the working tree — with each file's earlier text. Real
 * JGit against temporary repositories, like JGitProviderReadOnlyTest.
 */
class JGitProviderPendingFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var remoteDir: File
    private lateinit var remoteUri: String
    private lateinit var provider: JGitProvider

    private val vaultDir: File
        get() = File(filesDir, "vault")

    @Before
    fun setUp() {
        SystemReader.setInstance(IsolatedSystemReader(SystemReader.getInstance(), temp.newFolder("gitconfigs")))
        filesDir = temp.newFolder("filesDir")
        remoteDir = temp.newFolder("remote.git")
        remoteUri = "file://" + remoteDir.absolutePath
        val context = mockk<Context> { every { filesDir } returns this@JGitProviderPendingFilesTest.filesDir }
        val secretManager = mockk<SecretManager> {
            every { getToken() } returns "fake-token"
            every { getProvider() } returns "github"
        }
        provider = JGitProvider(context, secretManager, ConflictResolver(context), CommitGuard.NONE)
        VaultWriteGate.readOnly = false
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
        SystemReader.setInstance(null)
    }

    @Test
    fun `a clone in step with GitHub has nothing waiting`() = runBlocking {
        cloneSeededVault()

        assertEquals(emptyList<PendingFile>(), provider.pendingFiles())
    }

    @Test
    fun `unpushed commits and the working tree are listed, each with its kind`() = runBlocking {
        cloneSeededVault()
        vaultFile(OTHER).writeText("committed, never pushed\n")
        vaultFile(GONE).delete()
        assertTrue(provider.commit("ahead").isSuccess)
        vaultFile(STORY).writeText("modified\n")
        vaultFile(NEW).writeText("untracked\n")

        val files = requireNotNull(provider.pendingFiles()).associateBy { it.path }

        assertEquals(setOf(GONE, NEW, OTHER, STORY), files.keys)
        assertEquals(PendingFile.Kind.ADDED, files.getValue(OTHER).kind)
        assertEquals(PendingFile.Kind.ADDED, files.getValue(NEW).kind)
        assertEquals(PendingFile.Kind.MODIFIED, files.getValue(STORY).kind)
        assertEquals(PendingFile.Kind.DELETED, files.getValue(GONE).kind)
        assertNull(files.getValue(GONE).savedAt)
        assertNotNull(files.getValue(STORY).savedAt)
    }

    @Test
    fun `a file's earlier text is GitHub's side, even past an unpushed commit`() = runBlocking {
        cloneSeededVault()
        vaultFile(STORY).writeText("first edit\n")
        assertTrue(provider.commit("ahead").isSuccess)
        vaultFile(STORY).writeText("second edit\n")
        vaultFile(OTHER).writeText("new note\n")

        assertEquals(PendingTexts(BASE, "second edit\n"), provider.pendingTexts(STORY, 1_000))
        assertEquals(PendingTexts(null, "new note\n"), provider.pendingTexts(OTHER, 1_000))
        vaultFile(GONE).delete()
        assertEquals(PendingTexts(BASE, null), provider.pendingTexts(GONE, 1_000))
        // Past the limit, a side isn't read.
        assertEquals(PendingTexts(null, null), provider.pendingTexts(STORY, 4))
    }

    @Test
    fun `a push GitHub refuses says so`() = runBlocking {
        cloneSeededVault()
        pushRemoteEdit(STORY, "the other device's version\n")
        vaultFile(OTHER).writeText("local\n")
        assertTrue(provider.commit("ahead").isSuccess)

        val result = provider.push()

        assertTrue("got $result", result.exceptionOrNull() is PushRejectedException)
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun cloneSeededVault() {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
    }

    /** A bare "GitHub" holding [STORY] and [GONE] at [BASE]; returns its URI. */
    private fun seed(): String {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val seedDir = temp.newFolder("seed")
        Git.init().setInitialBranch("main").setDirectory(seedDir).call().use { git ->
            File(seedDir, STORY).apply { parentFile?.mkdirs() }.writeText(BASE)
            File(seedDir, GONE).apply { parentFile?.mkdirs() }.writeText(BASE)
            git.add().addFilepattern(".").call()
            git.commit().setMessage("seed").setAuthor("Seed", "seed@test.local").setSign(false).call()
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
        return remoteUri
    }

    /** Another device pushes an edit of [path]. */
    private fun pushRemoteEdit(path: String, content: String) {
        val otherDir = temp.newFolder()
        Git.cloneRepository().setURI(remoteUri).setDirectory(otherDir).setBranch("main").call().use { git ->
            File(otherDir, path).apply { parentFile?.mkdirs() }.writeText(content)
            git.add().addFilepattern(".").call()
            git.commit().setMessage("other device edit $path").setAuthor("Other", "other@test.local").setSign(false).call()
            git.push().call()
        }
    }

    private fun vaultFile(relativePath: String): File = File(vaultDir, relativePath).apply { parentFile?.mkdirs() }

    private companion object {
        const val STORY = "notes/story.md"
        const val OTHER = "notes/other.md"
        const val GONE = "notes/gone.md"
        const val NEW = "inbox/new.md"
        const val BASE = "base line\n"
    }
}
