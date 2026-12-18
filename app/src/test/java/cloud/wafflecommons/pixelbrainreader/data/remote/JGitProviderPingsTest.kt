package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitGuard
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictResolver
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.util.SystemReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 15.0's VP: the vault pings' look at GitHub (settled decisions 6 and 18 as amended on 2026-12-18)
 * reads GitHub's head without fetching, then fetches without touching the vault: real JGit against
 * temporary repositories, like JGitProviderReadOnlyTest.
 */
class JGitProviderPingsTest {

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
        val context = mockk<Context> { every { filesDir } returns this@JGitProviderPingsTest.filesDir }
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
    fun `GitHub's head is read without fetching anything`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val seen = provider.trackedHead()
        val desktop = pushDesktopEdit(STORY, "the desktop's version\n")

        assertEquals(desktop.name, provider.remoteHead())
        // Nothing came: the tracked ref stays, and the desktop's commit isn't here.
        assertEquals(seen, provider.trackedHead())
        Git.open(vaultDir).use { assertFalse(it.repository.objectDatabase.has(desktop)) }
    }

    @Test
    fun `a fetch only moves the remote-tracking ref and leaves the vault as it was`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val head = provider.headId()!!
        val seen = provider.trackedHead()!!
        val desktop = pushDesktopEdit(STORY, "the desktop's version\n")

        assertTrue(provider.fetchOnly().isSuccess)

        assertEquals(desktop.name, provider.trackedHead())
        assertEquals(head, provider.headId())
        assertEquals(BASE, File(vaultDir, STORY).readText())
        Git.open(vaultDir).use { assertTrue(it.status().call().isClean) }
        // What waits is told from git alone: where the two meet, and when the desktop committed.
        assertEquals(head, provider.mergeBase(head, desktop.name))
        assertEquals(commitMillis(desktop), provider.newestCommitTime(seen, desktop.name))
        assertNull(provider.newestCommitTime(desktop.name, desktop.name))
    }

    @Test
    fun `the newest of several new commits dates the look, the closest to their push`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val seen = provider.trackedHead()!!
        pushDesktopEdit(STORY, "one\n", whenSeconds = 1_800_000_000)
        val second = pushDesktopEdit(OTHER, "two\n", whenSeconds = 1_800_000_600)

        assertTrue(provider.fetchOnly().isSuccess)

        assertEquals(second.name, provider.trackedHead())
        assertEquals(commitMillis(second), provider.newestCommitTime(seen, second.name))
    }

    @Test
    fun `the pings' strict reads throw where the digest's read nothing, an absent file still reads null`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val head = provider.headId()!!

        // A commit this clone doesn't hold.
        assertTrue(runCatching { provider.changesBetween(MISSING, head, strict = true) }.isFailure)
        assertEquals(emptyList<ChangedPath>(), provider.changesBetween(MISSING, head))
        assertTrue(runCatching { provider.getFileContentAtCommit(STORY, MISSING, strict = true) }.isFailure)
        assertNull(provider.getFileContentAtCommit(STORY, MISSING))
        assertTrue(runCatching { provider.mergeBase(MISSING, head) }.isFailure)
        // A file that isn't at that commit is no failure.
        assertNull(provider.getFileContentAtCommit("notes/absent.md", head, strict = true))
        assertEquals(BASE, provider.getFileContentAtCommit(STORY, head, strict = true))
    }

    @Test
    fun `GitHub's history rewritten shares nothing with the clone's`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val head = provider.headId()!!
        val rewritten = forcePushUnrelatedHistory()

        assertTrue(provider.fetchOnly().isSuccess)

        assertEquals(rewritten.name, provider.trackedHead())
        assertNull(provider.mergeBase(head, rewritten.name))
        assertEquals(head, provider.headId())
    }

    @Test
    fun `a read-only device fetches the same way, its vault unchanged`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        VaultWriteGate.readOnly = true
        val head = provider.headId()
        val desktop = pushDesktopEdit(STORY, "the desktop's version\n")

        assertEquals(desktop.name, provider.remoteHead())
        assertTrue(provider.fetchOnly().isSuccess)

        assertEquals(desktop.name, provider.trackedHead())
        assertEquals(head, provider.headId())
        assertEquals(BASE, File(vaultDir, STORY).readText())
    }

    @Test
    fun `without a clone nothing is read or fetched`() = runBlocking {
        assertNull(provider.remoteHead())
        assertNull(provider.trackedHead())
        assertTrue(provider.fetchOnly().isFailure)
        assertNull(provider.mergeBase("a", "b"))
    }

    /** A bare "GitHub" holding [STORY] at [BASE]; returns its URI. */
    private fun seed(): String {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val seedDir = temp.newFolder("seed")
        Git.init().setInitialBranch("main").setDirectory(seedDir).call().use { git ->
            File(seedDir, STORY).apply { parentFile?.mkdirs() }.writeText(BASE)
            git.add().addFilepattern(".").call()
            git.commit().setMessage("seed").setAuthor("Seed", "seed@test.local").setSign(false).call()
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
        return remoteUri
    }

    /** The desktop (another clone) pushes an edit of [path], committed at [whenSeconds] when given. */
    private fun pushDesktopEdit(path: String, content: String, whenSeconds: Long? = null): ObjectId {
        val desktopDir = temp.newFolder()
        return Git.cloneRepository().setURI(remoteUri).setDirectory(desktopDir).setBranch("main").call().use { git ->
            File(desktopDir, path).apply { parentFile?.mkdirs() }.writeText(content)
            git.add().addFilepattern(".").call()
            val commit = git.commit().setMessage("desktop edit $path").setSign(false)
            if (whenSeconds != null) {
                val ident = PersonIdent("Desktop", "desktop@test.local", Instant.ofEpochSecond(whenSeconds), ZoneOffset.UTC)
                commit.setAuthor(ident).setCommitter(ident)
            } else {
                commit.setAuthor("Desktop", "desktop@test.local")
            }
            val id = commit.call().id
            git.push().call()
            id
        }
    }

    /** GitHub's main replaced by a history of its own (a force push), sharing no commit with the clone. */
    private fun forcePushUnrelatedHistory(): ObjectId {
        val dir = temp.newFolder()
        return Git.init().setInitialBranch("main").setDirectory(dir).call().use { git ->
            File(dir, OTHER).apply { parentFile?.mkdirs() }.writeText("a new start\n")
            git.add().addFilepattern(".").call()
            val id = git.commit().setMessage("new root").setAuthor("Desktop", "desktop@test.local").setSign(false).call().id
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).setForce(true).call()
            id
        }
    }

    private fun commitMillis(id: ObjectId): Long =
        Git.open(remoteDir).use { git -> RevWalk(git.repository).use { it.parseCommit(id).commitTime * 1000L } }

    private companion object {
        const val STORY = "notes/story.md"
        const val OTHER = "notes/other.md"
        const val BASE = "base line\n"
        const val MISSING = "0123456789abcdef0123456789abcdef01234567"
    }
}
