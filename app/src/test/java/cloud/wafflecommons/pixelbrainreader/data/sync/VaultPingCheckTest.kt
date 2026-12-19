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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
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
@OptIn(ExperimentalCoroutinesApi::class)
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

    /** What may show, as read from disk ([shown]), and the flow whose changes rebuild the notice. */
    private var shown = Visibility(mode = ContextMode.PERSONAL)
    private val visibilities = MutableStateFlow(Visibility(mode = ContextMode.PERSONAL))
    private val modes = mockk<ModesRepository> {
        coEvery { currentVisibility() } answers { shown }
        every { visibility } returns visibilities
    }
    private val notifier = mockk<VaultPingNotifier>(relaxed = true)
    private val check = VaultPingCheck(jGit, coordinator, preferences, store, modes, notifier)

    /** What this clone and GitHub hold: HEAD, the tracked ref, GitHub's head. */
    private var head = "h1"
    private var tracked = "o1"
    private var remote = "o1"

    /** GitHub's commits on top of o1, the clone's last pull: what each holds since o1. */
    private val app = "20_Projects/21_Garden_Planner"
    private val report = "$app/Claude/Reports/2026-12-18 Audit.md"
    private val review = "$app/Claude/Reports/2026-12-18 Review.md"
    private val changes = mutableMapOf(
        "o2" to listOf(ChangedPath(report, "add")),
        "o3" to listOf(ChangedPath(report, "add"), ChangedPath(review, "add")),
        // The desktop took the review back out.
        "o4" to listOf(ChangedPath(report, "add"))
    )
    private var diffFails = false
    private var unrelated = false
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
        coEvery { jGit.mergeBase(any(), any()) } answers { if (unrelated) null else if (head == tracked) tracked else "o1" }
        coEvery { jGit.changesBetween(any(), any(), any()) } answers {
            if (diffFails) throw java.io.IOException("unreadable pack")
            if (firstArg<String>() == "o1") changes[secondArg()] ?: emptyList() else emptyList()
        }
        coEvery { jGit.getFileContentAtCommit(any(), any(), any()) } returns null
        coEvery { jGit.newestCommitTime(any(), any(), any()) } returns now - 7 * 60_000L
        every { notifier.post(any()) } returns true
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `switched off, nothing is asked of GitHub, the notice goes and what it announced is forgotten`() = runTest {
        saved = PingState(announced = setOf("x"), signature = "h1|o2")
        switch.value = false

        assertEquals(VaultPingCheck.Outcome.OFF, check.look(now))

        coVerify(exactly = 0) { jGit.remoteHead() }
        verify { notifier.cancel() }
        assertTrue(saved.announced.isEmpty())
        assertEquals("", saved.signature)
    }

    @Test
    fun `turned off and on again, what still waits is announced again`() = runTest {
        remote = "o2"
        check.look(now)
        check.switchedOff()

        check.look(now + 900_000)

        verify(exactly = 2) { notifier.post(any()) }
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
        every { notifier.post(capture(posted)) } returns true

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now))

        coVerify(exactly = 1) { jGit.fetchOnly() }
        assertEquals("From the desktop", posted.captured.title)
        assertEquals("📄 2026-12-18 Audit · Garden Planner", posted.captured.text)
        assertEquals(setOf(PingItem(app, PingItem.Kind.REPORT, report).key), saved.announced)
        assertEquals("h1|o2", saved.signature)
        // Measured from the newest commit the look fetched.
        coVerify { jGit.newestCommitTime("o1", "o2", any()) }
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
    fun `an item that went leaves the notice, updated only, never posted again`() = runTest {
        remote = "o3"
        check.look(now)
        val refreshed = slot<PingNotice>()
        every { notifier.refresh(capture(refreshed)) } returns Unit
        remote = "o4"

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now + 900_000))

        verify(exactly = 1) { notifier.post(any()) }
        assertEquals(1, refreshed.captured.count)
        assertEquals("📄 2026-12-18 Audit · Garden Planner", refreshed.captured.text)
        assertEquals(setOf(PingItem(app, PingItem.Kind.REPORT, report).key), saved.announced)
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
    fun `GitHub is asked outside the lock, so a pull's afterPull never waits on the network`() = runTest {
        val answer = CompletableDeferred<String?>()
        coEvery { jGit.remoteHead() } coAnswers { answer.await() }
        val looking = launch { check.look(now) }
        runCurrent()
        assertTrue(looking.isActive)

        // Returns at once while the look still waits on GitHub.
        check.afterPull(now)

        assertEquals("h1|o1", saved.signature)
        answer.complete("o1")
        looking.join()
    }

    @Test
    fun `a diff git can't read changes nothing and is read again at the next look`() = runTest {
        remote = "o2"
        check.look(now)
        // A local commit moves HEAD, and the diff can't be read this time.
        head = "h2"
        diffFails = true

        assertEquals(VaultPingCheck.Outcome.UNCHANGED, check.look(now + 900_000))

        verify(exactly = 0) { notifier.cancel() }
        assertEquals("h1|o2", saved.signature)
        assertEquals(1, saved.announced.size)

        diffFails = false
        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now + 1_800_000))
        assertEquals("h2|o2", saved.signature)
        verify(exactly = 1) { notifier.post(any()) }
        verify(exactly = 0) { notifier.cancel() }
    }

    @Test
    fun `a notice Android couldn't show isn't counted as announced`() = runTest {
        remote = "o2"
        every { notifier.post(any()) } returns false

        check.look(now)

        assertTrue(saved.announced.isEmpty())
        assertEquals("h1|o2", saved.signature)
        assertTrue(saved.delays.isEmpty())
        // Shown at the next change, once notifications are back on.
        every { notifier.post(any()) } returns true
        head = "h2"
        check.look(now + 900_000)
        verify(exactly = 2) { notifier.post(any()) }
        assertEquals(1, saved.announced.size)
    }

    @Test
    fun `GitHub rewritten, nothing is told new and the histories aren't walked again`() = runTest {
        remote = "o2"
        unrelated = true

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now))
        assertEquals(VaultPingCheck.Outcome.UNCHANGED, check.look(now + 900_000))

        verify(exactly = 0) { notifier.post(any()) }
        coVerify(exactly = 1) { jGit.mergeBase(any(), any()) }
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
    fun `a read-only device looks the same way, its notice named for GitHub (decision 18's exception)`() = runTest {
        VaultWriteGate.readOnly = true
        remote = "o2"
        val posted = slot<PingNotice>()
        every { notifier.post(capture(posted)) } returns true

        assertEquals(VaultPingCheck.Outcome.CHECKED, check.look(now))

        coVerify(exactly = 1) { jGit.fetchOnly() }
        assertEquals("New on GitHub", posted.captured.title)
    }

    @Test
    fun `every mode shows it, screen-share safe keeps a work project's text out`() = runTest {
        remote = "o2"
        shown = Visibility(mode = ContextMode.OFF, screenShareSafe = true, workFolders = listOf(app))
        val posted = slot<PingNotice>()
        every { notifier.post(capture(posted)) } returns true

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
    fun `screen-share safe turned on takes a work project's text out of the notice at once`() = runTest {
        remote = "o2"
        shown = Visibility(mode = ContextMode.OFF, workFolders = listOf(app))
        check.look(now)
        every { notifier.showing() } returns true
        val refreshed = slot<PingNotice>()
        every { notifier.refresh(capture(refreshed)) } returns Unit
        val following = launch { check.followVisibility() }
        runCurrent()

        // The owner turns screen-share safe on before sharing the screen.
        shown = Visibility(mode = ContextMode.OFF, screenShareSafe = true, workFolders = listOf(app))
        visibilities.value = shown
        runCurrent()
        following.cancel()

        assertEquals("1 hidden by screen-share safe", refreshed.captured.text)
        verify(exactly = 1) { notifier.post(any()) }
    }

    @Test
    fun `a notice the owner swiped away isn't rebuilt`() = runTest {
        remote = "o2"
        check.look(now)
        every { notifier.showing() } returns false
        val following = launch { check.followVisibility() }
        runCurrent()

        visibilities.value = Visibility(mode = ContextMode.OFF, screenShareSafe = true, workFolders = listOf(app))
        runCurrent()
        following.cancel()

        verify(exactly = 0) { notifier.refresh(any()) }
    }

    @Test
    fun `no clone or no token, the notice goes and the next login starts over`() = runTest {
        remote = "o2"
        check.look(now)
        coEvery { jGit.remoteHead() } returns null

        assertEquals(VaultPingCheck.Outcome.NO_CLONE, check.look(now + 900_000))

        verify { notifier.cancel() }
        assertTrue(saved.announced.isEmpty())
        assertEquals("", saved.signature)
    }

    @Test
    fun `a fresh clone of another vault keeps nothing the old copy's looks announced, read or measured`() = runTest {
        saved = PingState(
            announced = setOf("todo|20_Projects/A|line"),
            signature = "head|tracked",
            lastLookAt = 1_000L,
            lastLookFailed = true,
            delays = listOf(12L, 30L)
        )

        check.afterCopyReset()

        verify { notifier.cancel() }
        assertEquals(PingState(), saved)
    }
}
