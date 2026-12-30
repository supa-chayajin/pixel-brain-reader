package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.LinkDao
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.vault.LinkExtractor
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.errors.MissingObjectException
import org.eclipse.jgit.lib.ObjectId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/** 15.0's SD7: a move pulled from a second device or the desktop, followed on the phone. */
class PulledMoveFollowerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val today = LocalDate.of(2026, 12, 18)
    private val yesterdayNote = "10_Journal/2026-12-17.md"
    private val written = mutableMapOf<String, String>()
    private var board: String? = null

    private val jGit = mockk<JGitProvider> {
        coEvery { changesBetween(any(), any(), any()) } returns listOf(ChangedPath("30_Areas/New.md", "rename", "30_Areas/Old.md"))
    }
    private val fileRepository = mockk<FileRepository> {
        coEvery { readFile(yesterdayNote) } returns "- 09:00 Voir [[Old]]"
        coEvery { readFile(neq(yesterdayNote)) } returns null
        coEvery { filesUnder(any()) } returns listOf("30_Areas/New.md")
    }
    private val noteRepository = mockk<NoteRepository> {
        coEvery { saveNote(any(), any()) } answers { written[firstArg()] = secondArg() }
    }
    private val fileDao = mockk<FileDao> { coEvery { getFilePaths() } returns listOf("30_Areas/Old.md", yesterdayNote) }
    private val linkDao = mockk<LinkDao> {
        coEvery { sourcesLinkingTo(any()) } returns emptyList()
        coEvery { sourcesLinkingTo(LinkExtractor.keyOfPath("30_Areas/Old.md")) } returns listOf(yesterdayNote)
    }
    private val fileContentDao = mockk<FileContentDao> { coEvery { pathsContaining(any()) } returns emptyList() }
    private val dashboard = mockk<DailyDashboardRepository> {
        coEvery { rewriteText(any(), any()) } answers {
            board = secondArg<(String) -> String?>()("Réunion [[Old]]")
            true
        }
    }
    private val push = mockk<VaultPushScheduler>(relaxed = true)
    private val clock = mockk<AppClock>().also { every { it.today } returns MutableStateFlow(today) }
    private val followers = mockk<MoveFollowers>(relaxed = true)

    // Its launches never run here: each test follows the kept pull itself.
    private val idle = CoroutineScope(StandardTestDispatcher(TestCoroutineScheduler()))

    private val follower = PulledMoveFollower(
        // Read at each use: the rule makes the folder only once the test starts.
        mockk<Context> { every { filesDir } answers { folder.root } },
        jGit, fileRepository, noteRepository, fileDao, linkDao, fileContentDao, dashboard,
        GitSyncCoordinator(), push, clock, dagger.Lazy { followers }, idle
    )

    private val marker: File get() = File(folder.root, PulledMoveFollower.MARKER)

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    @Test
    fun `the phone rewrites the links its notes and today's board kept, then follows the move`() = runTest {
        follower.pulled("before", "after")
        assertTrue(marker.exists())

        follower.followKept()

        assertEquals("- 09:00 Voir [[New]]", written[yesterdayNote])
        assertEquals("Réunion [[New]]", board)
        coVerify { followers.follow("30_Areas/Old.md", "30_Areas/New.md", today) }
        coVerify { push.requestPush() }
        assertFalse(marker.exists())
    }

    @Test
    fun `a second device follows only what it keeps`() = runTest {
        VaultWriteGate.follow(DeviceKind.SECOND)
        follower.pulled("before", "after")

        follower.followKept()

        coVerify { followers.follow("30_Areas/Old.md", "30_Areas/New.md", today) }
        coVerify(exactly = 0) { dashboard.rewriteText(any(), any()) }
        assertTrue(written.isEmpty())
        assertFalse(marker.exists())
    }

    @Test
    fun `the read-only device follows nothing`() = runTest {
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        follower.pulled("before", "after")

        follower.followKept()

        assertFalse(marker.exists())
        coVerify(exactly = 0) { jGit.changesBetween(any(), any(), any()) }
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }
    }

    @Test
    fun `a pull a stop left is followed at the next start, and a later one widens it`() = runTest {
        follower.pulled("a", "b")
        follower.pulled("b", "c")

        follower.followKept()

        coVerify { jGit.changesBetween("a", "c", true) }
        coVerify { followers.follow("30_Areas/Old.md", "30_Areas/New.md", today) }
        assertFalse(marker.exists())
    }

    @Test
    fun `a pull whose commits are gone is dropped, not retried`() = runTest {
        coEvery { jGit.changesBetween(any(), any(), any()) } throws MissingObjectException(ObjectId.zeroId(), "commit")
        follower.pulled("before", "after")

        follower.followKept()

        assertFalse(marker.exists())
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }
    }

    @Test
    fun `a passing error keeps the pull, and the next start follows it (15_1's PM)`() = runTest {
        coEvery { fileDao.getFilePaths() } throws busy andThen listOf("30_Areas/Old.md", yesterdayNote)
        follower.pulled("before", "after")

        follower.followKept()
        assertTrue("kept", marker.exists())
        assertTrue(written.isEmpty())
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }

        follower.followKept()
        assertEquals("- 09:00 Voir [[New]]", written[yesterdayNote])
        coVerify { followers.follow("30_Areas/Old.md", "30_Areas/New.md", today) }
        assertFalse(marker.exists())
    }

    @Test
    fun `a pull is tried three times, then given up`() = runTest {
        coEvery { fileDao.getFilePaths() } throws busy
        follower.pulled("before", "after")

        repeat(2) {
            follower.followKept()
            assertTrue("kept after try ${it + 1}", marker.exists())
        }
        follower.followKept()

        assertFalse(marker.exists())
        coVerify(exactly = 3) { jGit.changesBetween("before", "after", true) }
    }

    @Test
    fun `a later pull is followed with the one that failed, its tries kept`() = runTest {
        coEvery { fileDao.getFilePaths() } throws busy
        follower.pulled("a", "b")
        repeat(2) { follower.followKept() }

        follower.pulled("b", "c")
        follower.followKept()

        coVerify(exactly = 1) { jGit.changesBetween("a", "c", true) }
        assertFalse("given up with it, not tried for ever", marker.exists())
    }

    /** What a database held by another writer throws. */
    private val busy = IllegalStateException("database is locked")
}
