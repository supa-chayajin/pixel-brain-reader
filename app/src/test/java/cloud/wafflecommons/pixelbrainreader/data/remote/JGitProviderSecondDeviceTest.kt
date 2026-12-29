package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyDeviceException
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePaths
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePlaces
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitGuard
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardFinding
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHold
import cloud.wafflecommons.pixelbrainreader.data.guard.StagedText
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictChoice
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictResolver
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncConflicts
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.treewalk.TreeWalk
import org.eclipse.jgit.util.SystemReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/**
 * A second device's git (15.0's SD3): it commits, pulls with a rebase, pushes and resolves its own
 * conflicts, as the phone does; a commit touching a path outside its places, or made before the
 * phone's confidentiality list was read, is held with nothing recorded; a new repository, a new
 * remote and a force-push stay refused, and resetting to GitHub stays the read-only device's. Real
 * JGit against temporary repositories, like JGitProviderReadOnlyTest.
 */
class JGitProviderSecondDeviceTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var remoteDir: File
    private lateinit var remoteUri: String
    private lateinit var provider: JGitProvider
    private var phoneListRead = true

    /** What the guard heard of a second device's holds (15.0's SD8), and how many reviews it ran. */
    private val heard = mutableListOf<SecondDeviceHold>()
    private var reviews = 0

    private val guard = object : CommitGuard {
        override fun review(changes: List<StagedText>): List<GuardFinding> {
            reviews++
            return emptyList()
        }
        override fun mentionsProtectedTerm(message: String): Boolean = false
        override fun ready(): Boolean = phoneListRead
        override fun heldOnSecondDevice(hold: SecondDeviceHeldException) {
            heard += hold.reason
        }
    }

    private val vaultDir: File
        get() = File(filesDir, "vault")

    @Before
    fun setUp() {
        SystemReader.setInstance(IsolatedSystemReader(SystemReader.getInstance(), temp.newFolder("gitconfigs")))
        filesDir = temp.newFolder("filesDir")
        remoteDir = temp.newFolder("remote.git")
        remoteUri = "file://" + remoteDir.absolutePath
        val context = mockk<Context> { every { filesDir } returns this@JGitProviderSecondDeviceTest.filesDir }
        val secretManager = mockk<SecretManager> {
            every { getToken() } returns "fake-token"
            every { getProvider() } returns "github"
        }
        provider = JGitProvider(context, secretManager, ConflictResolver(context), guard)
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    @After
    fun tearDown() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
        SystemReader.setInstance(null)
    }

    @Test
    fun `a second device commits and pushes the notes it may write`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        write(IDEA, "une idée\n")

        assertTrue(provider.commit("a note from the second device").isSuccess)
        assertTrue(provider.push().isSuccess)

        assertEquals(vaultHead(), remoteHead())
        assertEquals("une idée\n", remoteText(IDEA))
    }

    @Test
    fun `a change in the phone's places holds the whole commit, nothing recorded or sent`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        val headBefore = vaultHead()
        write(IDEA, "une idée\n")
        write(HABITS, "{}\n") // a stray write past the lowest writers

        val held = provider.commit("must be held").exceptionOrNull()

        assertTrue("got $held", held is SecondDeviceHeldException)
        assertEquals(listOf(HABITS), (held as SecondDeviceHeldException).paths)
        assertEquals("the guard's notice says why", listOf(SecondDeviceHold.OUTSIDE_PLACES), heard)
        assertEquals(headBefore, vaultHead())
        provider.push()
        assertEquals("nothing sent", headBefore, remoteHead())
        assertNull(remoteText(IDEA))
    }

    @Test
    fun `a move out of the phone's places is held at its old end, even when git pairs the rename`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        Git.open(vaultDir).use { git -> git.repository.config.apply { setString("diff", null, "renames", "true") }.save() }
        val moved = vaultFile("00_Inbox/feeds.json").apply { parentFile?.mkdirs() }
        assertTrue(vaultFile(FEEDS).renameTo(moved))

        val held = provider.commit("must be held").exceptionOrNull()

        assertTrue("got $held", held is SecondDeviceHeldException)
        assertEquals(listOf(FEEDS), (held as SecondDeviceHeldException).paths)
    }

    @Test
    fun `before the phone's list is read every commit is held`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        phoneListRead = false
        val headBefore = vaultHead()
        write(IDEA, "une idée\n")

        val held = provider.commit("must be held").exceptionOrNull()

        assertTrue("got $held", held is SecondDeviceHeldException)
        assertEquals(emptyList<String>(), (held as SecondDeviceHeldException).paths)
        assertTrue(held.message.orEmpty().contains("confidentiality list"))
        assertEquals("the guard's notice says why", listOf(SecondDeviceHold.WAITING_FOR_LIST), heard)
        assertEquals(headBefore, vaultHead())
    }

    @Test
    fun `the guard page's check holds where a commit would, telling the guard why (15_0's SD8)`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        phoneListRead = false
        write(IDEA, "une idée\n")
        val reviewsBefore = reviews

        val checked = provider.reviewPendingChanges().exceptionOrNull()

        assertTrue("got $checked", checked is SecondDeviceHeldException)
        assertEquals(listOf(SecondDeviceHold.WAITING_FOR_LIST), heard)
        assertEquals("no review says it would go through", reviewsBefore, reviews)

        phoneListRead = true
        assertEquals(emptyList<GuardFinding>(), provider.reviewPendingChanges().getOrThrow())
        assertEquals(reviewsBefore + 1, reviews)
    }

    @Test
    fun `the phone's and the read-only device's rules are unchanged`() = runBlocking {
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        phoneListRead = false
        write(HABITS, "{}\n")
        assertTrue("the phone writes its places, whatever the list", provider.commit("the phone's habits").isSuccess)

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        write(IDEA, "une idée\n")
        assertTrue(provider.commit("never").exceptionOrNull() is ReadOnlyDeviceException)
        assertTrue(provider.push().exceptionOrNull() is ReadOnlyDeviceException)
    }

    @Test
    fun `a second device's pull rebases its own commit onto GitHub's, then pushes it`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        write(IDEA, "une idée\n")
        assertTrue(provider.commit("a note from the second device").isSuccess)
        pushRemoteEdit(STORY, REMOTE)
        val remoteBefore = remoteHead()

        assertTrue(provider.pull() is SyncResult.Success)
        assertTrue(provider.push().isSuccess)

        assertEquals(REMOTE, vaultFile(STORY).readText())
        assertEquals(vaultHead(), remoteHead())
        assertEquals("rebased onto GitHub's, no merge commit", listOf(remoteBefore.name), parentsOf(vaultHead()))
        assertEquals("une idée\n", remoteText(IDEA))
    }

    @Test
    fun `a second device resolves its own conflict, its copy named after it`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        vaultFile(STORY).writeText(LOCAL)
        assertTrue(provider.commit("the second device's edit").isSuccess)
        pushRemoteEdit(STORY, REMOTE)

        assertTrue(provider.pull() is SyncResult.ResolvedWithConflicts)
        assertEquals(listOf(STORY), provider.pendingConflict()?.paths)
        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Both)).getOrThrow())

        assertEquals(REMOTE, vaultFile(STORY).readText())
        assertEquals(LOCAL, vaultFile("notes/story (second appareil).md").readText())
        assertEquals("the backups gone", setOf("story.md", "story (second appareil).md"), vaultFile("notes").list()?.toSet())
        assertEquals(vaultHead(), remoteHead())
        assertNull(provider.pendingConflict())
    }

    @Test
    fun `a second device's resolution is held as its commits are, the guard told why (15_1's GR)`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        vaultFile(STORY).writeText(LOCAL)
        assertTrue(provider.commit("the second device's edit").isSuccess)
        pushRemoteEdit(STORY, REMOTE)
        assertTrue(provider.pull() is SyncResult.ResolvedWithConflicts)
        pushRemoteEdit(STORY, LOCAL) // GitHub caught up: nothing conflicts any more
        val headBefore = vaultHead()
        val remoteBefore = remoteHead()

        write(IDEA, "une idée\n")
        phoneListRead = false
        val waiting = provider.resolveConflicts(emptyMap()).exceptionOrNull()
        assertTrue("got $waiting", waiting is SecondDeviceHeldException)
        assertEquals(listOf(SecondDeviceHold.WAITING_FOR_LIST), heard)

        phoneListRead = true
        write(HABITS, "{}\n") // a stray write past the lowest writers
        val outside = provider.resolveConflicts(emptyMap()).exceptionOrNull()
        assertEquals(listOf(HABITS), (outside as SecondDeviceHeldException).paths)
        assertEquals(listOf(SecondDeviceHold.WAITING_FOR_LIST, SecondDeviceHold.OUTSIDE_PLACES), heard)

        assertEquals("the branch is where it was", headBefore, vaultHead())
        assertEquals("nothing sent", remoteBefore, remoteHead())
        assertEquals("the conflict still waits", listOf(STORY), provider.pendingConflict()?.paths)
        assertEquals("une idée\n", vaultFile(IDEA).readText())
    }

    @Test
    fun `a second device never starts a repository, changes the remote or force-pushes`() = runBlocking {
        becomeSecondDevice()
        assertTrue(provider.setupRepository(null, "main").exceptionOrNull() is ReadOnlyDeviceException)
        assertTrue(provider.setupRepository(seed(), "main").isSuccess)
        write(IDEA, "une idée\n")

        assertTrue(provider.setRemote("file:///elsewhere").exceptionOrNull() is ReadOnlyDeviceException)
        assertTrue(provider.commitAndForcePush("never").exceptionOrNull() is ReadOnlyDeviceException)
        assertTrue("resetting to GitHub is the read-only device's", provider.resetToRemote().isFailure)
        assertEquals("une idée\n", vaultFile(IDEA).readText())
        Git.open(vaultDir).use { git -> assertEquals(remoteUri, git.repository.config.getString("remote", "origin", "url")) }
    }

    @Test
    fun `a conflict's copy is named after the device that kept it`() {
        assertEquals("notes/story (téléphone).md", SyncConflicts.copyPath(STORY))
        VaultWriteGate.follow(DeviceKind.SECOND)
        assertEquals("notes/story (second appareil).md", SyncConflicts.copyPath(STORY))
    }

    // ------------------------------------------------------------------ helpers

    /** This device becomes a second device, its places SecondDevicePaths' (its id [DEVICE_ID], no mission log). */
    private fun becomeSecondDevice() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        VaultWriteGate.places = object : SecondDevicePlaces {
            override fun allows(path: String) = SecondDevicePaths.allows(path, TODAY, DEVICE_ID, null)
            override fun allowsFolder(folder: String) = SecondDevicePaths.allowsFolder(folder, TODAY, DEVICE_ID, null)
        }
    }

    /** A bare "GitHub" holding a note and one of the phone's files; returns its URI. */
    private fun seed(): String {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val seedDir = temp.newFolder("seed")
        Git.init().setInitialBranch("main").setDirectory(seedDir).call().use { git ->
            File(seedDir, STORY).apply { parentFile?.mkdirs() }.writeText(BASE)
            File(seedDir, FEEDS).apply { parentFile?.mkdirs() }.writeText(FEEDS_TEXT)
            git.add().addFilepattern(".").call()
            git.commit().setMessage("seed").setAuthor("Seed", "seed@test.local").setSign(false).call()
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
        return remoteUri
    }

    /** The phone (another clone) pushes an edit of [path]. */
    private fun pushRemoteEdit(path: String, content: String) {
        val phoneDir = temp.newFolder()
        Git.cloneRepository().setURI(remoteUri).setDirectory(phoneDir).setBranch("main").call().use { git ->
            File(phoneDir, path).apply { parentFile?.mkdirs() }.writeText(content)
            git.add().addFilepattern(".").call()
            git.commit().setMessage("phone edit $path").setAuthor("Phone", "phone@test.local").setSign(false).call()
            git.push().call()
        }
    }

    private fun write(relativePath: String, text: String) {
        vaultFile(relativePath).apply { parentFile?.mkdirs() }.writeText(text)
    }

    private fun vaultFile(relativePath: String): File = File(vaultDir, relativePath)

    private fun vaultHead(): ObjectId = Git.open(vaultDir).use { requireNotNull(it.repository.resolve("HEAD")) }

    private fun remoteHead(): ObjectId = Git.open(remoteDir).use { requireNotNull(it.repository.resolve("refs/heads/main")) }

    private fun parentsOf(id: ObjectId): List<String> = Git.open(vaultDir).use { git ->
        RevWalk(git.repository).use { walk -> walk.parseCommit(id).parents.map { it.name } }
    }

    /** [path]'s text in GitHub's newest commit, null when it isn't there. */
    private fun remoteText(path: String): String? = Git.open(remoteDir).use { git ->
        val repo = git.repository
        RevWalk(repo).use { walk ->
            val tree = walk.parseCommit(repo.resolve("refs/heads/main")).tree
            TreeWalk.forPath(repo, path, tree)?.use { String(repo.open(it.getObjectId(0)).bytes, Charsets.UTF_8) }
        }
    }

    private companion object {
        const val STORY = "notes/story.md"
        const val IDEA = "00_Inbox/idea.md"
        const val FEEDS = "10_Journal/data/config/feeds.json"
        const val HABITS = "10_Journal/data/habits/log_2026.json"
        const val FEEDS_TEXT = "{\"feeds\": []}\n"
        const val BASE = "base line\n"
        const val LOCAL = "the second device's version\n"
        const val REMOTE = "the phone's version\n"
        const val DEVICE_ID = "0a1b2c3d"
        val TODAY: LocalDate = LocalDate.of(2026, 12, 18)
    }
}
