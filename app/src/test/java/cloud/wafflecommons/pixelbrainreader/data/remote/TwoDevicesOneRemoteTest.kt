package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePaths
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePlaces
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitGuard
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardFinding
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.StagedText
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictChoice
import cloud.wafflecommons.pixelbrainreader.data.sync.ConflictResolver
import cloud.wafflecommons.pixelbrainreader.data.sync.PulledMoves
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/**
 * 15.0's SD8: the phone and a second device on one "GitHub", each with its own copy, as the owner's
 * Fold and tablet will be. What the second device writes reaches the phone (a move as a rename, which
 * SD7 follows), the phone's own files and the second device's notes and logs merge without a conflict,
 * a note both changed stops the later pull on either side with each copy named after its device, a
 * stray write in the phone's places never leaves the second device while the phone syncs on, and the
 * read-only device fast-forwards over both. Real JGit; the gate is switched before each device acts.
 */
class TwoDevicesOneRemoteTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var remoteDir: File
    private lateinit var remoteUri: String
    private lateinit var phone: Device
    private lateinit var second: Device
    private lateinit var readOnly: Device

    private val guard = object : CommitGuard {
        override fun review(changes: List<StagedText>): List<GuardFinding> = emptyList()
        override fun mentionsProtectedTerm(message: String): Boolean = false
        override fun ready(): Boolean = true
    }

    /** One device: its own files, its own copy of the vault, its own git. */
    private inner class Device(name: String, val kind: DeviceKind) {
        val filesDir: File = temp.newFolder(name)
        val vault: File get() = File(filesDir, "vault")
        val git: JGitProvider = run {
            val context = mockk<Context> { every { filesDir } returns this@Device.filesDir }
            val secrets = mockk<SecretManager> {
                every { getToken() } returns "fake-token"
                every { getProvider() } returns "github"
            }
            JGitProvider(context, secrets, ConflictResolver(context), guard)
        }

        /** Runs [block] as this device: the gate and, for a second device, its places. */
        fun <T> acts(block: suspend JGitProvider.() -> T): T {
            VaultWriteGate.follow(kind)
            VaultWriteGate.places = if (kind == DeviceKind.SECOND) secondDevicePlaces else SecondDevicePlaces.NONE
            return runBlocking { git.block() }
        }

        fun write(path: String, text: String) {
            File(vault, path).apply { parentFile?.mkdirs() }.writeText(text)
        }

        fun text(path: String): String? = File(vault, path).takeIf { it.isFile }?.readText()

        fun head(): ObjectId = Git.open(vault).use { requireNotNull(it.repository.resolve("HEAD")) }

        fun parentsOfHead(): List<String> = Git.open(vault).use { opened ->
            val repo = opened.repository
            RevWalk(repo).use { walk -> walk.parseCommit(repo.resolve("HEAD")).parents.map { it.name } }
        }
    }

    private val secondDevicePlaces = object : SecondDevicePlaces {
        override fun allows(path: String) = SecondDevicePaths.allows(path, TODAY, DEVICE_ID, null)
        override fun allowsFolder(folder: String) = SecondDevicePaths.allowsFolder(folder, TODAY, DEVICE_ID, null)
    }

    @Before
    fun setUp() {
        SystemReader.setInstance(IsolatedSystemReader(SystemReader.getInstance(), temp.newFolder("gitconfigs")))
        remoteDir = temp.newFolder("remote.git")
        remoteUri = "file://" + remoteDir.absolutePath
        seed()
        phone = Device("phone", DeviceKind.PHONE)
        second = Device("second", DeviceKind.SECOND)
        readOnly = Device("readOnly", DeviceKind.READ_ONLY)
        assertTrue(phone.acts { setupRepository(remoteUri, "main") }.isSuccess)
        assertTrue(second.acts { setupRepository(remoteUri, "main") }.isSuccess)
    }

    @After
    fun tearDown() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
        SystemReader.setInstance(null)
    }

    @Test
    fun `notes the second device creates, edits, moves and deletes reach the phone, the move as a rename`() {
        second.write(IDEA, "une idée\n")
        second.write(STORY, SECOND_TEXT)
        assertTrue(File(second.vault, OLD).renameTo(File(second.vault, NEW).apply { parentFile?.mkdirs() }))
        assertTrue(File(second.vault, GONE).delete())
        assertTrue(second.acts { commit("the second device's notes") }.isSuccess)
        assertTrue(second.acts { push() }.isSuccess)

        val before = phone.head().name
        assertTrue(phone.acts { pull() } is SyncResult.Success)
        val after = phone.head().name

        assertEquals("une idée\n", phone.text(IDEA))
        assertEquals(SECOND_TEXT, phone.text(STORY))
        assertEquals(MOVED_TEXT, phone.text(NEW))
        assertNull(phone.text(OLD))
        assertNull(phone.text(GONE))
        val changes = phone.acts { changesBetween(before, after, strict = true) }
        assertEquals("what the phone follows (SD7)", listOf(PathMove(OLD, NEW)), PulledMoves.files(changes))
    }

    @Test
    fun `the phone's own files and the second device's notes and logs merge without a conflict`() {
        phone.write(TODAY_NOTE, "# 2026-12-18\n")
        phone.write(HEALTH, "{\"steps\": 1200}\n")
        phone.write(HABITS, "{\"habits\": []}\n")
        assertTrue(phone.acts { commit("the phone's day") }.isSuccess)
        assertTrue(phone.acts { push() }.isSuccess)
        val phonesCommit = remoteHead().name

        second.write(IDEA, "une idée\n")
        second.write(DEVICE_HABITS, "{\"habits\": []}\n")
        assertTrue(second.acts { commit("the second device's capture and ticks") }.isSuccess)
        assertTrue(second.acts { pull() } is SyncResult.Success)
        assertTrue(second.acts { push() }.isSuccess)
        assertEquals("rebased onto the phone's, no merge commit", listOf(phonesCommit), second.parentsOfHead())

        assertTrue(phone.acts { pull() } is SyncResult.Success)
        assertEquals(remoteHead(), phone.head())
        assertEquals(remoteHead(), second.head())
        for (path in listOf(TODAY_NOTE, HEALTH, HABITS, IDEA, DEVICE_HABITS)) {
            assertEquals(path, phone.text(path), second.text(path))
        }
    }

    @Test
    fun `a note both changed stops the phone's pull, and the phone keeps its version as a copy`() {
        second.write(STORY, SECOND_TEXT)
        assertTrue(second.acts { commit("the second device's edit") }.isSuccess)
        assertTrue(second.acts { push() }.isSuccess)

        phone.write(STORY, PHONE_TEXT)
        assertTrue(phone.acts { commit("the phone's edit") }.isSuccess)
        assertTrue(phone.acts { pull() } is SyncResult.ResolvedWithConflicts)
        assertEquals(listOf(STORY), phone.acts { pendingConflict() }?.paths)
        assertTrue(phone.acts { resolveConflicts(mapOf(STORY to ConflictChoice.Both)) }.getOrThrow())

        assertEquals(SECOND_TEXT, phone.text(STORY))
        assertEquals(PHONE_TEXT, phone.text("notes/story (téléphone).md"))
        assertEquals(remoteHead(), phone.head())
        assertTrue(second.acts { pull() } is SyncResult.Success)
        assertEquals(PHONE_TEXT, second.text("notes/story (téléphone).md"))
        assertEquals(remoteHead(), second.head())
    }

    @Test
    fun `a note both changed stops the second device's pull, and its copy is named after it`() {
        phone.write(STORY, PHONE_TEXT)
        assertTrue(phone.acts { commit("the phone's edit") }.isSuccess)
        assertTrue(phone.acts { push() }.isSuccess)

        second.write(STORY, SECOND_TEXT)
        assertTrue(second.acts { commit("the second device's edit") }.isSuccess)
        assertTrue(second.acts { pull() } is SyncResult.ResolvedWithConflicts)
        assertTrue(second.acts { resolveConflicts(mapOf(STORY to ConflictChoice.Both)) }.getOrThrow())

        assertEquals(PHONE_TEXT, second.text(STORY))
        assertEquals(SECOND_TEXT, second.text("notes/story (second appareil).md"))
        assertTrue(phone.acts { pull() } is SyncResult.Success)
        assertEquals(SECOND_TEXT, phone.text("notes/story (second appareil).md"))
        assertEquals(remoteHead(), phone.head())
    }

    @Test
    fun `a stray write in the phone's places stays on the second device while the phone syncs on`() {
        second.write(FEEDS, "{\"feeds\": [\"stray\"]}\n")
        second.write(IDEA, "une idée\n")
        val held = second.acts { commit("must be held") }.exceptionOrNull()
        assertTrue("got $held", held is SecondDeviceHeldException)
        second.acts { push() }
        assertEquals(FEEDS_TEXT, remoteText(FEEDS))
        assertNull(remoteText(IDEA))

        phone.write(FEEDS, PHONE_FEEDS)
        assertTrue(phone.acts { commit("the phone's feeds") }.isSuccess)
        assertTrue(phone.acts { push() }.isSuccess)

        // The stray file put back, the capture goes through on top of the phone's feeds.
        Git.open(second.vault).use { it.checkout().setStartPoint("HEAD").addPath(FEEDS).call() }
        assertTrue(second.acts { commit("the capture") }.isSuccess)
        assertTrue(second.acts { pull() } is SyncResult.Success)
        assertTrue(second.acts { push() }.isSuccess)
        assertEquals(PHONE_FEEDS, remoteText(FEEDS))
        assertEquals("une idée\n", remoteText(IDEA))
    }

    @Test
    fun `the read-only device fast-forwards over both devices' commits`() {
        assertTrue(readOnly.acts { setupRepository(remoteUri, "main") }.isSuccess)
        second.write(IDEA, "une idée\n")
        assertTrue(second.acts { commit("the second device's capture") }.isSuccess)
        assertTrue(second.acts { push() }.isSuccess)
        assertTrue(phone.acts { pull() } is SyncResult.Success)
        phone.write(HABITS, "{\"habits\": []}\n")
        assertTrue(phone.acts { commit("the phone's habits") }.isSuccess)
        assertTrue(phone.acts { push() }.isSuccess)

        assertTrue(readOnly.acts { pull() } is SyncResult.Success)

        assertEquals(remoteHead(), readOnly.head())
        assertEquals("une idée\n", readOnly.text(IDEA))
        assertEquals("{\"habits\": []}\n", readOnly.text(HABITS))
        assertFalse("nothing of its own", readOnly.parentsOfHead().size > 1)
    }

    // ------------------------------------------------------------------ helpers

    /** A bare "GitHub" holding notes and one of the phone's files. */
    private fun seed() {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val seedDir = temp.newFolder("seed")
        Git.init().setInitialBranch("main").setDirectory(seedDir).call().use { git ->
            for ((path, text) in listOf(STORY to BASE, OLD to MOVED_TEXT, GONE to "à supprimer\n", FEEDS to FEEDS_TEXT)) {
                File(seedDir, path).apply { parentFile?.mkdirs() }.writeText(text)
            }
            git.add().addFilepattern(".").call()
            git.commit().setMessage("seed").setAuthor("Seed", "seed@test.local").setSign(false).call()
            git.push().setRemote(remoteUri).setRefSpecs(RefSpec("refs/heads/main:refs/heads/main")).call()
        }
    }

    private fun remoteHead(): ObjectId = Git.open(remoteDir).use { requireNotNull(it.repository.resolve("refs/heads/main")) }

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
        const val OLD = "30_Areas/Old plan.md"
        const val NEW = "30_Areas/Plans/New plan.md"
        const val GONE = "30_Areas/Gone.md"
        const val FEEDS = "10_Journal/data/config/feeds.json"
        const val HABITS = "10_Journal/data/habits/log_2026.json"
        const val HEALTH = "10_Journal/data/health/metrics/2026-12-18.json"
        const val TODAY_NOTE = "10_Journal/2026-12-18.md"
        const val DEVICE_ID = "0a1b2c3d"
        const val DEVICE_HABITS = "10_Journal/data/devices/$DEVICE_ID/habits/log_2026.json"
        const val FEEDS_TEXT = "{\"feeds\": []}\n"
        const val PHONE_FEEDS = "{\"feeds\": [\"the phone's\"]}\n"
        const val BASE = "base line\n"
        const val MOVED_TEXT = "# Plan\n\nUn plan qui change de dossier.\n"
        const val SECOND_TEXT = "the second device's version\n"
        const val PHONE_TEXT = "the phone's version\n"
        val TODAY: LocalDate = LocalDate.of(2026, 12, 18)
    }
}
