package cloud.wafflecommons.pixelbrainreader.ui.games

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.capture.PhotoReader
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementRecord
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.ChecklistItem
import cloud.wafflecommons.pixelbrainreader.data.games.ChecklistSection
import cloud.wafflecommons.pixelbrainreader.data.games.CoverEditResult
import cloud.wafflecommons.pixelbrainreader.data.games.GameArt
import cloud.wafflecommons.pixelbrainreader.data.games.GameArtRules
import cloud.wafflecommons.pixelbrainreader.data.games.GameChecklists
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameCovers
import cloud.wafflecommons.pixelbrainreader.data.games.GameDays
import cloud.wafflecommons.pixelbrainreader.data.games.GameDayLine
import cloud.wafflecommons.pixelbrainreader.data.games.GameGuidesView
import cloud.wafflecommons.pixelbrainreader.data.games.GameHistoryEntry
import cloud.wafflecommons.pixelbrainreader.data.games.GameHours
import cloud.wafflecommons.pixelbrainreader.data.games.GameMapEdits
import cloud.wafflecommons.pixelbrainreader.data.games.GameNightOutcome
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GamePages
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GuideCreateResult
import cloud.wafflecommons.pixelbrainreader.data.games.GuideKind
import cloud.wafflecommons.pixelbrainreader.data.games.MapEditResult
import cloud.wafflecommons.pixelbrainreader.data.games.NotAGameResult
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.TrophyRecord
import cloud.wafflecommons.pixelbrainreader.data.games.TrophySetFile
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.components.readOnlyNotice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** One trophy as the page lists it: [earnedOn] null while not earned. */
data class TrophyLine(val set: String, val trophy: TrophyRecord, val earnedOn: LocalDate?)

/**
 * One achievement as the page lists it (13.3, XB-E; 15.1: Steam's too): [earnedOn] null while not earned;
 * [setTitle] is its title's name, shown when the page holds more than one title (a 360 version
 * beside the One one).
 */
data class AchievementLine(val titleId: String, val setTitle: String, val record: AchievementRecord, val earnedOn: LocalDate?)

/** Under a card of trophies or achievements (pure): how many are earned, Xbox's [score], and that the rest is hidden while there is a rest. */
internal fun earnedLine(earned: Int, total: Int, score: String? = null): String =
    listOfNotNull("$earned of $total", score, if (earned < total) "the others stay hidden until you reveal them" else "all earned").joinToString(" · ")

/**
 * The page's achievements (pure): the earned ones first, by the day they were earned in [zone],
 * then the others; within each, by numeric id (Microsoft's ids are digits in practice), then id (Steam's
 * are names).
 * An earned date that doesn't read counts as not earned, like a trophy's.
 */
internal fun achievementLines(files: List<AchievementSetFile>, zone: ZoneId): List<AchievementLine> =
    files.flatMap { file ->
        file.achievements.map { record ->
            AchievementLine(
                titleId = file.titleId,
                setTitle = file.title,
                record = record,
                earnedOn = record.earnedAt?.let { runCatching { Instant.parse(it).atZone(zone).toLocalDate() }.getOrNull() }
            )
        }
    }.sortedWith(
        compareBy<AchievementLine>(
            { it.earnedOn == null },
            { it.earnedOn },
            { it.record.id.toIntOrNull() ?: Int.MAX_VALUE },
            { it.record.id }
        )
    )

/** One platform's achievements on the page, [achievementLines] of its titles: Xbox's, or (15.1) Steam's in a card of their own. */
data class AchievementList(val lines: List<AchievementLine> = emptyList()) {
    val earned: Int = lines.count { it.earnedOn != null }
    val gamerscore: Int = lines.sumOf { it.record.gamerscore }
    val gamerscoreEarned: Int = lines.filter { it.earnedOn != null }.sumOf { it.record.gamerscore }

    /** From more than one title (a 360 version beside the One one): each line then names its own. */
    val severalTitles: Boolean = lines.distinctBy { it.titleId }.size > 1
}

/** What a picture's save says when it didn't go through (13.4, P5). */
internal const val COVER_NOT_SAVED = "The picture couldn't be saved."

/**
 * What a cover edit says (13.4, P5), on the game's page and after a shared image: [done] once it
 * went through, [failed] when it didn't, the read-only notice on a read-only device.
 */
internal fun coverMessage(result: CoverEditResult, done: String, failed: String = COVER_NOT_SAVED): String = when (result) {
    CoverEditResult.SAVED -> done
    CoverEditResult.READ_ONLY -> readOnlyNotice()
    CoverEditResult.GONE -> "This game's page is gone."
    CoverEditResult.NOTHING_TO_REMOVE -> "This game has no picture of its own."
    CoverEditResult.FAILED -> failed
}

data class GamePageUiState(
    val loading: Boolean = true,
    val page: GamePage? = null,
    val hours: Double? = null,
    val trophiesEarned: Int = 0,
    val trophiesTotal: Int = 0,
    val trophies: List<TrophyLine> = emptyList(),
    /** 13.3: the Xbox titles' achievements, earned first (XB2: beside the trophies). */
    val achievements: AchievementList = AchievementList(),
    /** 15.1: the Steam games', the same way. */
    val steamAchievements: AchievementList = AchievementList(),
    /** A console measured the game (XB3): the typed play time no longer counts. */
    val measured: Boolean = false,
    /** `game_maps` entries the app can't open, kept in the note as typed (13.3, ME1). */
    val unreadableMaps: Int = 0,
    val checklists: List<ChecklistSection> = emptyList(),
    /** The page's own text, without its checklists and 🏆 section (shown as cards). */
    val prose: String = "",
    /** The game's picture (13.4, P3): the owner's, else PlayStation's, else Xbox's, else Steam's, else its initials. */
    val art: GameArt? = null,
    /** `game_cover` names the app's own file beside the page (13.4, P5): it can be removed here. */
    val hasOwnPicture: Boolean = false,
    /** The console titles linked to the page (14.1, Q90): with one, the page offers "Not a game". */
    val consoleTitles: Int = 0,
    /** A picture is being read or saved: its buttons wait. */
    val coverBusy: Boolean = false,
    /** A line per day played, newest first. */
    val days: List<Pair<LocalDate, GameDayLine>> = emptyList(),
    /** Each session of the last year, newest first: the manual ones can be fixed (13.1). */
    val sessions: List<GameSessionRecord> = emptyList(),
    val history: List<GameHistoryEntry> = emptyList(),
    /** The folder's other notes: its builds, bosses, quests and guides are in [guides] (13.6, GV1). */
    val folderNotes: List<String> = emptyList(),
    /** The folder's builds, bosses, quests and guides, the pinned build marked (13.6, GV1). */
    val guides: GameGuidesView = GameGuidesView.EMPTY,
    val running: RunningGame? = null,
    val askProject: String? = null,
    val readOnly: Boolean = VaultWriteGate.readOnly,
    val askAccess: Boolean = false,
    /**
     * The day the page's labels count from (13.4, the audit's day-labels-stale-overnight): AppClock's,
     * in the state so a page left open overnight says "yesterday" once the day turns.
     */
    val today: LocalDate,
    /** The Personal mode as the owner named it in Modes settings (13.4): the Game night dialog says it. */
    val personalLabel: String = ModeAppearance().label(ContextMode.PERSONAL)
)

/** A game's page (RFC-009 §4.2): route `game?page=<path>`. */
@HiltViewModel
class GamePageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val games: GamesRepository,
    private val controller: GameSessionController,
    private val clock: AppClock,
    private val pictures: GamePictureSource,
    private val photoReader: PhotoReader,
    private val modesRepository: ModesRepository
) : ViewModel() {

    private val path: String = savedStateHandle.get<String>("page").orEmpty()

    /** The earlier Timeline lines naming this game: read once (game writes don't change them). */
    private var history: List<GameHistoryEntry>? = null

    /** The heart's last tap (13.5, FV3; on Main): [withHeartTap] shows it over a load older than its save. */
    private var heartTap: HeartTap? = null

    private class HeartTap(val favorite: Boolean) {
        /** The games tick the save reached; null while the write runs. */
        var savedAt: Int? = null
    }

    private val _state = MutableStateFlow(
        GamePageUiState(today = clock.today.value, personalLabel = personalLabelOf(modesRepository))
    )
    val state: StateFlow<GamePageUiState> = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)

    /** What each map or picture edit did (13.3, ME1; 13.4, P5), for the page's snackbar. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val _closed = Channel<Unit>(Channel.CONFLATED)

    /** The page is gone after "Not a game" (14.1, Q90): the screen leaves it. */
    val closed: Flow<Unit> = _closed.receiveAsFlow()

    /** The "Not a game" running, if any: one at a time (14.1 review). */
    private var notAGameRun: Job? = null

    /**
     * "Not a game" (14.1, the owner's Q90): the console titles hidden, the page deleted, the screen
     * left. A second confirmation while the first still waits for the git lock does nothing (14.1
     * review: it closed the screen twice and popped the page under it).
     */
    fun notAGame() {
        if (VaultWriteGate.refuses()) return
        if (notAGameRun?.isActive == true) return
        notAGameRun = viewModelScope.launch {
            val result = try {
                games.notAGame(path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NotAGameResult.FAILED
            }
            when (result) {
                NotAGameResult.DONE, NotAGameResult.GONE -> _closed.send(Unit)
                NotAGameResult.LINKS_UNREADABLE -> _messages.send("Not deleted: the games' links file can't be read")
                NotAGameResult.FAILED -> _messages.send("Couldn't delete the page")
                NotAGameResult.READ_ONLY -> Unit
            }
        }
    }

    private val _opened = Channel<String>(Channel.BUFFERED)

    /** A note to open in the reader: one just written from a template (13.6, GV2). */
    val opened: Flow<String> = _opened.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(games.changes, controller.running, clock.today) { tick, running, today -> Triple(tick, running, today) }
                .collect { (tick, running, today) -> load(tick, running, today) }
        }
        // The mode's name, as the owner renames it.
        viewModelScope.launch {
            modesRepository.visibility.map { it.appearance.label(ContextMode.PERSONAL) }.distinctUntilChanged()
                .collect { label -> _state.update { it.copy(personalLabel = label) } }
        }
    }

    /**
     * [page] with the heart's last tap while this load ([tick]) may have read the page before that
     * tap's save: the write still runs, or the save reached a later tick. Else the page's own heart.
     */
    private fun withHeartTap(page: GamePage, tick: Int): GamePage {
        val tap = heartTap ?: return page
        val savedAt = tap.savedAt
        return if (savedAt == null || tick < savedAt) page.copy(favorite = tap.favorite) else page
    }

    private suspend fun load(tick: Int, running: RunningGame?, today: LocalDate) {
        // The labels follow the day even when the read below fails.
        _state.update { it.copy(today = today) }
        try {
            val content = games.pageContent(path)
            val page = content?.let { GamePages.parse(path, it) }
            if (page == null) {
                _state.update { it.copy(loading = false, page = null, art = null, hasOwnPicture = false) }
                return
            }
            val pages = games.pages()
            val links = games.links()
            // The platforms' titles linked to this page (13.3: Xbox's, 15.1: Steam's), each platform read when it has one.
            val xboxIds = links.consoleTitles(GameConsole.XBOX, path)
            val steamIds = links.consoleTitles(GameConsole.STEAM, path)
            val titles = GameArtRules.titlesOf(
                page, links, games.snapshot(),
                xbox = if (xboxIds.isEmpty()) null else games.xboxSnapshot(),
                steam = if (steamIds.isEmpty()) null else games.steamSnapshot()
            )
            // 13.4: every trophy list of each title (a collection carries one per game), not its first.
            val sets: List<TrophySetFile> = titles.psn.flatMap { it.allTrophySets }.distinct().mapNotNull { games.trophySet(it) }
            val zone = ZoneId.systemDefault()
            val trophies = sets.flatMap { set ->
                set.trophies.map { t ->
                    TrophyLine(set.set, t, t.earnedAt?.let { runCatching { Instant.parse(it).atZone(zone).toLocalDate() }.getOrNull() })
                }
            }.sortedWith(compareBy<TrophyLine>({ it.earnedOn == null }, { it.earnedOn }, { it.trophy.id }))
            // Their achievements, read by the linked ids as the syncs' sections of the note are.
            val achievements = AchievementList(achievementLines(xboxIds.mapNotNull { games.achievementSet(GameConsole.XBOX, it) }, zone))
            val steamAchievements = AchievementList(achievementLines(steamIds.mapNotNull { games.achievementSet(GameConsole.STEAM, it) }, zone))
            val resolve = games.resolver(pages, links)
            // 13.4: the typed hours count every month on disk (the last year's alone made them shrink day
            // after day, and an older forgotten session never counted); the list keeps the last year.
            val mine = games.allSessions().filter { resolve(it)?.path == path }
            val year = today.minusDays(DAYS).toString()..today.toString()
            val sessions = mine.filter { it.date in year }
            val days = sessions.map { it.date }.distinct().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
                .flatMap { day -> GameDays.perGame(day, sessions, resolve).map { line -> day to line } }
                .sortedByDescending { it.first }
            // The measured play time (XB3).
            val psnSeconds = titles.psn.sumOf { it.playSeconds }
            val xboxMinutes = titles.xbox.sumOf { it.minutesPlayed ?: 0L }
            val steamMinutes = titles.steam.sumOf { it.minutesPlayed }
            val manualMinutes = GameDays.totals(mine, resolve)[path] ?: 0
            // The picture is decoration: its own read, never an error (the initials then).
            val art = pictures.artFor(page)
            val guides = games.guides(page)
            _state.update {
                it.copy(
                    loading = false,
                    // 13.5: the last tap over a page read before its save (a tap during the reads below re-runs this update).
                    page = withHeartTap(page, tick),
                    hours = GameHours.of(psnSeconds, page.playedBefore, manualMinutes, xboxMinutes = xboxMinutes, steamMinutes = steamMinutes),
                    trophiesEarned = trophies.count { t -> t.earnedOn != null },
                    trophiesTotal = trophies.size,
                    trophies = trophies,
                    achievements = achievements,
                    steamAchievements = steamAchievements,
                    measured = psnSeconds > 0 || xboxMinutes > 0 || steamMinutes > 0,
                    unreadableMaps = GameMapEdits.unreadable(content),
                    checklists = GameChecklists.sections(content),
                    prose = GamePages.prose(content),
                    art = art,
                    hasOwnPicture = page.cover?.let { cover -> GameCovers.namesOwnFile(page, cover) } == true,
                    consoleTitles = GameConsole.entries.sumOf { links.consoleTitles(it, path).size },
                    days = days,
                    sessions = sessions.sortedWith(compareByDescending<GameSessionRecord> { s -> s.date }.thenByDescending { s -> s.start ?: "" }),
                    history = history ?: games.history(listOf(page)).also { history = it },
                    folderNotes = guides.otherNotes,
                    guides = guides,
                    running = running,
                    askProject = games.config().askProject,
                    readOnly = VaultWriteGate.readOnly,
                    today = today
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false) }
        }
    }

    fun setState(state: GameState) {
        viewModelScope.launch { games.setState(path, state, clock.today.value) }
    }

    /** The template form's fields for a new note of [kind] (13.6, GV2). */
    suspend fun guideFormFields(kind: GuideKind): List<String> = games.guideFormFields(kind)

    /**
     * Pins the build at [buildPath] on the page, or unpins it when null (13.6, GV1): `game_build` only,
     * read from disk at write time. A session of this game running shows the change on its
     * notification at once. Nothing on a read-only device, which draws no pin button.
     */
    fun setBuild(buildPath: String?) {
        if (VaultWriteGate.readOnly) return
        viewModelScope.launch {
            val saved = try {
                games.setBuild(path, buildPath, clock.today.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!saved) {
                _messages.send("Couldn't save the pinned build")
                return@launch
            }
            if (_state.value.running?.page == path) {
                try {
                    controller.restore()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The notification shows the pin at its next update.
                }
            }
        }
    }

    /**
     * Writes a new note of [kind] named [name] beside the page, through its template's form
     * [values] (13.6, GV2), then opens it. A refusal on a read-only device says so through the
     * gate's own notice.
     */
    fun createGuide(kind: GuideKind, name: String, values: Map<String, String>) {
        val page = _state.value.page ?: return
        viewModelScope.launch {
            val result = try {
                games.createGuide(page, kind, name, values, clock.today.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GuideCreateResult.Failed
            }
            when (result) {
                is GuideCreateResult.Created -> _opened.send(result.path)
                GuideCreateResult.NoName -> _messages.send("Type a name first")
                GuideCreateResult.NoFolder -> _messages.send("This game's page has no folder of its own")
                GuideCreateResult.Failed -> _messages.send("Couldn't write the note")
                GuideCreateResult.Refused -> Unit
            }
        }
    }

    /**
     * The top bar's heart (13.5, FV3): [favorite] shown at once, then written to the page (disk
     * first, `game_favorite` only); a reload that read the page before the save keeps it; a refused
     * write puts the heart back and says so. Nothing on a read-only device, where the heart is shown
     * but disabled (default 4).
     */
    fun setFavorite(favorite: Boolean) {
        if (VaultWriteGate.refuses()) return
        val tap = HeartTap(favorite).also { heartTap = it }
        _state.update { it.copy(page = it.page?.copy(favorite = favorite)) }
        viewModelScope.launch {
            val saved = try {
                games.setFavorite(path, favorite, clock.today.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (saved) {
                // Loads from this tick on read this save, or a newer page.
                tap.savedAt = games.changes.value
            } else {
                // A later tap since keeps its own heart.
                if (heartTap === tap) {
                    heartTap = null
                    _state.update { s -> s.copy(page = s.page?.copy(favorite = !favorite)) }
                }
                _messages.send("Couldn't save the favorite")
            }
        }
    }

    /**
     * Ticks or unticks [item]'s own line (13.4, the audit's checklist-duplicate-line-tick): the line
     * at its index, read from disk, and only while it is still the one shown, so the same text under
     * another heading is never the one ticked; a page changed meanwhile is left as it is.
     */
    fun toggle(item: ChecklistItem) {
        viewModelScope.launch { games.editPage(path) { content -> GameChecklists.toggle(content, item.index, item.line) ?: content } }
    }

    // --- The owner's picture (13.4, P5): the page's own file, named in its frontmatter ----------

    /** [uri]'s image (the photo picker's) as this game's picture: re-encoded on the phone, kept beside the page. */
    fun setCover(uri: Uri) {
        if (_state.value.coverBusy) return
        _state.update { it.copy(coverBusy = true) }
        viewModelScope.launch {
            val message = try {
                val jpeg = photoReader.prepareCover(uri)
                coverMessage(games.setCover(path, jpeg, clock.today.value), done = "Picture saved")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                "That image can't be read"
            } catch (e: Exception) {
                COVER_NOT_SAVED
            } finally {
                _state.update { it.copy(coverBusy = false) }
            }
            _messages.send(message)
        }
    }

    /** The game's own picture taken away: the console's shows again, or the initials. */
    fun removeCover() {
        if (_state.value.coverBusy) return
        _state.update { it.copy(coverBusy = true) }
        viewModelScope.launch {
            val message = try {
                coverMessage(games.removeCover(path, clock.today.value), done = "Picture removed", failed = COVER_NOT_REMOVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                COVER_NOT_REMOVED
            } finally {
                _state.update { it.copy(coverBusy = false) }
            }
            _messages.send(message)
        }
    }

    // --- Maps (13.3, ME1): each edit reads the page from disk and names the map by its address ---

    fun addMap(url: String, label: String?) =
        editMaps(saved = "Map added") { games.addMap(path, url, label, clock.today.value) }

    /** The map at [oldUrl] given the address [url] and the label [label], in its place. */
    fun changeMap(oldUrl: String, url: String, label: String?) =
        editMaps(saved = "Map saved") { games.changeMap(path, oldUrl, url, label, clock.today.value) }

    fun removeMap(url: String) =
        editMaps(saved = "Map removed") { games.removeMap(path, url, clock.today.value) }

    /** [url]'s map moved first: the game's main map. */
    fun makeMainMap(url: String) =
        editMaps(saved = "Main map set") { games.makeMainMap(path, url, clock.today.value) }

    /** Runs one map edit and says how it went; a saved edit reloads the page through [GamesRepository.changes]. */
    private fun editMaps(saved: String, edit: suspend () -> MapEditResult) {
        viewModelScope.launch {
            val result = try {
                edit()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MapEditResult.FAILED
            }
            _messages.send(result.message(saved))
        }
    }

    /** Starts a session, [minutesAgo] earlier when the owner was already playing (13.1). */
    fun start(minutesAgo: Int = 0) {
        val page = _state.value.page ?: return
        viewModelScope.launch {
            val outcome = controller.start(page, startedMinutesAgo = minutesAgo)
            if (outcome == GameNightOutcome.NEEDS_ACCESS) {
                _state.update { it.copy(askAccess = true) }
            } else if (outcome == null && !VaultWriteGate.readOnly && controller.current()?.page != page.path) {
                // 13.4 review: the game being played couldn't be saved, so it keeps running and this one doesn't start.
                _messages.send("The game being played couldn't be saved, so it keeps running")
            }
        }
    }

    /** A session the owner forgot to start (13.1). */
    fun addSession(date: LocalDate, start: LocalTime, minutes: Int) {
        val page = _state.value.page ?: return
        viewModelScope.launch { controller.addPastSession(page, date, start, minutes) }
    }

    fun editSession(record: GameSessionRecord, start: LocalTime, minutes: Int) {
        viewModelScope.launch { controller.editSession(record, start, minutes) }
    }

    fun deleteSession(record: GameSessionRecord) {
        viewModelScope.launch { controller.deleteSession(record) }
    }

    /** The play time typed from the console, in hours; blank clears it (13.1). */
    fun setPlayedBefore(text: String) {
        val hours = if (text.isBlank()) null else GamePages.hours(text) ?: return
        viewModelScope.launch { games.setPlayedBefore(path, hours, clock.today.value) }
    }

    fun stop() {
        viewModelScope.launch { controller.stop() }
    }

    fun dismissAccess() = _state.update { it.copy(askAccess = false) }

    private companion object {
        const val DAYS = 365L
        const val COVER_NOT_REMOVED = "The picture couldn't be removed."

        fun personalLabelOf(modes: ModesRepository): String = modes.visibility.value.appearance.label(ContextMode.PERSONAL)
    }
}
