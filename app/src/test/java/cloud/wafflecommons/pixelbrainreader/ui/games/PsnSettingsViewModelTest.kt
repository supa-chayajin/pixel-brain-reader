package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.LeaveResult
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformGames
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnAccount
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnStatus
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnSync
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnSyncSummary
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnTokens
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.workers.GamesSyncScheduler
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** Settings › PlayStation (15.1, PL): Disconnect takes its games out of the library, Remove its games does it later. */
@OptIn(ExperimentalCoroutinesApi::class)
class PsnSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val syncing = MutableStateFlow(false)
    private val account: PsnAccount = mockk()
    private val psnSync: PsnSync = mockk()
    private val scheduler: GamesSyncScheduler = mockk()
    private val clock: AppClock = mockk()
    private val library: PlatformLibrary = mockk()
    private val appScope = CoroutineScope(SupervisorJob() + testDispatcher)
    private var viewModel: PsnSettingsViewModel? = null

    // Invented values: no real token ever appears in a test.
    private val tokens: PsnTokens = mockk { every { refreshExpiresAt } returns 4_000_000_000_000L }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { account.configured } returns true
        every { account.status } returns MutableStateFlow<PsnStatus?>(null)
        coEvery { account.tokens() } returns tokens
        coEvery { account.disconnect() } just runs
        coEvery { scheduler.update() } just runs
        every { psnSync.syncing } returns syncing
        coEvery { psnSync.idle() } just runs
        every { clock.today } returns MutableStateFlow(LocalDate.of(2026, 12, 29))
        coEvery { library.gamesOf(GameConsole.PSN) } returns PlatformGames(leaving = 15, staying = 17, listed = 40)
        coEvery { library.leave(GameConsole.PSN) } returns LeaveResult.Done(removed = 15, stayed = 17)
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        appScope.cancel()
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    /** What is said over whatever shows, once the page has closed. */
    private val said = mutableListOf<String>()
    private val say: (String) -> Unit = { said += it }

    private fun viewModel() = PsnSettingsViewModel(account, psnSync, scheduler, clock, library, appScope).also { viewModel = it }

    @Test
    fun `disconnect forgets the sign-in, waits for the sync, then takes the games out`() = runTest(testDispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.connected)
        assertEquals(15, vm.state.value.games!!.leaving)

        coEvery { account.tokens() } returns null
        coEvery { library.gamesOf(GameConsole.PSN) } returns PlatformGames(left = true)
        vm.disconnect(say)
        advanceUntilIdle()

        coVerifyOrder {
            account.disconnect()
            scheduler.update()
            psnSync.idle()
            library.leave(GameConsole.PSN)
        }
        assertFalse(vm.state.value.connected)
        assertFalse(vm.state.value.busy)
        assertEquals(
            "Disconnected: PlayStation no longer syncs. 15 game pages left your library, 17 stay, without PlayStation's part.",
            vm.state.value.message
        )
        assertTrue(vm.state.value.games!!.left)
        // On the page, never over it as well.
        assertTrue(said.isEmpty())
    }

    @Test
    fun `the games leave whole even when the page closes meanwhile, and what went is said`() = runTest(testDispatcher) {
        val syncEnded = CompletableDeferred<Unit>()
        coEvery { psnSync.idle() } coAnswers { syncEnded.await() }
        coEvery { library.leave(GameConsole.PSN) } returns LeaveResult.Playing("Paper Kites")
        val vm = viewModel()
        advanceUntilIdle()
        vm.disconnect(say)
        advanceUntilIdle()

        vm.viewModelScope.cancel()
        advanceUntilIdle()
        assertTrue(said.isEmpty())
        syncEnded.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            listOf("Disconnected: PlayStation no longer syncs. Its games stay for now: a session of Paper Kites is running. End it, then tap Remove its games."),
            said
        )
    }

    @Test
    fun `a sign-in that can't be forgotten removes nothing`() = runTest(testDispatcher) {
        coEvery { account.disconnect() } throws IOException("key store")
        val vm = viewModel()
        advanceUntilIdle()

        vm.disconnect(say)
        advanceUntilIdle()

        coVerify(exactly = 0) { library.leave(any()) }
        assertEquals("Something went wrong (IOException): try again.", vm.state.value.message)
        assertTrue(vm.state.value.connected)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun `Remove its games leaves the sign-in and the nightly slots alone, and a tap while it works does nothing`() = runTest(testDispatcher) {
        coEvery { account.tokens() } returns null
        val vm = viewModel()
        advanceUntilIdle()

        syncing.value = true
        advanceUntilIdle()
        vm.removeGames(say)
        advanceUntilIdle()
        coVerify(exactly = 0) { library.leave(any()) }

        syncing.value = false
        advanceUntilIdle()
        vm.removeGames(say)
        advanceUntilIdle()

        coVerify(exactly = 1) { library.leave(GameConsole.PSN) }
        coVerify(exactly = 0) { account.disconnect() }
        coVerify(exactly = 0) { scheduler.update() }
        assertEquals("15 game pages left your library, 17 stay, without PlayStation's part.", vm.state.value.message)
    }

    @Test
    fun `a sync that brought the pages back says so`() = runTest(testDispatcher) {
        coEvery { psnSync.sync(any(), any(), any(), any()) } returns
            Result.success(PsnSyncSummary(titles = 40, sessions = 0, trophySets = 2, pages = 32, pagesBack = 1))
        val vm = viewModel()
        advanceUntilIdle()
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("Synced 40 games: 0 new sessions, 2 trophy lists updated. 1 game page is back.", vm.state.value.message)
    }
}
