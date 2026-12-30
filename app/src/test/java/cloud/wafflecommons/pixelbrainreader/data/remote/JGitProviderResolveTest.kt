package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyDeviceException
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.AllowEntry
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitGuard
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.ConfidentialityScanner
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardFinding
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardSettings
import cloud.wafflecommons.pixelbrainreader.data.guard.StagedText
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictChangedException
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictChoice
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictFile
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictResolver
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncConflicts
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.RepositoryState
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.treewalk.TreeWalk
import org.eclipse.jgit.util.SystemReader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * The sync conflict screen's git side (12.15, S1), on REAL JGit repositories: a phone clone (the
 * provider) and a desktop pushing to the same bare remote. A conflict is remembered and pauses the
 * pull; resolving lands ONE commit on top of GitHub's with each file's choice, git merging every
 * other change, the backups gone, pushed.
 */
class JGitProviderResolveTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var remoteDir: File
    private lateinit var remoteUri: String
    private lateinit var provider: JGitProvider

    private val vaultDir: File get() = File(filesDir, "vault")

    /** The real scanner; it protects no name until a test sets one, and counts what it read. */
    private var guardSettings = GuardSettings()
    private var reviews = 0
    private val guard = object : CommitGuard {
        override fun review(changes: List<StagedText>): List<GuardFinding> {
            reviews++
            return ConfidentialityScanner.review(changes, guardSettings)
        }
        override fun mentionsProtectedTerm(message: String): Boolean = false
    }

    @Before
    fun setUp() {
        SystemReader.setInstance(IsolatedSystemReader(SystemReader.getInstance(), temp.newFolder("gitconfigs")))
        filesDir = temp.newFolder("filesDir")
        remoteDir = temp.newFolder("remote.git")
        remoteUri = "file://" + remoteDir.absolutePath
        val context = mockk<Context> { every { filesDir } returns this@JGitProviderResolveTest.filesDir }
        val secretManager = mockk<SecretManager> {
            every { getToken() } returns "fake-token"
            every { getProvider() } returns "github"
        }
        provider = JGitProvider(context, secretManager, ConflictResolver(context), guard)
    }

    @After
    fun tearDown() {
        SystemReader.setInstance(null)
        VaultWriteGate.readOnly = false
    }

    /** The phone edits [STORY] (and [OTHER] when [localOther] is set) while the desktop edits [STORY]: a pull conflicts. */
    private suspend fun conflictOnStory(localOther: String? = null, alsoNew: Boolean = false) {
        seedRemote(mapOf(STORY to BASE, OTHER to BASE_Y))
        assertTrue(provider.setupRepository(remoteUri, "main").isSuccess)
        vaultFile(STORY).writeText(LOCAL)
        localOther?.let { vaultFile(OTHER).writeText(it) }
        if (alsoNew) vaultFile(NEW).apply { parentFile?.mkdirs() }.writeText("une note du téléphone\n")
        assertTrue(provider.commit("phone edits").isSuccess)
        pushRemoteEdit(STORY, REMOTE)
        assertTrue(provider.pull() is SyncResult.ResolvedWithConflicts)
    }

    // --- The pause ---

    @Test
    fun `a conflict is remembered, and later pulls pause without a new backup`() = runBlocking {
        val stops = AtomicInteger()
        val listening = launch(Dispatchers.Unconfined) { provider.conflictStops.collect { stops.incrementAndGet() } }
        conflictOnStory()

        val pending = provider.pendingConflict()
        assertNotNull(pending)
        assertEquals(listOf(STORY), pending!!.paths)
        assertEquals(1, pending.backups.size)
        assertEquals(remoteHead().name, pending.remote)

        val again = provider.pull()
        assertTrue("got $again", again is SyncResult.ConflictPending)
        assertEquals(listOf(STORY), (again as SyncResult.ConflictPending).paths)
        assertEquals(1, conflictBackups().size)

        // The stop, then the pause: each opens the conflict screen.
        withTimeout(5_000) { while (stops.get() < 2) delay(10) }
        listening.cancel()
        assertEquals(2, stops.get())
    }

    @Test
    fun `once GitHub's side matches the phone's, nothing conflicts and resolving just resumes`() = runBlocking {
        conflictOnStory()
        pushRemoteEdit(STORY, LOCAL) // the desktop took the phone's version
        Git.open(vaultDir).use { it.fetch().setRemote("origin").call() } // a history step fetched it meanwhile

        assertEquals(emptyList<ConflictFile>(), provider.conflictFiles().getOrThrow())

        assertTrue(provider.resolveConflicts(emptyMap()).getOrThrow())
        assertEquals(LOCAL, vaultFile(STORY).readText())
        assertEquals(remoteHead(), vaultHead())
        assertNull(provider.pendingConflict())
        assertEquals(emptyList<File>(), conflictBackups())
        assertTrue("the next pull runs again", provider.pull() is SyncResult.Success)
    }

    @Test
    fun `the conflict's files carry both versions and git's marked merge`() = runBlocking {
        conflictOnStory()

        val files = provider.conflictFiles().getOrThrow()

        assertEquals(1, files.size)
        val story = files.single()
        assertEquals(STORY, story.path)
        assertEquals(LOCAL, story.mine)
        assertEquals(REMOTE, story.theirs)
        val merged = story.merged!!
        assertTrue(merged, merged.contains("<<<<<<< téléphone"))
        assertTrue(merged.contains(LOCAL.trim()))
        assertTrue(merged.contains(REMOTE.trim()))
        assertTrue(merged.contains(">>>>>>> GitHub"))
        assertFalse(story.isData)
    }

    // --- The choices ---

    @Test
    fun `keeping mine lands one commit on GitHub's, git merging the rest, the backups gone, pushed`() = runBlocking {
        conflictOnStory(alsoNew = true)
        pushRemoteEdit(OTHER, REMOTE_Y) // the desktop also changed a file the phone didn't
        val github = remoteHead()

        val pushed = provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).getOrThrow()

        assertTrue(pushed)
        assertEquals(LOCAL, vaultFile(STORY).readText())
        assertEquals(REMOTE_Y, vaultFile(OTHER).readText())
        assertTrue(vaultFile(NEW).isFile)
        assertEquals(emptyList<File>(), conflictBackups())
        assertNull(provider.pendingConflict())
        Git.open(vaultDir).use { git ->
            assertEquals(RepositoryState.SAFE, git.repository.repositoryState)
            assertTrue(git.status().call().isClean)
            val head = git.repository.parseCommit(git.repository.resolve("HEAD"))
            assertEquals(1, head.parentCount)
            assertEquals(github, head.getParent(0).id)
            assertEquals(head.id, remoteHead())
        }
        assertTrue("the next pull runs again", provider.pull() is SyncResult.Success)
    }

    @Test
    fun `keeping theirs takes GitHub's text, and nothing of the phone's is left to push`() = runBlocking {
        conflictOnStory()
        val github = remoteHead()

        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Theirs)).getOrThrow())

        assertEquals(REMOTE, vaultFile(STORY).readText())
        assertEquals(github, vaultHead())
        assertEquals(github, remoteHead())
        assertNull(provider.pendingConflict())
    }

    @Test
    fun `an edited text is what lands`() = runBlocking {
        conflictOnStory()

        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Edited("fusion faite à la main\n"))).getOrThrow())

        assertEquals("fusion faite à la main\n", vaultFile(STORY).readText())
        assertEquals(vaultHead(), remoteHead())
    }

    @Test
    fun `keeping both leaves GitHub's in place and the phone's beside it`() = runBlocking {
        conflictOnStory()

        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Both)).getOrThrow())

        assertEquals(REMOTE, vaultFile(STORY).readText())
        assertEquals(LOCAL, vaultFile("notes/story (téléphone).md").readText())
        assertEquals(vaultHead(), remoteHead())
    }

    // --- What isn't text ---

    @Test
    fun `a conflicting picture is told as two pictures, never as text`() = runBlocking {
        conflictOn(PICTURE, base = bytes(1), here = bytes(2, size = 700), there = bytes(3))

        val file = provider.conflictFiles().getOrThrow().single()

        assertEquals(PICTURE, file.path)
        assertNull(file.mine ?: file.theirs ?: file.merged)
        val media = file.media!!
        assertArrayEquals(bytes(2, size = 700), media.mine!!.picture)
        assertEquals(700L, media.mine.size)
        assertArrayEquals(bytes(3), media.theirs!!.picture)
    }

    @Test
    fun `a file of another kind has its size alone, a side that deleted it nothing`() = runBlocking {
        conflictOn("docs/plan.pdf", base = bytes(1), here = null, there = bytes(3))

        val media = provider.conflictFiles().getOrThrow().single().media!!

        assertNull(media.mine)
        assertEquals(400L, media.theirs!!.size)
        assertNull(media.theirs.picture)
        assertTrue(provider.resolveConflicts(mapOf("docs/plan.pdf" to ConflictChoice.Mine)).getOrThrow())
        assertFalse(vaultFile("docs/plan.pdf").exists())
        assertEquals(vaultHead(), remoteHead())
    }

    @Test
    fun `a picture kept from the phone is its own, byte for byte`() = runBlocking {
        conflictOn(PICTURE, base = bytes(1), here = bytes(2), there = bytes(3))
        assertTrue(provider.resolveConflicts(mapOf(PICTURE to ConflictChoice.Mine)).getOrThrow())
        assertArrayEquals(bytes(2), vaultFile(PICTURE).readBytes())
        assertArrayEquals("pushed as it is", bytes(2), pushed(PICTURE))
    }

    @Test
    fun `a picture kept from GitHub is its own, byte for byte`() = runBlocking {
        conflictOn(PICTURE, base = bytes(1), here = bytes(2), there = bytes(3))
        assertTrue(provider.resolveConflicts(mapOf(PICTURE to ConflictChoice.Theirs)).getOrThrow())
        assertArrayEquals(bytes(3), vaultFile(PICTURE).readBytes())
        assertArrayEquals(bytes(3), pushed(PICTURE))
    }

    @Test
    fun `both pictures kept, each is its own, byte for byte`() = runBlocking {
        conflictOn(PICTURE, base = bytes(1), here = bytes(2), there = bytes(3))
        assertTrue(provider.resolveConflicts(mapOf(PICTURE to ConflictChoice.Both)).getOrThrow())
        assertArrayEquals(bytes(3), pushed(PICTURE))
        assertArrayEquals(bytes(2), pushed("photos/tour (téléphone).jpg"))
        assertEquals(emptyList<File>(), conflictBackups())
    }

    @Test
    fun `a note in another encoding is kept as it was written`() = runBlocking {
        // "café" as an old Windows program saves it: not UTF-8, so no text to show or to merge.
        val latin = "un caf\u00E9 ici\n".toByteArray(Charsets.ISO_8859_1)
        conflictOn(STORY, base = BASE.toByteArray(), here = latin, there = REMOTE.toByteArray())

        assertNotNull(provider.conflictFiles().getOrThrow().single().media)
        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).getOrThrow())
        assertArrayEquals(latin, pushed(STORY))
    }

    // --- When GitHub moves again ---

    @Test
    fun `a new conflict without a choice aborts and keeps the conflict, the phone's work intact`() = runBlocking {
        conflictOnStory(localOther = LOCAL_Y)
        pushRemoteEdit(OTHER, REMOTE_Y) // after the pull stopped: OTHER now conflicts too

        val result = provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine))

        val error = result.exceptionOrNull()
        assertTrue("got $result", error is ConflictChangedException)
        assertEquals(listOf(OTHER), (error as ConflictChangedException).paths)
        assertNotNull(provider.pendingConflict())
        assertEquals(LOCAL, vaultFile(STORY).readText())
        assertEquals(LOCAL_Y, vaultFile(OTHER).readText())
        Git.open(vaultDir).use { git -> assertEquals(RepositoryState.SAFE, git.repository.repositoryState) }
    }

    // --- The guard (15.1, GR) ---

    @Test
    fun `a held name never leaves with a resolution that ends without a conflict`() = runBlocking {
        conflictOnStory()
        val phoneHead = vaultHead()
        pushRemoteEdit(STORY, LOCAL) // GitHub caught up with the phone: nothing conflicts any more
        val github = remoteHead()
        protect()
        vaultFile(OTHER).writeText(HELD) // typed while the conflict waited

        val held = provider.resolveConflicts(emptyMap()).exceptionOrNull()

        assertTrue("got $held", held is CommitHeldException)
        assertEquals(listOf(OTHER), (held as CommitHeldException).findings.map { it.path })
        assertStillWaiting(phoneHead, github)

        guardSettings = guardSettings.copy(allowed = listOf(AllowEntry(OTHER, held.findings.single().ruleKey)))
        assertTrue("allowed, it goes", provider.resolveConflicts(emptyMap()).getOrThrow())
        assertEquals(HELD, vaultFile(OTHER).readText())
        assertEquals(vaultHead(), remoteHead())
        assertNull(provider.pendingConflict())
    }

    @Test
    fun `a held name never leaves with a conflict settled by a choice`() = runBlocking {
        conflictOnStory()
        val phoneHead = vaultHead()
        val github = remoteHead()
        protect()
        vaultFile(OTHER).writeText(HELD)

        val held = provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).exceptionOrNull()

        assertTrue("got $held", held is CommitHeldException)
        assertStillWaiting(phoneHead, github)
    }

    @Test
    fun `a name typed in the merged text holds the resolution, the branch back where it was`() = runBlocking {
        conflictOnStory()
        val phoneHead = vaultHead()
        val github = remoteHead()
        protect()

        val held = provider.resolveConflicts(mapOf(STORY to ConflictChoice.Edited("fusion, appeler $NAME\n"))).exceptionOrNull()

        assertTrue("got $held", held is CommitHeldException)
        assertEquals(listOf(STORY), (held as CommitHeldException).findings.map { it.path })
        assertEquals("the phone's own version is back in the file", LOCAL, vaultFile(STORY).readText())
        assertStillWaiting(phoneHead, github)
    }

    @Test
    fun `a name protected after its text was committed is found by the guard's page too, not only by the resolution`() = runBlocking {
        conflictOnStory(localOther = HELD)
        assertTrue("nothing is protected yet", provider.reviewPendingChanges().getOrThrow().isEmpty())
        protect()

        val held = provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).exceptionOrNull() as CommitHeldException

        // The page it sends the owner to shows it, so it can be settled there.
        assertEquals(listOf(OTHER), held.findings.map { it.path })
        assertEquals(held.findings, provider.reviewPendingChanges().getOrThrow())

        guardSettings = guardSettings.copy(allowed = listOf(AllowEntry(OTHER, held.findings.single().ruleKey)))
        assertTrue(provider.reviewPendingChanges().getOrThrow().isEmpty())
        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).getOrThrow())

        // Without a conflict, a commit adds to the last one alone: what is in it isn't asked about again.
        protect()
        vaultFile(NEW).apply { parentFile?.mkdirs() }.writeText("une note du téléphone\n")
        assertTrue(provider.reviewPendingChanges().getOrThrow().isEmpty())
    }

    @Test
    fun `every resolution is checked, with or without a conflict`() = runBlocking {
        conflictOnStory()
        var before = reviews
        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).getOrThrow())
        assertEquals("before the fold, then the settled files", before + 2, reviews)

        vaultFile(OTHER).writeText(LOCAL_Y)
        assertTrue(provider.commit("phone edits again").isSuccess)
        pushRemoteEdit(OTHER, REMOTE_Y)
        assertTrue(provider.pull() is SyncResult.ResolvedWithConflicts)
        pushRemoteEdit(OTHER, LOCAL_Y)
        before = reviews
        assertTrue(provider.resolveConflicts(emptyMap()).getOrThrow())
        assertEquals("before the fold", before + 1, reviews)
    }

    @Test
    fun `a read-only device resolves nothing`() = runBlocking {
        conflictOnStory()
        VaultWriteGate.readOnly = true

        assertTrue(provider.resolveConflicts(mapOf(STORY to ConflictChoice.Mine)).exceptionOrNull() is ReadOnlyDeviceException)
    }

    // --- Pure ---

    @Test
    fun `the remembered conflict reads back, and a copy is named after the phone`() {
        val pending = cloud.wafflecommons.pixelbrainreader.data.sync.PendingConflict("abc123", listOf("a b/c.md", "d.json"), listOf("a b/c_sync_conflict_1.md"))
        assertEquals(pending, SyncConflicts.decode(SyncConflicts.encode(pending)))
        assertNull(SyncConflicts.decode("garbage"))
        assertEquals("notes/story (téléphone).md", SyncConflicts.copyPath("notes/story.md"))
        assertEquals("README (téléphone)", SyncConflicts.copyPath("README"))
        assertEquals("a.b/c (téléphone).json", SyncConflicts.copyPath("a.b/c.json"))
    }

    // --- Helpers (as JGitProviderConflictTest) ---

    /** [NAME] is protected from now on. */
    private fun protect() {
        guardSettings = GuardSettings(terms = listOf(NAME))
    }

    /** The resolution was refused: the phone's commits, the conflict and GitHub are what they were, no rebase left open. */
    private suspend fun assertStillWaiting(phoneHead: ObjectId, github: ObjectId) {
        assertEquals("the phone's commits", phoneHead, vaultHead())
        assertEquals("GitHub", github, remoteHead())
        assertNotNull("the conflict", provider.pendingConflict())
        Git.open(vaultDir).use { git -> assertEquals(RepositoryState.SAFE, git.repository.repositoryState) }
    }

    /** [path] is [base] on both sides, then [here] on the phone and [there] on the desktop (null: deleted): a pull conflicts. */
    private suspend fun conflictOn(path: String, base: ByteArray, here: ByteArray?, there: ByteArray?) {
        seedRemoteBytes(mapOf(path to base))
        assertTrue(provider.setupRepository(remoteUri, "main").isSuccess)
        put(vaultFile(path), here)
        assertTrue(provider.commit("phone edits").isSuccess)
        pushRemoteBytes(path, there)
        assertTrue(provider.pull() is SyncResult.ResolvedWithConflicts)
    }

    /** Bytes no text has, as a picture's: every value, zeros included, from [seed] on. */
    private fun bytes(seed: Int, size: Int = 400) = ByteArray(size) { (it * 7 + seed).toByte() }

    private fun put(file: File, bytes: ByteArray?) {
        if (bytes == null) file.delete() else file.apply { parentFile?.mkdirs() }.writeBytes(bytes)
    }

    /** What GitHub has at [path] now. */
    private fun pushed(path: String): ByteArray = Git.open(remoteDir).use { git ->
        val tree = git.repository.parseCommit(git.repository.resolve("refs/heads/main")).tree
        TreeWalk.forPath(git.repository, path, tree).use { git.repository.open(it.getObjectId(0)).bytes }
    }

    private fun seedRemote(files: Map<String, String>) = seedRemoteBytes(files.mapValues { it.value.toByteArray() })

    private fun seedRemoteBytes(files: Map<String, ByteArray>) {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val seedDir = temp.newFolder("seed")
        Git.init().setInitialBranch("main").setDirectory(seedDir).call().use { git ->
            files.forEach { (path, content) -> put(File(seedDir, path), content) }
            git.add().addFilepattern(".").call()
            git.commit().setMessage("seed").setAuthor("Seed", "seed@test.local").setSign(false).call()
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
    }

    private fun pushRemoteEdit(path: String, content: String) = pushRemoteBytes(path, content.toByteArray())

    private fun pushRemoteBytes(path: String, content: ByteArray?) {
        val collabDir = temp.newFolder()
        Git.cloneRepository().setURI(remoteUri).setDirectory(collabDir).setBranch("main").call().use { git ->
            put(File(collabDir, path), content)
            git.add().addFilepattern(".").call()
            git.add().addFilepattern(".").setUpdate(true).call()
            git.commit().setMessage("desktop edit $path").setAuthor("Desktop", "desktop@test.local").setSign(false).call()
            git.push().call()
        }
    }

    private fun vaultFile(relativePath: String): File = File(vaultDir, relativePath)

    private fun vaultHead(): ObjectId = Git.open(vaultDir).use { requireNotNull(it.repository.resolve("HEAD")) }

    private fun remoteHead(): ObjectId = Git.open(remoteDir).use { requireNotNull(it.repository.resolve("refs/heads/main")) }

    private fun conflictBackups(): List<File> =
        vaultDir.walkTopDown()
            .filter { it.isFile && !it.path.contains("${File.separator}.git${File.separator}") }
            .filter { it.name.contains("_sync_conflict_") }
            .toList()

    private companion object {
        const val STORY = "notes/story.md"
        const val OTHER = "notes/autre.md"
        const val NEW = "notes/nouvelle.md"
        const val PICTURE = "photos/tour.jpg"
        const val BASE = "ligne de base\n"
        const val BASE_Y = "contenu initial Y\n"
        const val LOCAL = "version du téléphone\n"
        const val LOCAL_Y = "Y vu par le téléphone\n"
        const val REMOTE = "version du bureau\n"
        const val REMOTE_Y = "Y vu par le bureau\n"
        const val NAME = "Acme"
        const val HELD = "contenu initial Y\nappeler $NAME\n"
    }
}
