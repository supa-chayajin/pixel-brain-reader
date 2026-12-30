package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.guard.ConfidentialityGuard
import cloud.wafflecommons.pixelbrainreader.data.local.AppDatabase
import cloud.wafflecommons.pixelbrainreader.data.local.dao.ChatDao
import cloud.wafflecommons.pixelbrainreader.data.remote.GitFileAges
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.PulledMoveFollower
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncDigest
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncDigestRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPingCheck
import cloud.wafflecommons.pixelbrainreader.data.work.HandoffDrafts
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraft
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraftPlace
import cloud.wafflecommons.pixelbrainreader.data.work.LogDrafts
import cloud.wafflecommons.pixelbrainreader.data.work.RunbookRuns
import cloud.wafflecommons.pixelbrainreader.data.work.Unsaved
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

/**
 * A login that changes the role or the repository starts from a fresh clone (12.6.0). It runs in the
 * process that read the old copy: 15.0's SD8 check found Daily's "From your last sync" describing the
 * old vault after the switch, from the digest kept in memory, though its file was gone.
 */
class LocalCopyResetTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context = mockk<Context> { every { filesDir } answers { folder.root } }
    private val jGit = mockk<JGitProvider> { coEvery { deleteLocalClone() } returns true }
    private val chatDao = mockk<ChatDao>(relaxed = true) { coEvery { getAllMessages() } returns emptyList() }
    private val database = mockk<AppDatabase>(relaxed = true) { every { chatDao() } returns chatDao }
    private val fileAges = mockk<GitFileAges>(relaxed = true)
    private val digest = SyncDigestRepository(context, jGit, { mockk<VaultPingCheck>() }, { mockk<PulledMoveFollower>() })
    private val pings = mockk<VaultPingCheck>(relaxed = true)
    private val guard = mockk<ConfidentialityGuard>(relaxed = true)
    private val entries = LogDrafts()

    private val reset = LocalCopyReset(
        context, jGit, database, mockk(relaxed = true), mockk(relaxed = true), GitSyncCoordinator(),
        { fileAges }, { digest }, { pings }, { guard }, Unsaved(HandoffDrafts(), entries, RunbookRuns())
    )

    private fun cache(name: String, text: String = "{}") = File(folder.root, name).apply { writeText(text) }

    @Test
    fun `the old copy's digest goes from memory with its file, as do the file ages and the vault pings`() = runBlocking {
        val oldVault = SyncDigest(atMillis = 1L, added = emptyList(), modified = listOf("10_Journal/2026-12-19.md"), deleted = emptyList())
        cache("sync_digest.json", Json.encodeToString(SyncDigest.serializer(), oldVault))
        cache("git_file_ages.json")
        val kept = cache("feeds_seen.json")
        digest.load()
        assertNotNull(digest.digest.value)

        reset.reset()

        assertNull(digest.digest.value)
        digest.load()
        assertNull("nothing read back", digest.digest.value)
        assertFalse(File(folder.root, "sync_digest.json").exists())
        assertFalse(File(folder.root, "git_file_ages.json").exists())
        assertTrue("a file the clone didn't make stays", kept.exists())
        verify(exactly = 1) { fileAges.forget() }
        coVerify(exactly = 1) { pings.afterCopyReset() }
        coVerifyOrder {
            guard.afterCopyReset() // first: a reset cut short must not leave the old phone's list in force
            jGit.deleteLocalClone()
        }
    }

    @Test
    fun `what was typed for the old vault and never saved goes too (15_1's KT)`() = runBlocking {
        val here = LogDraftPlace(workHidden = false, screenShared = false)
        entries.keep(null, LogDraft(LocalDateTime.of(2026, 12, 29, 10, 0), text = "Typed for the old vault"), here)

        reset.reset()

        assertNull(entries.of(here))
    }

    @Test
    fun `a clone that can't be removed keeps what was read from it, in memory too`() = runBlocking {
        coEvery { jGit.deleteLocalClone() } returns false
        cache("sync_digest.json", Json.encodeToString(SyncDigest.serializer(), SyncDigest(1L, emptyList(), listOf("a.md"), emptyList())))
        digest.load()

        try {
            reset.reset()
            fail("the reset goes on without removing the clone")
        } catch (_: IOException) {
        }

        assertEquals(listOf("a.md"), digest.digest.value?.modified)
        assertTrue(File(folder.root, "sync_digest.json").exists())
        verify(exactly = 0) { fileAges.forget() }
        coVerify(exactly = 0) { pings.afterCopyReset() }
        verify(exactly = 1) { guard.afterCopyReset() } // the guard's part alone: it only ever holds more
    }
}
