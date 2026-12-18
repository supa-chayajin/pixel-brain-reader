package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 15.0's VP: the vault pings' look. It reads GitHub's head, fetches only when it moved and no sync
 * holds the lock, never pulls, and keeps one notice of what still waits until a pull brings it.
 */
class VaultPingCheckTest {

    private val jGit = mockk<JGitProvider>()
    private val coordinator = GitSyncCoordinator()
    private val switch = MutableStateFlow(true)
    private val preferences = mockk<UserPreferencesRepository> { every { vaultPings } returns switch }
    private var saved = PingState()
    private val store = mockk<VaultPingStore> {
        coEvery { read() } answers { saved }
        coEvery { update(any()) } answers { saved = firstArg<(PingState) -> PingState>().invoke(saved) }
    }
    private var shown = Visibility(mode = ContextMode.PERSONAL)
    private val modes = mockk<ModesRepository> { coEvery { currentVisibility() } answers { shown } }
    private val notifier = mockk<VaultPingNotifier>(relaxed = true)
    private val check = VaultPingCheck(jGit, coordinator, preferences, store, modes, notifier)

    /** What this clone and GitHub hold: HEAD, the tracked ref, GitHub's head. */
    private var head = "h1"
    private var tracked = "o1"
    private var remote = "o1"

    private val app = "20_Projects/21_Garden_Planner"
    private val report = "$app/Claude/Reports/2026-12-18 Audit.md"
    private val now = 1_800_000_000_000L

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        coEvery { jGit.remoteHead() } answers { remote }
        coEvery { jGit.trackedHead() } answers { tracked }
        coEvery { jGit.headId() } answers { head }
        coEvery { jGit.fetchOnly() } answers {
            tracked = remote
            Result.success(Unit)
        }
        // HEAD holds o1; GitHub's o2 adds a Claude report on top of it.
        coEvery { jGit.mergeBase(any(), any()) } answers { if (tracked == "o2" && head != "o2") "o1" else tracked }
        coEvery { jGit.changesBetween(any(), any()) } answers {
            if (firstArg<String>() == "o1" && secondArg<String>() == "o2") listOf(ChangedPath(report, "add")) else emptyList()
        }
        coEvery { jGit.getFileContentAtCommit(any(), any()) } returns null
        coEvery { jGit.earliestCommitTime("o1", "o2") } returns now - 7 * 60_000L
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `switched off, nothing is asked of GitHub and the notice goes`() = runTest {
        switch.value = false

        assertEquals(VaultPingCheck.Outcome.OFF, check.look(now))

        coVerify(exactly = 0) { jGit.remoteHead() }
        verify { notifier.cancel() }
    }

    @Test
    fun `GitHub unmoved, nothing is fetched and the notice stays as it is`() = runTest {
        saved = PingState(signature = "h1|o1")

        assertEquals(VaultPingCheck.Outcome.UNCHANGED, check.look(now))

        coVerify(exactly = 0) { jGit.fetchOnly() }
        verify(exactly = 0) { notifier.post(any()) }
        verify(exactly = 0) { notifier.cancel() }
        assertEquals(now, saved.lastLookAt)
        assertFalse(saved.lastLookFailed)
    }

    @Test
    fun `a sync under way is left to pull it, no fetch beside it`() = runTest {
        remote = "o2"
        coordinator.mutex.lock()
        try {
            assertEquals(VaultPingCheck.Outcome.BUSY, check.look(now))
        } finally {
            coordinator.mutex.unlock()
        }

        coVerify(exactly = 0) { jGit.fetchOnly() }
        verify(exactly = 0) { notifier.post(any()) }
    }

    @Test
    fun `GitHub moved, a fetch only, then one notice of what waits, its delay measured`() = runTest {
        remote = "o2"
        val posted = slot<PingNotice>()
        every { notifier.post(capture(posted)) } returns Unit

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now))

        coVerify(exactly = 1) { jGit.fetchOnly() }
        assertEquals("From the desktop", posted.captured.title)
        assertEquals("📄 2026-12-18 Audit · Garden Planner", posted.captured.text)
        assertEquals(setOf(PingItem(app, PingItem.Kind.REPORT, report).key), saved.announced)
        assertEquals("h1|o2", saved.signature)
        assertEquals(listOf(7L), saved.delays)
        // The fetch released the coordinator's lock.
        assertFalse(coordinator.mutex.isLocked)
    }

    @Test
    fun `what was announced isn't posted again, even after the owner swiped it`() = runTest {
        remote = "o2"
        check.look(now)
        // A local commit moves HEAD: the same report still waits.
        head = "h2"

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now + 900_000))

        verify(exactly = 1) { notifier.post(any()) }
        verify(exactly = 0) { notifier.refresh(any()) }
        assertEquals(listOf(7L), saved.delays)
    }

    @Test
    fun `a pull brings what waited and the notice goes`() = runTest {
        remote = "o2"
        check.look(now)
        head = "o2"

        check.afterPull(now + 60_000)

        verify { notifier.cancel() }
        assertTrue(saved.announced.isEmpty())
        assertEquals("o2|o2", saved.signature)
    }

    @Test
    fun `after a pull the look never takes the sync's lock`() = runTest {
        remote = "o2"
        check.look(now)
        head = "o2"
        // The sync holds the coordinator while it records its pull.
        coordinator.mutex.lock()
        try {
            check.afterPull(now + 60_000)
        } finally {
            coordinator.mutex.unlock()
        }

        verify { notifier.cancel() }
    }

    @Test
    fun `GitHub unreachable, the look says so and changes nothing`() = runTest {
        coEvery { jGit.remoteHead() } throws java.io.IOException("offline")

        assertEquals(VaultPingCheck.Outcome.UNREACHABLE, check.look(now))

        assertTrue(saved.lastLookFailed)
        assertEquals(now, saved.lastLookAt)
        verify(exactly = 0) { notifier.post(any()) }
        verify(exactly = 0) { notifier.cancel() }
    }

    @Test
    fun `a failed fetch is a failed look`() = runTest {
        remote = "o2"
        coEvery { jGit.fetchOnly() } returns Result.failure(java.io.IOException("reset"))

        assertEquals(VaultPingCheck.Outcome.UNREACHABLE, check.look(now))

        assertTrue(saved.lastLookFailed)
        assertFalse(coordinator.mutex.isLocked)
        verify(exactly = 0) { notifier.post(any()) }
    }

    @Test
    fun `a read-only device looks the same way (decision 18's exception)`() = runTest {
        VaultWriteGate.readOnly = true
        remote = "o2"

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now))

        coVerify(exactly = 1) { jGit.fetchOnly() }
        verify(exactly = 1) { notifier.post(any()) }
    }

    @Test
    fun `every mode shows it, screen-share safe keeps a work project's text out`() = runTest {
        remote = "o2"
        shown = Visibility(mode = ContextMode.OFF, screenShareSafe = true, workFolders = listOf(app))
        val posted = slot<PingNotice>()
        every { notifier.post(capture(posted)) } returns Unit

        check.look(now)

        assertEquals("1 hidden by screen-share safe", posted.captured.text)
        // Off without screen-share safe: the owner's "every mode", the text shown.
        saved = PingState()
        shown = Visibility(mode = ContextMode.OFF, workFolders = listOf(app))
        head = "h3"
        check.look(now)
        assertEquals("📄 2026-12-18 Audit · Garden Planner", posted.captured.text)
    }

    @Test
    fun `no clone, no look`() = runTest {
        coEvery { jGit.remoteHead() } returns null

        assertEquals(VaultPingCheck.Outcome.NO_CLONE, check.look(now))

        verify(exactly = 0) { notifier.post(any()) }
    }
}
