package cloud.wafflecommons.pixelbrainreader.ui.games

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameArt
import cloud.wafflecommons.pixelbrainreader.data.games.GameArtRules
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameDays
import cloud.wafflecommons.pixelbrainreader.data.games.GameGroup
import cloud.wafflecommons.pixelbrainreader.data.games.GameHours
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GameNames
import cloud.wafflecommons.pixelbrainreader.data.games.GameNightOutcome
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GamePages
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GuideNote
import cloud.wafflecommons.pixelbrainreader.data.games.LastPlayed
import cloud.wafflecommons.pixelbrainreader.data.games.LinksRead
import cloud.wafflecommons.pixelbrainreader.data.games.OrphanedPage
import cloud.wafflecommons.pixelbrainreader.data.games.OrphanedSessions
import cloud.wafflecommons.pixelbrainreader.data.games.PsnSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.PsnTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.SessionCheck
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.XboxSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.XboxTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnAccount
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnException
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnStatus
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnSync
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccount
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamException
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamStatus
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSync
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxAccount
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxException
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxStatus
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxSync
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** One game of the library: its page and what the consoles and the sessions say about it. */
data class GameRow(
    val page: GamePage,
    val hours: Double?,
    val trophyPercent: Int?,
    /** The share of the Xbox achievements earned (13.3): the best of the page's Xbox titles. */
    val achievementPercent: Int?,
    val lastPlayed: LocalDate?,
    /** The game's picture (13.4, P1): the owner's, else PlayStation's, else Xbox's, else its initials. */
    val art: GameArt,
    /**
     * When it was last played (13.5, FV7: the Favorites' order): the latest of its sessions' starts
     * and the platforms' last-played times; null when never played.
     */
    val lastPlayedAt: LocalDateTime? = null
)

/**
 * A console title no page claims (the folds under the library), or one still linked to a page that
 * was deleted; also a title the owner hid (13.4: the Hidden folds). [hours] is null when the console
 * doesn't say (an Xbox title without its minutes). [looksLike] (13.4, the owner's call): a page whose
 * name begins with this title, word for word, offered in one tap and never linked on its own.
 * [neverPlayed] (15.1): a Steam game never opened, which gets no page by itself.
 */
data class UnlinkedTitle(
    val titleId: String,
    val name: String,
    val hours: Double?,
    val lastPlayed: LocalDate?,
    val console: GameConsole = GameConsole.PSN,
    val art: GameArt = GameArtRules.initialsOnly(name),
    val looksLike: GamePage? = null,
    val neverPlayed: Boolean = false
) {
    /** The title in [GamesUiState.pendingHidden]: its console and id. */
    val foldKey: String get() = "$console:$titleId"
}

/**
 * The PSN line of the tab: hidden when the build has no client. [syncing] (13.4): a sync runs now;
 * [readOnly]: a read-only device, where PlayStation syncs on the phone.
 */
data class PsnLine(
    val configured: Boolean,
    val connected: Boolean,
    val status: PsnStatus?,
    val expiresInDays: Long?,
    val syncing: Boolean = false,
    val readOnly: Boolean = false
)

/** The Xbox line of the tab (13.3): hidden when the build has no Xbox app. [syncing] and [readOnly] as PSN's. */
data class XboxLine(
    val configured: Boolean,
    val connected: Boolean,
    val status: XboxStatus?,
    val syncing: Boolean = false,
    val readOnly: Boolean = false
)

/** The Steam line of the tab (15.1), in every build: the key is the owner's own. [syncing] and [readOnly] as PSN's. */
data class SteamLine(
    val connected: Boolean,
    val status: SteamStatus?,
    val syncing: Boolean = false,
    val readOnly: Boolean = false
)

data class GamesUiState(
    /**
     * AppClock's day at the last load (13.4): every "today" and "yesterday" on the tab follows it,
     * midnight included (the day's change makes a state of its own, so the labels recompose).
     */
    val today: LocalDate,
    val loading: Boolean = true,
    /** Every page's row, by the pages' order. */
    val rows: List<GameRow> = emptyList(),
    /** The state groups; the Backlog's without its favorites (13.5, FV1: they show in [favorites]). */
    val groups: Map<GameGroup, List<GameRow>> = emptyMap(),
    /** The Backlog group's starred games (13.5, FV1/FV7), the Favorites carousel's, last played first. */
    val favorites: List<GameRow> = emptyList(),
    val pages: List<GamePage> = emptyList(),
    val unlinked: List<UnlinkedTitle> = emptyList(),
    /** The titles the owner hid, per console (13.4): the Hidden folds, each with Unhide. */
    val hidden: List<UnlinkedTitle> = emptyList(),
    /** Typed sessions whose page is gone (13.4): the fold that links them to another page. */
    val orphans: List<OrphanedPage> = emptyList(),
    /** Hides not yet read back from links.json ([UnlinkedTitle.foldKey]): those rows leave the fold at once. */
    val pendingHidden: Set<String> = emptySet(),
    /**
     * Stars not yet read back from their pages (13.5, page path to the value asked): a long-pressed
     * game moves at once, and wins over its page's own value until a load reads it, or until a load
     * that started after its save ends.
     */
    val pendingFavorites: Map<String, Boolean> = emptyMap(),
    /** links.json can't be read (13.4): the console folds wait, and the tab says so. */
    val linksUnreadable: Boolean = false,
    val running: RunningGame? = null,
    val runningTitle: String? = null,
    /** The running game's picture (13.4, P1): the wide card's cover. */
    val runningArt: GameArt? = null,
    /** The running session's "Still playing?", while unanswered (13.1). */
    val runningCheck: SessionCheck? = null,
    /** The running game's pinned build (13.6, GV1): the Now playing card opens it. */
    val runningBuild: GuideNote? = null,
    /** The game played last: the session picker's default (RFC-009 §4.3). */
    val lastPlayedPath: String? = null,
    val psn: PsnLine = PsnLine(configured = false, connected = false, status = null, expiresInDays = null),
    val xbox: XboxLine = XboxLine(configured = false, connected = false, status = null),
    /** Null until the first load. */
    val steam: SteamLine? = null,
    val readOnly: Boolean = VaultWriteGate.readOnly,
    /** A game night would have started, but Do Not Disturb access isn't granted yet. */
    val askAccess: Boolean = false,
    /** The Personal mode as the owner named it in Modes settings (13.4): the game night dialog's word. */
    val personalLabel: String = ModeAppearance.defaultLabel(ContextMode.PERSONAL)
) {
    /** [page]'s star as the tab shows it (13.5): a star not yet read back first, else the page's own. */
    fun isFavorite(page: GamePage): Boolean = pendingFavorites[page.path] ?: page.favorite

    /** Some game is starred (13.5): the empty Favorites hint (default 3) goes with the first one. */
    val anyFavorite: Boolean get() = pages.any(::isFavorite)
}

/**
 * The tab with [path]'s star asked as [wanted] (13.5, FV3): the game moves at once, before any write,
 * as the ViewModel's long-press does (the device test draws the same move).
 */
internal fun GamesUiState.withFavoritePending(path: String, wanted: Boolean): GamesUiState =
    withPendingFavorites(pendingFavorites + (path to wanted))

/** The tab with [path]'s pending star dropped (a refused write): the game goes back where its page says. */
internal fun GamesUiState.withoutFavoritePending(path: String): GamesUiState =
    withPendingFavorites(pendingFavorites - path)

private fun GamesUiState.withPendingFavorites(pending: Map<String, Boolean>): GamesUiState {
    val sections = GamesLibrary.sections(rows, pending)
    return copy(pendingFavorites = pending, groups = sections.groups, favorites = sections.favorites)
}

/** What an Undo on the tab's snackbar gives back (13.4). */
sealed interface GamesUndo {
    /** A title just hidden: back in its fold. */
    data class Unhide(val title: UnlinkedTitle) : GamesUndo

    /** A title just linked to [page]: its link back to [previous] (none: no link), unless it moved since. */
    data class Unlink(val title: UnlinkedTitle, val page: String, val previous: String?) : GamesUndo

    /** A game just starred or unstarred (13.5, FV3): [favorite] is the value Undo puts back. */
    data class Favorite(val page: GamePage, val favorite: Boolean) : GamesUndo
}

/** A line for the tab's snackbar, with its Undo when it has one. */
data class GamesMessage(val text: String, val undo: GamesUndo? = null)

/**
 * The Games tab (RFC-009 §4.1; 13.3: the Xbox beside the PlayStation; 15.1: Steam; 13.4: pictures, a grid, and
 * nothing read while the tab isn't on screen).
 */
@HiltViewModel
class GamesViewModel @Inject constructor(
    private val games: GamesRepository,
    private val controller: GameSessionController,
    private val account: PsnAccount,
    private val xboxAccount: XboxAccount,
    private val steamAccount: SteamAccount,
    private val clock: AppClock,
    private val psnSync: PsnSync,
    private val xboxSync: XboxSync,
    private val steamSync: SteamSync,
    private val modesRepository: ModesRepository
) : ViewModel() {

    private val _state = MutableStateFlow(GamesUiState(today = clock.today.value))
    val state: StateFlow<GamesUiState> = _state.asStateFlow()

    private val _messages = Channel<GamesMessage>(Channel.BUFFERED)

    /** The snackbar's lines, each shown once. */
    val messages: Flow<GamesMessage> = _messages.receiveAsFlow()

    /**
     * The games tick each pending star's save reached (13.5, page path to tick; read and written on
     * Main): a load that started at or past it drops that star whatever it reads.
     */
    private val favoriteSaves = HashMap<String, Int>()

    /**
     * Keeps the tab's state current while the screen collects it (13.4, the audit's background
     * reloads): the screen calls this inside `repeatOnLifecycle(STARTED)`, so a tab left, or the app
     * sent to the background, reads nothing, and each return loads once. The first value of the
     * games files' ticks loads at once; a burst of writes (a sync's) loads once, [RELOAD_DEBOUNCE_MS]
     * after its last one. A day change, the running session, its question, the platforms' lines and
     * their syncs load too. Each load reads the disk, then builds the rows off the main thread; a
     * newer trigger cancels a load still running.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    suspend fun watch() {
        val ticks = games.changes.withIndex()
            .debounce { tick -> if (tick.index == 0) 0L else RELOAD_DEBOUNCE_MS }
            .map { it.value }
        val session = combine(controller.running, controller.runningCheck) { running, check -> SessionInputs(running, check) }
        val consoles = combine(
            combine(account.status, psnSync.syncing, ::Pair),
            combine(xboxAccount.status, xboxSync.syncing, ::Pair),
            combine(steamAccount.status, steamSync.syncing, ::Pair)
        ) { psn, xbox, steam -> ConsoleInputs(psn.first, xbox.first, steam.first, psn.second, xbox.second, steam.second) }
        combine(ticks, session, consoles, clock.today) { tick, sessionInputs, consoleInputs, day -> Inputs(tick, sessionInputs, consoleInputs, day) }
            .distinctUntilChanged()
            .mapLatest { inputs -> inputs.tick to load(inputs) }
            .collect { (tick, loaded) ->
                _state.update { current ->
                    if (loaded == null) {
                        current.copy(loading = false)
                    } else {
                        // 13.5: a star not read back yet keeps its game where the long-press put it.
                        val pendingFavorites = GamesLibrary.stillPendingFavorites(current.pendingFavorites, loaded.pages, favoriteSaves, tick)
                        val merged = if (pendingFavorites.isEmpty()) loaded else loaded.withPendingFavorites(pendingFavorites)
                        merged.copy(
                            pendingHidden = GamesLibrary.stillPending(current.pendingHidden, loaded.unlinked),
                            askAccess = current.askAccess
                        )
                    }
                }
            }
    }

    /** One load: the disk first, then the pure build on Default; null when a read failed (the tab keeps what it shows). */
    private suspend fun load(inputs: Inputs): GamesUiState? = try {
        val pages = games.pages()
        val psn = games.snapshot()
        val xbox = games.xboxSnapshot()
        val steam = games.steamSnapshot()
        val links = games.linksRead()
        // Every month on disk (13.4): a game's typed hours count them all, not the last year's.
        val sessions = games.allSessions()
        val covers = games.coverFiles(pages)
        // A picture replaced at the same path loads again: its last change is part of its picture.
        val stamps: Map<String, Long> =
            if (covers.isEmpty()) emptyMap() else withContext(Dispatchers.IO) { covers.mapValues { (_, file) -> file.lastModified() } }
        // A build without a client never reads its sign-in.
        val tokens = if (account.configured) account.tokens() else null
        val xboxConnected = xboxAccount.configured && xboxAccount.isConnected()
        val steamConnected = steamAccount.isConnected()
        val today = clock.today.value
        val zone = ZoneId.systemDefault()
        val resolve = games.resolver(pages, links.links)
        val library = withContext(Dispatchers.Default) {
            GamesLibrary.build(
                pages = pages,
                psn = psn,
                xbox = xbox,
                links = links,
                sessions = sessions,
                resolve = resolve,
                today = today,
                zone = zone,
                covers = covers,
                coverStamps = stamps,
                running = inputs.session.running,
                steam = steam
            )
        }
        val readOnly = VaultWriteGate.readOnly
        val now = System.currentTimeMillis()
        // 13.6 (GV1): the running game's pinned build, read from its note.
        val runningBuild = inputs.session.running?.let { r -> pages.firstOrNull { it.path == r.page } }?.let { games.pinnedBuild(it) }
        GamesUiState(
            loading = false,
            today = today,
            rows = library.rows,
            groups = library.groups,
            favorites = library.favorites,
            pages = pages,
            unlinked = library.unlinked,
            hidden = library.hidden,
            orphans = library.orphans,
            linksUnreadable = !links.readable,
            running = inputs.session.running,
            runningTitle = library.runningTitle,
            runningArt = library.runningArt,
            runningCheck = inputs.session.check?.takeIf { it.askedAt != null },
            runningBuild = runningBuild,
            lastPlayedPath = library.lastPlayedPath,
            // 13.4: the statuses as they come; a Disconnect's null clears the line, it never keeps the last one.
            psn = PsnLine(
                configured = account.configured,
                connected = tokens != null,
                status = inputs.consoles.psn,
                expiresInDays = tokens?.let { t -> (t.refreshExpiresAt - now).coerceAtLeast(0) / DAY_MS },
                syncing = inputs.consoles.psnSyncing,
                readOnly = readOnly
            ),
            xbox = XboxLine(
                configured = xboxAccount.configured,
                connected = xboxConnected,
                status = inputs.consoles.xbox,
                syncing = inputs.consoles.xboxSyncing,
                readOnly = readOnly
            ),
            steam = SteamLine(
                connected = steamConnected,
                status = inputs.consoles.steam,
                syncing = inputs.consoles.steamSyncing,
                readOnly = readOnly
            ),
            readOnly = readOnly,
            personalLabel = modesRepository.visibility.value.appearance.label(ContextMode.PERSONAL)
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The type and frames only: a message can hold a page's path.
        Log.w(TAG, "The Games tab couldn't load: " + AppScopeErrors.describe(e))
        null
    }

    /** Starts [page], [minutesAgo] earlier when the owner was already playing (13.1). */
    fun start(page: GamePage, minutesAgo: Int = 0) {
        viewModelScope.launch {
            val outcome = controller.start(page, startedMinutesAgo = minutesAgo)
            if (outcome == GameNightOutcome.NEEDS_ACCESS) {
                _state.update { it.copy(askAccess = true) }
            } else if (outcome == null && !VaultWriteGate.readOnly && _state.value.running != null) {
                // 13.4: the running session couldn't be saved, so it keeps running and nothing new starts.
                _messages.send(GamesMessage("The game being played couldn't be saved, so it keeps running"))
            }
        }
    }

    /** "Still playing?" answered from the tab (13.1). */
    fun keepPlaying() {
        viewModelScope.launch { controller.keepPlaying() }
    }

    fun stop() {
        viewModelScope.launch { controller.stop() }
    }

    fun dismissAccess() = _state.update { it.copy(askAccess = false) }

    /**
     * [title] linked to [page], among its own console's links (13.3: Xbox's apart from PSN's): from
     * the page picker, or in one tap to the page it looks like (13.4). The snackbar says so, with an
     * Undo that puts the link back as it was: the app has no other way to undo a link.
     */
    fun link(title: UnlinkedTitle, page: GamePage) {
        viewModelScope.launch {
            var previous: String? = null
            val saved = games.updateLinks { links ->
                previous = links.consolePage(title.console, title.titleId)
                links.linkConsole(title.console, title.titleId, page.path)
            }
            if (saved == null) {
                _messages.send(GamesMessage(refusal("Couldn't link ${title.name}")))
            } else {
                // 13.4 review: a title taken off a page that's gone (renamed): the past week's notes
                // drop the old page's lines as the new page's come in.
                previous?.takeIf { old -> old != page.path && games.pages().none { it.path == old } }?.let { old ->
                    val today = LocalDate.now()
                    controller.refreshDays(
                        (1L..GamesRepository.PAST_DAYS).mapTo(HashSet()) { today.minusDays(it) },
                        replacingKeys = setOf(OrphanedSessions.keyOfPath(old))
                    )
                }
                _messages.send(GamesMessage("${title.name} linked to ${page.title}", GamesUndo.Unlink(title, page.path, previous)))
            }
        }
    }

    /**
     * [title] out of its console's fold (13.4): its row leaves at once, before the write; its link,
     * if any, is kept. Saved: "<name> hidden" with Undo; refused: the row comes back with the reason.
     */
    fun hide(title: UnlinkedTitle) {
        val key = title.foldKey
        _state.update { it.copy(pendingHidden = it.pendingHidden + key) }
        viewModelScope.launch {
            val saved = games.updateLinks { it.hideConsole(title.console, title.titleId) }
            if (saved != null) {
                _messages.send(GamesMessage("${title.name} hidden", GamesUndo.Unhide(title)))
            } else {
                _state.update { it.copy(pendingHidden = it.pendingHidden - key) }
                _messages.send(GamesMessage(refusal("Couldn't hide ${title.name}")))
            }
        }
    }

    /** [title] back in its console's fold (13.4: Undo, or the Hidden fold's Unhide); its link untouched. */
    fun unhide(title: UnlinkedTitle) {
        _state.update { it.copy(pendingHidden = it.pendingHidden - title.foldKey) }
        viewModelScope.launch {
            val saved = games.updateLinks { it.unhideConsole(title.console, title.titleId) }
            if (saved == null) _messages.send(GamesMessage(refusal("Couldn't bring back ${title.name}")))
        }
    }

    /** The snackbar's Undo. */
    fun undo(undo: GamesUndo) {
        when (undo) {
            is GamesUndo.Unhide -> unhide(undo.title)
            is GamesUndo.Unlink -> viewModelScope.launch {
                val saved = games.updateLinks { links ->
                    GamesLibrary.linkedBack(links, undo.title.console, undo.title.titleId, undo.page, undo.previous)
                }
                if (saved == null) _messages.send(GamesMessage(refusal("Couldn't undo the link of ${undo.title.name}")))
            }
            // The same move as the long-press, without an Undo of its own.
            is GamesUndo.Favorite -> writeFavorite(undo.page, undo.favorite, offerUndo = false)
        }
    }

    /**
     * A long-press on a cover or a tile (13.5, FV3): [page] starred, or unstarred when it is one,
     * at once (it moves before the write), then written to its page. Saved: "<title> added to
     * favorites" with Undo; refused: it goes back and the snackbar says so. Nothing on a read-only
     * device, whose tab offers no long-press (default 4).
     */
    fun toggleFavorite(page: GamePage) {
        if (VaultWriteGate.refuses()) return
        writeFavorite(page, wanted = !_state.value.isFavorite(page), offerUndo = true)
    }

    private fun writeFavorite(page: GamePage, wanted: Boolean, offerUndo: Boolean) {
        val path = page.path
        // A new ask: no save of it yet, so every load keeps it until one reads it back.
        favoriteSaves -= path
        _state.update { it.withFavoritePending(path, wanted) }
        viewModelScope.launch {
            val saved = try {
                games.setFavorite(path, wanted, clock.today.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The type only: a message can hold the page's path.
                Log.w(TAG, "A favorite couldn't be saved: " + AppScopeErrors.describe(e))
                false
            }
            if (saved) {
                // Still the star asked (a newer ask of the other value keeps its own): every load from
                // this tick on read this save or a newer page, so the first one to end drops the star.
                if (_state.value.pendingFavorites[path] == wanted) favoriteSaves[path] = games.changes.value
                if (offerUndo) {
                    val text = if (wanted) "${page.title} added to favorites" else "${page.title} removed from favorites"
                    _messages.send(GamesMessage(text, GamesUndo.Favorite(page, favorite = !wanted)))
                }
            } else {
                // A newer toggle of the same game since keeps its own move.
                _state.update { if (it.pendingFavorites[path] == wanted) it.withoutFavoritePending(path) else it }
                // A star never touches links.json: its notice would mislead here.
                _messages.send(GamesMessage("Couldn't change the favorite of ${page.title}"))
            }
        }
    }

    /** A page for [title] (13.4: the fold's "Create a page" for a title that looks like a page), linked with it. */
    fun createPage(title: UnlinkedTitle) {
        viewModelScope.launch {
            val page = games.createPageFor(title.console, title.titleId)
            _messages.send(GamesMessage(if (page != null) "Page created" else refusal("The page couldn't be created")))
        }
    }

    /**
     * The typed sessions of a page that's gone, moved to [page] (13.4, the audit's renamed pages):
     * every month on disk, then the notes of the days they fall on follow.
     */
    fun linkOrphan(orphan: OrphanedPage, page: GamePage) {
        viewModelScope.launch {
            val days = games.relinkManualSessions(orphan.oldPath, page.path)
            if (days == null) {
                _messages.send(GamesMessage("Couldn't link the sessions of ${orphan.name}"))
                return@launch
            }
            controller.refreshDays(days, replacingKeys = setOf(OrphanedSessions.keyOfPath(orphan.oldPath)))
            _messages.send(GamesMessage("Sessions of ${orphan.name} linked to ${page.title}"))
        }
    }

    /** Why links.json refused a change: the file can't be read (it is never rebuilt), else [fallback]. */
    private suspend fun refusal(fallback: String): String =
        if (!games.linksRead().readable) GamesLines.LINKS_UNREADABLE else fallback

    /** What a load follows: the games files' ticks, the session, the console lines and the day. */
    private data class Inputs(val tick: Int, val session: SessionInputs, val consoles: ConsoleInputs, val today: LocalDate)

    private data class SessionInputs(val running: RunningGame?, val check: SessionCheck?)

    private data class ConsoleInputs(
        val psn: PsnStatus?,
        val xbox: XboxStatus?,
        val steam: SteamStatus?,
        val psnSyncing: Boolean,
        val xboxSyncing: Boolean,
        val steamSyncing: Boolean
    )

    private companion object {
        const val TAG = "GamesTab"

        /** A burst of games writes (a sync's) loads once, this long after its last one. */
        const val RELOAD_DEBOUNCE_MS = 300L

        const val DAY_MS = 86_400_000L
    }
}

/** What the tab shows, built from what one load read ([GamesLibrary.build]). */
internal data class GamesLibraryView(
    val rows: List<GameRow>,
    val groups: Map<GameGroup, List<GameRow>>,
    /** The Backlog group's starred games (13.5), out of its group: [GamesLibrary.sections]. */
    val favorites: List<GameRow>,
    val unlinked: List<UnlinkedTitle>,
    val hidden: List<UnlinkedTitle>,
    val orphans: List<OrphanedPage>,
    val lastPlayedPath: String?,
    val runningTitle: String?,
    val runningArt: GameArt?
)

/**
 * The library cut into the tab's sections (13.5, FV1): the state groups, the Backlog's without its
 * favorites, and those favorites apart. Favorites is a section, not a [GameGroup]: that enum maps
 * states.
 */
internal data class LibrarySections(val groups: Map<GameGroup, List<GameRow>>, val favorites: List<GameRow>)

/** The library's rows and folds, from the pages, the platforms' snapshots and the sessions (pure, 13.3; 13.4: pictures, hidden titles, typed sessions of a page that's gone). */
internal object GamesLibrary {

    /**
     * How far back the game played last looks in the sessions: GameSessionController.defaultPage's
     * window, so the picker's "Played last" and the tile's game agree.
     */
    const val LAST_PLAYED_DAYS = 60L

    /** FV7: the played first, the latest first; then the never played; each tie A to Z (any case), then by path. */
    val FAVORITES_ORDER: Comparator<GameRow> =
        compareBy<GameRow, LocalDateTime?>(nullsLast(reverseOrder())) { it.lastPlayedAt }
            .thenBy { it.page.title.lowercase() }
            .thenBy { it.page.path }

    /**
     * FV1: the state groups ([GamePages.grouped]: paused first in the Backlog, then A to Z). The
     * Backlog group's favorites (backlog, paused or no state) leave it for
     * [LibrarySections.favorites], in [FAVORITES_ORDER]; a starred game in Playing, Next or Done
     * stays in its group. Each game shows once. [pending] (path to the value asked) wins over the
     * page's own value.
     */
    fun sections(rows: List<GameRow>, pending: Map<String, Boolean> = emptyMap()): LibrarySections {
        val byPath = rows.associateBy { it.page.path }
        val grouped = GamePages.grouped(rows.map { it.page }).mapValues { (_, list) -> list.mapNotNull { byPath[it.path] } }
        val (favorites, rest) = grouped[GameGroup.BACKLOG].orEmpty().partition { pending[it.page.path] ?: it.page.favorite }
        return LibrarySections(groups = grouped + (GameGroup.BACKLOG to rest), favorites = favorites.sortedWith(FAVORITES_ORDER))
    }

    /**
     * The stars still to read back (13.5): a pending one is dropped once a load reads its page with
     * the value asked, once the page is gone, or once a load that started at or past the games tick
     * its save reached ([savedAt], by path; [loadedTick] the load's) ends, whatever it read: that
     * load read the saved page or a newer one (unstarred on the game's page since, pulled).
     */
    fun stillPendingFavorites(
        pending: Map<String, Boolean>,
        pages: List<GamePage>,
        savedAt: Map<String, Int> = emptyMap(),
        loadedTick: Int = 0
    ): Map<String, Boolean> {
        if (pending.isEmpty()) return pending
        val byPath = pages.associateBy { it.path }
        return pending.filter { (path, wanted) ->
            val page = byPath[path] ?: return@filter false
            val saved = savedAt[path]
            page.favorite != wanted && (saved == null || loadedTick < saved)
        }
    }

    /**
     * Everything the tab lists, from one load's reads: a row per page (hours from [sessions], every
     * month of them), the groups and the Backlog's favorites (13.5: [sections]), the console folds
     * and the Hidden folds (none while links.json can't be read: every title would look unclaimed),
     * the typed sessions of a page that's gone, the game
     * played last, and the running game's title and picture (its page's, or its file name's once the
     * page is gone). [covers]: the owner's pictures by page path, [coverStamps] their last changes.
     */
    fun build(
        pages: List<GamePage>,
        psn: PsnSnapshot?,
        xbox: XboxSnapshot?,
        links: LinksRead,
        sessions: List<GameSessionRecord>,
        resolve: (GameSessionRecord) -> GamePage?,
        today: LocalDate,
        zone: ZoneId,
        covers: Map<String, File> = emptyMap(),
        coverStamps: Map<String, Long> = emptyMap(),
        running: RunningGame? = null,
        steam: SteamSnapshot? = null
    ): GamesLibraryView {
        // One cell per path: the grid's keys are the paths.
        val library = pages.distinctBy { it.path }
        // Every month's sessions (13.4): GameDays.totals day by day, the same sums without reading
        // every session once per day of the history.
        val totals = HashMap<String, Int>()
        sessions.groupBy { it.date }.values.forEach { day ->
            GameDays.totals(day, resolve).forEach { (path, minutes) -> totals[path] = (totals[path] ?: 0) + minutes }
        }
        val playedDays = HashMap<String, MutableList<LocalDate>>()
        // 13.5 (FV7): each session's start too, so the favorites go by the moment last played.
        val playedAt = HashMap<String, MutableList<LocalDateTime>>()
        sessions.forEach { record ->
            val path = resolve(record)?.path ?: return@forEach
            val day = runCatching { LocalDate.parse(record.date) }.getOrNull() ?: return@forEach
            playedDays.getOrPut(path) { ArrayList() }.add(day)
            val start = record.start?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.MIDNIGHT
            playedAt.getOrPut(path) { ArrayList() }.add(day.atTime(start))
        }
        val rows = library.map { page ->
            val titles = GameArtRules.titlesOf(page, links.links, psn, xbox, steam)
            row(
                page = page,
                psn = titles.psn,
                xbox = titles.xbox,
                steam = titles.steam,
                sessionMinutes = totals[page.path] ?: 0,
                playedDays = playedDays[page.path].orEmpty(),
                zone = zone,
                ownCover = covers[page.path],
                ownCoverStamp = coverStamps[page.path] ?: 0L,
                playedAt = playedAt[page.path].orEmpty()
            )
        }
        val byPath = rows.associateBy { it.page.path }
        val sections = sections(rows)
        val paths = library.mapTo(HashSet()) { it.path }
        val unlinked = if (links.readable) unlinked(psn, xbox, links.links, paths, zone, library, steam) else emptyList()
        val hidden = if (links.readable) hidden(psn, xbox, links.links, zone, steam) else emptyList()
        val recent = today.minusDays(LAST_PLAYED_DAYS).toString()..today.toString()
        val lastPlayed = LastPlayed.page(library, links.links, sessions.filter { it.date in recent }, psn, xbox, zone, steam, resolve)
        val runningPage = running?.let { r -> library.firstOrNull { it.path == r.page } ?: OrphanedSessions.movedTo(r.page, library) }
        val runningTitle = running?.let { r -> runningPage?.title ?: fileTitle(r.page) }
        val runningArt = runningTitle?.let { title -> runningPage?.let { byPath[it.path]?.art } ?: GameArtRules.initialsOnly(title) }
        return GamesLibraryView(
            rows = rows,
            groups = sections.groups,
            favorites = sections.favorites,
            unlinked = unlinked,
            hidden = hidden,
            orphans = OrphanedSessions.of(sessions, library, links.links.waiting.keys),
            lastPlayedPath = lastPlayed?.path,
            runningTitle = runningTitle,
            runningArt = runningArt
        )
    }

    /**
     * [page]'s row; [psn], [xbox] and [steam] are the page's linked titles of each platform. The hours add
     * their totals once one measures the game, else `played_before` plus the sessions (XB3); the picture
     * is the owner's [ownCover] (13.4, P5), else PlayStation's, else Xbox's (P7), else Steam's, else the
     * initials, by [GameArtRules.of]. [ownCoverStamp]: the cover's last change, so a replaced one loads again.
     * [playedAt] (13.5): the sessions' starts; with the platforms' last-played times and [playedDays]
     * (at midnight) they make the row's [GameRow.lastPlayedAt].
     */
    fun row(
        page: GamePage,
        psn: List<PsnTitleState>,
        xbox: List<XboxTitleState>,
        sessionMinutes: Int,
        playedDays: List<LocalDate>,
        zone: ZoneId,
        ownCover: File? = null,
        ownCoverStamp: Long = 0L,
        playedAt: List<LocalDateTime> = emptyList(),
        steam: List<SteamTitleState> = emptyList()
    ): GameRow {
        val art = GameArtRules.of(page, ownCover, psn, xbox, steam)
        val consolesAt = (psn.map { it.lastPlayed } + xbox.map { it.lastPlayed } + steam.map { it.lastPlayed }).mapNotNull { dateTime(it, zone) }
        return GameRow(
            page = page,
            hours = GameHours.of(
                psn.sumOf { it.playSeconds },
                page.playedBefore,
                sessionMinutes,
                xboxMinutes = xbox.sumOf { it.minutesPlayed ?: 0L },
                steamMinutes = steam.sumOf { it.minutesPlayed }
            ),
            trophyPercent = psn.mapNotNull { it.progress }.maxOrNull(),
            achievementPercent = (xbox.mapNotNull { achievementPercent(it) } + steam.mapNotNull { percent(it.earned, it.total) }).maxOrNull(),
            lastPlayed = (consolesAt.map { it.toLocalDate() } + playedDays).maxOrNull(),
            art = if (art.ownFile != null && ownCoverStamp != 0L) art.copy(ownFileStamp = ownCoverStamp) else art,
            lastPlayedAt = (consolesAt + playedAt + playedDays.map { it.atStartOfDay() }).maxOrNull()
        )
    }

    /**
     * The titles no page claims, every platform, the latest played first: no link, or a link to a page
     * that isn't in [pagePaths] any more (the owner deleted it: no new page comes, the fold offers it
     * again). Each platform's hidden titles stay out; a PSN title needs play time, an Xbox one is
     * listed whatever its minutes (null hours while Xbox doesn't say), a Steam one never opened too, last
     * (15.1). Each carries its picture, and the page of [pages] it looks like ([GameNames.lookalike]).
     * None of a platform that left (15.1, PL).
     */
    fun unlinked(
        psn: PsnSnapshot?,
        xbox: XboxSnapshot?,
        links: GameLinks,
        pagePaths: Set<String>,
        zone: ZoneId,
        pages: List<GamePage> = emptyList(),
        steam: SteamSnapshot? = null
    ): List<UnlinkedTitle> {
        val lookalikes = Lookalikes(pages)
        val free = listed(psn, xbox, steam, links).filter {
            it.shown && links.consolePage(it.console, it.titleId) !in pagePaths && !links.isHidden(it.console, it.titleId)
        }
        return newestFirst(free, zone).map { it.copy(looksLike = lookalikes.of(it.name)) }
    }

    /**
     * The titles the owner hid (13.4: the Hidden folds, where Unhide brings one back), every platform,
     * the latest played first. Only the titles a snapshot holds: a hidden id without one has no name; none
     * of a platform that left (15.1, PL): hidden, they wait for it.
     */
    fun hidden(psn: PsnSnapshot?, xbox: XboxSnapshot?, links: GameLinks, zone: ZoneId, steam: SteamSnapshot? = null): List<UnlinkedTitle> =
        newestFirst(listed(psn, xbox, steam, links).filter { links.isHidden(it.console, it.titleId) }, zone)

    /** A title as its platform's last sync listed it. [shown]: not a PSN title without play time, which no list offers. */
    private class Listed(
        val console: GameConsole,
        val titleId: String,
        val name: String,
        val minutes: Double?,
        val lastPlayed: Instant?,
        val imageUrl: String?,
        val shown: Boolean = true
    )

    private fun listed(psn: PsnSnapshot?, xbox: XboxSnapshot?, steam: SteamSnapshot?, links: GameLinks): List<Listed> {
        val all = psn?.titles.orEmpty().map {
            Listed(GameConsole.PSN, it.titleId, it.name, (it.playSeconds / 60.0).takeIf { m -> m > 0 }, instant(it.lastPlayed), it.imageUrl, it.playSeconds > 0)
        } + xbox?.titles.orEmpty().map {
            Listed(GameConsole.XBOX, it.titleId, it.name, it.minutesPlayed?.toDouble(), instant(it.lastPlayed), it.imageUrl)
        } + steam?.titles.orEmpty().map {
            Listed(GameConsole.STEAM, it.titleId, it.name, it.minutesPlayed.toDouble().takeIf { m -> m > 0 }, it.lastPlayedAt, it.imageUrl)
        }
        return all.filter { links.leftOf(it.console) == null }.distinctBy { it.console to it.titleId }
    }

    /**
     * The hides still to read back (13.4): a pending title stays out of its fold until a load no
     * longer lists it there (hidden on disk, linked, or gone); then it is forgotten, so an Undo or an
     * Unhide brings it back with the next load.
     */
    fun stillPending(pending: Set<String>, unlinked: List<UnlinkedTitle>): Set<String> {
        if (pending.isEmpty()) return pending
        val listed = unlinked.mapTo(HashSet()) { it.foldKey }
        return pending.filterTo(LinkedHashSet()) { it in listed }
    }

    /**
     * [links] with [titleId]'s link of [console] put back to [previous] (none: no link), the Undo of
     * a link to [page]; unchanged when the title isn't linked to [page] any more (linked elsewhere
     * since: that change stays).
     */
    fun linkedBack(links: GameLinks, console: GameConsole, titleId: String, page: String, previous: String?): GameLinks =
        if (links.consolePage(console, titleId) != page) links else links.withLink(console, titleId, previous)

    /** Newest first; a title without a last played time goes last. */
    private fun newestFirst(titles: List<Listed>, zone: ZoneId): List<UnlinkedTitle> = titles.sortedByDescending { it.lastPlayed }.map { t ->
        UnlinkedTitle(
            titleId = t.titleId,
            name = t.name,
            hours = t.minutes?.let { it / 60.0 },
            lastPlayed = t.lastPlayed?.atZone(zone)?.toLocalDate(),
            console = t.console,
            art = GameArtRules.forTitle(t.name, t.imageUrl, t.console),
            neverPlayed = t.console == GameConsole.STEAM && t.minutes == null
        )
    }

    /**
     * [GameNames.lookalike], asked only of a title that looks like some page's name ([GameNames.looksAlike],
     * both ways and without platform marks since 14.1): the same test, with the pages' names read once
     * per build instead of once per title.
     */
    private class Lookalikes(private val pages: List<GamePage>) {
        private val names = pages.flatMap { page -> page.names.map(GameNames::platformFree) }.filter { it.isNotEmpty() }

        fun of(title: String): GamePage? {
            if (names.isEmpty()) return null
            val name = GameNames.platformFree(title)
            if (name.isEmpty()) return null
            val alike = names.any { it == name || it.startsWith("$name ") || name.startsWith("$it ") }
            return if (alike) GameNames.lookalike(title, pages) else null
        }
    }

    /** The earned share from the achievements file's total (kept in the snapshot), else titlehub's progress. */
    private fun achievementPercent(title: XboxTitleState): Int? {
        return percent(title.currentAchievements, title.totalAchievements) ?: title.progress
    }

    private fun percent(earned: Int?, total: Int?): Int? =
        if (earned != null && total != null && total > 0) (earned * 100 / total).coerceIn(0, 100) else null

    /** A page's title from its file name, once the page is gone (the session notification's way). */
    private fun fileTitle(path: String): String = path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')

    private fun instant(raw: String?): Instant? = raw?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private fun dateTime(raw: String?, zone: ZoneId): LocalDateTime? = instant(raw)?.atZone(zone)?.toLocalDateTime()
}

/**
 * The PlayStation, Xbox and Steam lines' words (13.4, pure: the audit's status-lines-mislead). A read-only
 * device says the console syncs on the phone, a running sync says so, a sync says its day with its
 * time, and only a connected console whose last sync failed shows in the error colour.
 */
internal object GamesLines {

    /** The tab's notice, and a refused link, hide or page while links.json can't be read (13.4). */
    const val LINKS_UNREADABLE = "links.json can't be read: fix it on the desktop. Linking and hiding wait until then."

    fun psn(line: PsnLine, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val status = line.status
        return when {
            line.readOnly -> "PlayStation syncs on your phone"
            !line.connected -> "Connect PlayStation to bring play time and trophies"
            line.syncing -> "PSN: syncing…"
            status == null -> "PSN connected · first sync tonight at 23:40"
            status.ok -> "PSN ✓ ${syncedLabel(status.atMillis, today, zone)}" + (line.expiresInDays?.let { " · token expires in ${days(it)}" } ?: "")
            status.kind == PsnException.Kind.LINKS_UNREADABLE -> "PSN: links.json can't be read: fix it on the desktop"
            status.kind == PsnException.Kind.TOKEN_EXPIRED || status.kind == PsnException.Kind.NPSSO_REJECTED -> "PSN paused: paste a new token"
            status.kind == PsnException.Kind.CLIENT_REJECTED -> "PSN paused: PlayStation refused this build's client"
            else -> "PSN: last sync failed (${status.message.ifBlank { "unknown error" }})"
        }
    }

    fun xbox(line: XboxLine, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val status = line.status
        return when {
            line.readOnly -> "Xbox syncs on your phone"
            !line.connected -> "Connect Xbox to bring play time and achievements"
            line.syncing -> "Xbox: syncing…"
            status == null -> "Xbox connected · first sync tonight at 23:40"
            status.ok -> "Xbox ✓ ${syncedLabel(status.atMillis, today, zone)}"
            status.kind == XboxException.Kind.LINKS_UNREADABLE -> "Xbox: links.json can't be read: fix it on the desktop"
            status.needsSignIn -> "Xbox paused: sign in again"
            status.kind == XboxException.Kind.CLIENT_REJECTED -> "Xbox paused: Microsoft refused this build's app"
            status.kind == XboxException.Kind.ACCOUNT_REFUSED -> "Xbox paused: ${status.message.ifBlank { "Microsoft refused the account" }}"
            else -> "Xbox: last sync failed (${status.message.ifBlank { "unknown error" }})"
        }
    }

    fun steam(line: SteamLine, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val status = line.status
        return when {
            line.readOnly -> "Steam syncs on your phone"
            !line.connected -> "Connect Steam to bring play time and achievements"
            line.syncing -> "Steam: syncing…"
            status == null -> "Steam connected · first sync tonight at 23:40"
            status.ok -> "Steam ✓ ${syncedLabel(status.atMillis, today, zone)}"
            status.kind == SteamException.Kind.LINKS_UNREADABLE -> "Steam: links.json can't be read: fix it on the desktop"
            status.kind == SteamException.Kind.KEY_REFUSED -> "Steam paused: paste a new key"
            status.kind == SteamException.Kind.PROFILE_HIDDEN -> "Steam paused: your profile hides its games"
            else -> "Steam: last sync failed (${status.message.ifBlank { "unknown error" }})"
        }
    }

    /** The error colour: a connected console whose last sync failed, never a status kept from before a disconnect, nor while a sync runs. */
    fun failed(line: PsnLine): Boolean = line.connected && !line.readOnly && !line.syncing && line.status?.ok == false

    fun failed(line: XboxLine): Boolean = line.connected && !line.readOnly && !line.syncing && line.status?.ok == false

    fun failed(line: SteamLine): Boolean = line.connected && !line.readOnly && !line.syncing && line.status?.ok == false

    private fun days(count: Long): String = if (count == 1L) "1 day" else "$count days"
}
