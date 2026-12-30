package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.LeaveResult
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformGames
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccess
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccount
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamException
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamStatus
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSync
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSyncSummary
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** Settings › Steam (15.1, ST): Connect with a key, the first sync, Disconnect with its games, over a mocked account. */
@OptIn(ExperimentalCoroutinesApi::class)
class SteamSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val statuses = MutableStateFlow<SteamStatus?>(null)
    private val syncing = MutableStateFlow(false)
    private val today = MutableStateFlow(LocalDate.of(2026, 12, 30))
    private val account: SteamAccount = mockk()
    private val steamSync: SteamSync = mockk()
    private val scheduler: GamesSyncScheduler = mockk()
    private val clock: AppClock = mockk()
    private val library: PlatformLibrary = mockk()

    /** The application's scope: what the page starts there outlives the page. */
    private val appScope = CoroutineScope(SupervisorJob() + testDispatcher)
    private var viewModel: SteamSettingsViewModel? = null

    // Invented values: no real key or profile ever appears in a test.
    private val key = "0123456789ABCDEF".repeat(2)
    private val profile = "76561190000000001"
    private val address = "https://steamcommunity.com/id/ashwalker"
    private val access = SteamAccess(key, profile)
    private val firstSync = SteamSyncSummary(titles = 47, sessions = 0, achievementSets = 30, pages = 30, pagesCreated = 37)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { account.status } returns statuses
        coEvery { account.access() } returns null
        coEvery { account.baselinePending() } returns true
        coEvery { account.connect(any(), any()) } returns Result.success(Unit)
        coEvery { account.disconnect() } just runs
        coEvery { scheduler.update() } just runs
        every { steamSync.syncing } returns syncing
        coEvery { steamSync.idle() } just runs
        coEvery { steamSync.sync(any(), any(), any()) } returns Result.success(firstSync)
        every { clock.today } returns today
        coEvery { library.gamesOf(GameConsole.STEAM) } returns PlatformGames()
        coEvery { library.leave(GameConsole.STEAM) } returns LeaveResult.Done(removed = 0, stayed = 0)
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

    private fun viewModel() = SteamSettingsViewModel(account, steamSync, scheduler, clock, library, appScope).also { viewModel = it }

    private fun noSync() = coVerify(exactly = 0) { steamSync.sync(any(), any(), any()) }

    @Test
    fun `connect tries the key, then runs the first sync and schedules`() = runTest(testDispatcher) {
        val taken = CompletableDeferred<Result<Unit>>()
        coEvery { account.connect(any(), any()) } coAnswers { taken.await() }
        val synced = CompletableDeferred<Result<SteamSyncSummary>>()
        coEvery { steamSync.sync(any(), any(), any()) } coAnswers { synced.await() }
        val vm = viewModel()
        vm.key = key
        vm.profile = address
        vm.connect()
        advanceUntilIdle()

        // Steam is asked: the key stays in its field until it's taken.
        assertTrue(vm.state.value.busy)
        assertFalse(vm.state.value.connected)
        assertEquals(key, vm.key)
        noSync()

        coEvery { account.access() } returns access
        taken.complete(Result.success(Unit))
        advanceUntilIdle()

        val reading = vm.state.value
        assertTrue(reading.connected)
        assertTrue(reading.busy)
        assertEquals("Connected. The first sync is reading your Steam games…", reading.message)
        assertEquals("the key leaves the page", "", vm.key)

        synced.complete(Result.success(firstSync))
        advanceUntilIdle()

        assertFalse(vm.state.value.busy)
        assertEquals("Connected: 47 games found. Play time counts from now on. 37 game pages created.", vm.state.value.message)
        coVerifyOrder {
            account.connect(key, address)
            scheduler.update()
            steamSync.sync(any(), any(), any())
        }
    }

    @Test
    fun `a refused key stays to be corrected, with the reason`() = runTest(testDispatcher) {
        coEvery { account.connect(any(), any()) } returns
            Result.failure(SteamException(SteamException.Kind.KEY_REFUSED, "Steam refuses this key: it may have been replaced or revoked."))
        val vm = viewModel()
        vm.key = key
        vm.profile = address
        vm.connect()
        advanceUntilIdle()

        assertEquals("Steam refuses this key: it may have been replaced or revoked.", vm.state.value.message)
        assertEquals(key, vm.key)
        assertEquals(address, vm.profile)
        assertFalse(vm.state.value.busy)
        assertFalse(vm.state.value.connected)
        coVerify(exactly = 0) { scheduler.update() }
        noSync()
    }

    @Test
    fun `another key over the same profile only asks for the key, and keeps the play`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        coEvery { account.baselinePending() } returns false
        coEvery { steamSync.sync(any(), any(), any()) } returns
            Result.success(SteamSyncSummary(titles = 47, sessions = 2, achievementSets = 3, pages = 3, pagesCreated = 0))
        statuses.value = SteamStatus(ok = false, atMillis = 1L, kind = SteamException.Kind.KEY_REFUSED, message = "Steam refuses this key.")
        val vm = viewModel()
        advanceUntilIdle()
        // Its number is known: only the key is to paste.
        assertEquals(profile, vm.profile)
        assertEquals("", vm.key)
        assertTrue(vm.state.value.status!!.needsOwner)

        vm.key = key
        vm.connect()
        advanceUntilIdle()

        assertEquals("Connected again. Synced 47 games: 2 new sessions, 3 achievement lists updated.", vm.state.value.message)
        coVerify { account.connect(key, profile) }
    }

    @Test
    fun `a first sync that fails says so, the key kept`() = runTest(testDispatcher) {
        coEvery { steamSync.sync(any(), any(), any()) } returns Result.failure(SteamException(SteamException.Kind.NETWORK, "No connection to Steam."))
        val vm = viewModel()
        vm.key = key
        vm.profile = address
        coEvery { account.access() } returns access
        vm.connect()
        advanceUntilIdle()
        assertEquals("Connected, but the first sync failed: No connection to Steam.", vm.state.value.message)
        assertTrue(vm.state.value.connected)
        coVerify(exactly = 1) { scheduler.update() }
    }

    @Test
    fun `leaving the page doesn't cancel the first sync`() = runTest(testDispatcher) {
        val synced = CompletableDeferred<Result<SteamSyncSummary>>()
        var finished = false
        coEvery { steamSync.sync(any(), any(), any()) } coAnswers { synced.await().also { finished = true } }
        val vm = viewModel()
        vm.key = key
        vm.profile = address
        vm.connect()
        advanceUntilIdle()
        assertTrue(vm.state.value.busy)

        vm.viewModelScope.cancel()
        synced.complete(Result.success(firstSync))
        advanceUntilIdle()

        assertTrue("the first sync was cancelled with the page", finished)
        coVerify(exactly = 1) { scheduler.update() }
    }

    @Test
    fun `a page opened during a sync says so, then reads what it left`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        syncing.value = true
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.busy)
        assertTrue(vm.state.value.connected)

        syncing.value = false
        today.value = LocalDate.of(2026, 12, 31)
        advanceUntilIdle()
        assertFalse(vm.state.value.busy)
        assertEquals(LocalDate.of(2026, 12, 31), vm.state.value.today)
        coVerify(exactly = 2) { library.gamesOf(GameConsole.STEAM) }
    }

    @Test
    fun `sync now says what it read`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        coEvery { steamSync.sync(any(), any(), any()) } returns
            Result.success(SteamSyncSummary(titles = 47, sessions = 1, achievementSets = 2, pages = 4, pagesCreated = 1, pagesBack = 36))
        val vm = viewModel()
        advanceUntilIdle()
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("Synced 47 games: 1 new sessions, 2 achievement lists updated. 36 game pages are back. 1 game page created.", vm.state.value.message)

        coEvery { steamSync.sync(any(), any(), any()) } returns Result.failure(SteamException(SteamException.Kind.RATE_LIMITED, "Steam asks to wait (too many requests)."))
        vm.syncNow()
        advanceUntilIdle()
        assertEquals("Steam asks to wait (too many requests).", vm.state.value.message)
    }

    @Test
    fun `disconnect forgets the key first, then takes the games out once the sync under way has ended`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        val counted = PlatformGames(leaving = 36, staying = 1, listed = 47)
        coEvery { library.gamesOf(GameConsole.STEAM) } returns counted
        val syncEnded = CompletableDeferred<Unit>()
        coEvery { steamSync.idle() } coAnswers { syncEnded.await() }
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals("the dialog says what goes", counted, vm.state.value.games)

        coEvery { account.access() } returns null
        coEvery { library.leave(GameConsole.STEAM) } returns LeaveResult.Done(removed = 36, stayed = 1)
        coEvery { library.gamesOf(GameConsole.STEAM) } returns PlatformGames(left = true)
        vm.disconnect(say)
        advanceUntilIdle()

        assertFalse(vm.state.value.connected)
        assertTrue(vm.state.value.busy)
        assertEquals("its number goes with the key", "", vm.profile)
        assertNull(vm.state.value.games)
        coVerify(exactly = 0) { library.leave(any()) }

        syncEnded.complete(Unit)
        advanceUntilIdle()

        coVerifyOrder {
            account.disconnect()
            scheduler.update()
            steamSync.idle()
            library.leave(GameConsole.STEAM)
        }
        assertEquals("Disconnected: Steam no longer syncs. 36 game pages left your library, 1 stays, without Steam's part.", vm.state.value.message)
        assertTrue(vm.state.value.games!!.left)
        assertTrue(said.isEmpty())
    }

    @Test
    fun `the games leave whole even when the page closes meanwhile, and what went is said`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        coEvery { library.leave(GameConsole.STEAM) } returns LeaveResult.Done(removed = 36, stayed = 1)
        val syncEnded = CompletableDeferred<Unit>()
        coEvery { steamSync.idle() } coAnswers { syncEnded.await() }
        val vm = viewModel()
        advanceUntilIdle()
        vm.disconnect(say)
        advanceUntilIdle()

        vm.viewModelScope.cancel()
        syncEnded.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { library.leave(GameConsole.STEAM) }
        assertEquals(listOf("Disconnected: Steam no longer syncs. 36 game pages left your library, 1 stays, without Steam's part."), said)
    }

    @Test
    fun `a key that can't be forgotten removes nothing, and only the failure's type is said`() = runTest(testDispatcher) {
        coEvery { account.access() } returns access
        coEvery { account.disconnect() } throws IOException("key store $key")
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
    fun `a Steam disconnected before can still have its games removed`() = runTest(testDispatcher) {
        coEvery { library.gamesOf(GameConsole.STEAM) } returns PlatformGames(leaving = 2, listed = 2)
        coEvery { library.leave(GameConsole.STEAM) } returns LeaveResult.Unreachable
        val vm = viewModel()
        advanceUntilIdle()
        vm.removeGames(say)
        advanceUntilIdle()
        assertEquals(
            "Steam's games stay for now: GitHub can't be reached, and may have newer pages. Once it can, tap Remove its games.",
            vm.state.value.message
        )
        assertTrue(vm.state.value.games!!.inLibrary)
        coVerify(exactly = 0) { account.disconnect() }
        coVerify(exactly = 0) { scheduler.update() }
    }

    @Test
    fun `a read-only device connects nothing and counts nothing`() = runTest(testDispatcher) {
        VaultWriteGate.readOnly = true
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.readOnly)
        vm.key = key
        vm.profile = address
        vm.connect()
        advanceUntilIdle()
        coVerify(exactly = 0) { account.connect(any(), any()) }
        coVerify(exactly = 0) { library.gamesOf(any()) }
        noSync()
        assertNull(vm.state.value.games)
    }
}
