package cloud.wafflecommons.pixelbrainreader.ui.games

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformGames
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccount
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamStatus
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSync
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSyncSummary
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.workers.GamesSyncScheduler
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.ui.utils.launchToTheEnd
import cloud.wafflecommons.pixelbrainreader.ui.utils.pageOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class SteamSettingsUiState(
    val connected: Boolean = false,
    val status: SteamStatus? = null,
    /** The page's own action runs: Connect with its first sync, Sync now, Disconnect. */
    val working: Boolean = false,
    /** A Steam sync runs, wherever it started. */
    val syncing: Boolean = false,
    /** The last action's result, in words. */
    val message: String? = null,
    /** What Steam has in the library (PL); null until it's counted, and on a read-only device. */
    val games: PlatformGames? = null,
    val readOnly: Boolean = VaultWriteGate.readOnly,
    /** AppClock's day: "Last sync" says its day from it, and follows midnight. */
    val today: LocalDate
) {
    /** The page waits: its own action, or a sync, so a page reopened during a sync says "Syncing…". */
    val busy: Boolean get() = working || syncing
}

/**
 * Settings › Games › Steam (15.1, ST), on the consoles' pages' frame: Connect with the owner's own key and their
 * profile, the first sync of a new account as the baseline, Sync now, Disconnect, which takes Steam's games out of
 * the library, and the last sync's line. Whatever was started here runs to its end, its page closed or not.
 * Nothing Steam runs on a read-only device.
 */
@HiltViewModel
class SteamSettingsViewModel @Inject constructor(
    private val account: SteamAccount,
    private val steamSync: SteamSync,
    private val scheduler: GamesSyncScheduler,
    private val clock: AppClock,
    private val library: PlatformLibrary,
    @param:ApplicationScope private val appScope: CoroutineScope
) : ViewModel() {

    private val _state = MutableStateFlow(SteamSettingsUiState(today = clock.today.value))
    val state: StateFlow<SteamSettingsUiState> = _state.asStateFlow()

    /** The key as pasted, in the page only until Steam takes it: refused, it stays there to be corrected. */
    var key by mutableStateOf("")

    /** The profile's address as typed; the known one's number once connected. */
    var profile by mutableStateOf("")

    /** The last count of its games: a newer one replaces it. */
    private var counting: Job? = null

    init {
        viewModelScope.launch { account.status.collect { status -> _state.update { it.copy(status = status) } } }
        viewModelScope.launch {
            var was = false
            steamSync.syncing.collect { syncing ->
                _state.update { it.copy(syncing = syncing) }
                if (was && !syncing) refresh()
                was = syncing
            }
        }
        viewModelScope.launch { clock.today.collect { day -> _state.update { it.copy(today = day) } } }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            try {
                val access = account.access()
                // Another key over the same profile: only the key is to paste.
                if (access != null && profile.isBlank()) profile = access.profile
                _state.update { it.copy(connected = access != null, readOnly = VaultWriteGate.readOnly) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The phone's key store couldn't be read: the page keeps what it shows.
                Log.w(TAG, "Steam settings: the key couldn't be read (${e.javaClass.simpleName})")
            }
        }
        countGames()
    }

    /** What Steam has in the library, on its own: its pages are read from the disk. */
    private fun countGames() {
        if (VaultWriteGate.readOnly) return
        counting?.cancel()
        counting = viewModelScope.launch {
            try {
                val games = library.gamesOf(GameConsole.STEAM)
                _state.update { it.copy(games = games) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Steam settings: its games couldn't be counted (${e.javaClass.simpleName})")
            }
        }
    }

    /**
     * Tries the key and the profile on Steam, keeps them, then the first sync: a baseline for a new account (play
     * counts from now on), while another key over the same profile keeps the play since the last sync.
     */
    fun connect() {
        if (VaultWriteGate.refuses()) {
            _state.update { it.copy(readOnly = true, message = VaultWriteGate.onYourPhone("connect Steam on your phone.")) }
            return
        }
        val pasted = key
        val typed = profile
        act {
            appScope.async { account.connect(pasted, typed).onSuccess { scheduler.update() } }.await().onFailure { return@act it.message }
            key = ""
            // The page says so at once, while the first sync reads the games (about twenty seconds for forty of them).
            _state.update { it.copy(connected = true, message = CONNECTED_MESSAGE) }
            val baseline = account.baselinePending()
            appScope.async { steamSync.sync() }.await().fold(
                { s ->
                    if (baseline) {
                        "Connected: ${s.titles} games found. Play time counts from now on." + pagesNote(s)
                    } else {
                        "Connected again. " + syncedLine(s)
                    }
                },
                { e -> "Connected, but the first sync failed: ${e.message}" }
            )
        }
    }

    fun syncNow() = act { appScope.async { steamSync.sync() }.await().fold({ s -> syncedLine(s) }, { e -> e.message }) }

    /**
     * Forgets the key and the profile, then takes Steam's games out (PL); the nightly slots stay while a console is
     * connected. [say] tells what came of it once this page has closed.
     */
    fun disconnect(say: (String) -> Unit) = leave(disconnects = true, say)

    /** Takes out the games of a Steam already disconnected (PL), or finishes a removal that stopped. */
    fun removeGames(say: (String) -> Unit) = leave(disconnects = false, say)

    private fun leave(disconnects: Boolean, say: (String) -> Unit) = act(say) {
        // Counted again at the end: what it has is changing.
        _state.update { it.copy(games = null, message = if (disconnects) null else "Steam's games are leaving your library…") }
        if (disconnects) {
            account.disconnect()
            scheduler.update()
            profile = ""
            _state.update { it.copy(connected = false, message = "Disconnected. Its games are leaving your library…") }
        }
        // A sync under way ends first.
        steamSync.idle()
        PlatformWords.after("Steam", library.leave(GameConsole.STEAM), disconnects)
    }

    /**
     * [block] to its end, once nothing else runs; its words, or an unexpected failure's (the phone's key store,
     * say), show on the page, or go to [say] once it has closed.
     */
    private fun act(say: (String) -> Unit = {}, block: suspend () -> String?) {
        if (_state.value.busy) return
        launchToTheEnd {
            _state.update { it.copy(working = true, message = null) }
            val said = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The type only: a message could carry an address with the profile in it.
                Log.w(TAG, "Steam settings: ${e.javaClass.simpleName}")
                "Something went wrong (${e.javaClass.simpleName}): try again."
            }
            _state.update { it.copy(working = false, message = said) }
            if (pageOpen) refresh() else if (said != null) say(said)
        }
    }

    private fun syncedLine(s: SteamSyncSummary): String =
        "Synced ${s.titles} games: ${s.sessions} new sessions, ${s.achievementSets} achievement lists updated." + pagesNote(s)

    private fun pagesNote(s: SteamSyncSummary): String = PlatformWords.back(s.pagesBack) + createdPagesNote(s.pagesCreated)

    private companion object {
        const val TAG = "SteamSettings"

        /** Once Steam took the key, while the first sync runs. */
        const val CONNECTED_MESSAGE = "Connected. The first sync is reading your Steam games…"
    }
}
