package cloud.wafflecommons.pixelbrainreader.ui.daily

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.health.DailyHealthMetrics
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.GratitudeEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ScratchNoteEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMarks
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyMoodData
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.ScratchRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.TaskRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherData
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.utils.MarkdownCommandParser
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.ui.components.SaveState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

const val DEFAULT_MANTRA = "Stay safe my friend, and don't you dare go hollow!"

/** Placeholder while the first weather reading loads (the card spins on "--°C"). */
val WEATHER_LOADING = WeatherData(emoji = "⌛", temperature = "--°C", location = "Loading...", description = "Loading", code = -1)

/** Shown when no reading could be fetched and none is cached (code -2 → the card's "unavailable" state). */
val WEATHER_UNAVAILABLE = WeatherData(
    emoji = "⚠️",
    temperature = "—",
    location = "Location or network unavailable",
    description = "Unavailable",
    code = -2
)

data class DailyNoteState(
    val date: LocalDate = LocalDate.now(),
    val moodData: DailyMoodData? = null,
    val healthMetrics: DailyHealthMetrics? = null,
    val mantra: String = DEFAULT_MANTRA,
    val timelineEvents: List<TimelineEntryEntity> = emptyList(),
    val dailyTasks: List<DailyTaskEntity> = emptyList(),
    val weather: WeatherData = WEATHER_LOADING,
    val isLoading: Boolean = true,
    val scratchNotes: List<ScratchNoteEntity> = emptyList(),
    val userMessage: String? = null,
    val moodTrend: List<DailyMoodPoint> = emptyList()
)

data class DailyMoodPoint(
    val date: LocalDate,
    val score: Float,
    val emoji: String,
    val avgBpm: Int = 0
)

@HiltViewModel
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class DailyNoteViewModel @Inject constructor(
    private val moodRepository: MoodRepository,
    private val fileRepository: FileRepository,
    private val weatherRepository: WeatherRepository,
    private val dashboardRepository: DailyDashboardRepository,
    private val scratchRepository: ScratchRepository,
    private val dailyNoteRepository: DailyNoteRepository,
    private val taskRepository: TaskRepository,
    private val syncOrchestrator: SyncOrchestrator,
    private val healthMetricsRepository: HealthMetricsRepository,
    private val memoryEchoRepository: cloud.wafflecommons.pixelbrainreader.data.repository.MemoryEchoRepository,
    private val voiceCompiler: cloud.wafflecommons.pixelbrainreader.data.ai.VoiceCompiler,
    private val captureRepository: cloud.wafflecommons.pixelbrainreader.data.repository.CaptureRepository,
    private val gamificationPreferences: GamificationPreferences,
    private val placeRecorder: cloud.wafflecommons.pixelbrainreader.data.places.PlaceRecorder,
    appClock: AppClock,
    @param:ApplicationScope private val appScope: CoroutineScope
) : ViewModel() {

    /** A not-yet-persisted Second Brain edit, bound to the day it was typed on. */
    private data class PendingEdit(val date: LocalDate, val content: String)

    /** One weather (re)load. [id] makes every request distinct; [force] bypasses the reading cache. */
    private data class WeatherRequest(val force: Boolean, val id: Long)

    /**
     * Tracks `/event` command lines already dispatched, keyed by date, to keep the debouncer's
     * auto-scan idempotent: re-saving a note that still contains a previously-processed command
     * must not create a duplicate. Days left behind keep their entry, so a save of the previous day
     * that lands after midnight doesn't dispatch its commands again. Only touched on the main thread.
     */
    private val processedEventCommands = mutableMapOf<LocalDate, MutableSet<String>>()

    // The board always shows the real current day: the Daily screen has no date picker and this
    // ViewModel lives as long as the activity (days, on a device that rarely kills the app).
    private val _selectedDate = MutableStateFlow(appClock.today.value)
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    private val _isLoading = MutableStateFlow(false)
    private val _weatherRequests = MutableStateFlow(WeatherRequest(force = false, id = 0))

    /** Last forced weather request already served — a re-subscription must not force the network again. */
    private var servedForcedWeatherRequest = -1L

    private val _saveState = MutableStateFlow(SaveState.IDLE)
    val saveState: StateFlow<SaveState> = _saveState.asStateFlow()
    private var savedBadgeJob: Job? = null

    /**
     * Second Brain text, held as Compose snapshot state and updated synchronously on every
     * keystroke. It used to round-trip through a 14-way `combine` StateFlow, whose asynchronous
     * echo could lag a keystroke behind and make the text field drop characters or jump the caret.
     */
    var ideasText by mutableStateOf("")
        private set
    var notesText by mutableStateOf("")
        private set

    // Unsaved edits. Non-null only until persisted: while set, they shield the text field from
    // stored values; once saved they are cleared, so later changes from elsewhere show up again.
    private val _ideasEdits = MutableStateFlow<PendingEdit?>(null)
    private val _notesEdits = MutableStateFlow<PendingEdit?>(null)

    // Global Sync State for PullToRefresh
    val isSyncing: StateFlow<SyncState> = syncOrchestrator.syncState

    /** The read-only tripwire: what this device's copy holds that GitHub doesn't (empty when healthy). */
    val readOnlyDrift: StateFlow<List<String>> = syncOrchestrator.readOnlyDrift

    /** Makes a read-only device's copy GitHub's again, after the tripwire fired. */
    fun resetToGitHub() {
        viewModelScope.launch {
            val result = syncOrchestrator.resetToGitHub()
            _userMessage.value = if (result.isSuccess) "This device's copy is GitHub's again"
            else "Couldn't reset to GitHub: ${result.exceptionOrNull()?.message}"
        }
    }

    // RFC-009: Gratitude Express Flow
    val gratitudes: StateFlow<List<GratitudeEntity>> = _selectedDate.flatMapLatest { date ->
        dailyNoteRepository.getGratitudesStream(date)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _currentDayMood: Flow<DailyMoodData?> = _selectedDate
        .flatMapLatest { date -> moodRepository.getDailyMood(date) }

    // Health metrics are one-shot vault reads: re-read whenever they are rewritten (foreground
    // refresh, sync) instead of on every sync-state tick.
    private val _healthMetrics: Flow<DailyHealthMetrics?> =
        combine(_selectedDate, healthMetricsRepository.changes) { date, _ -> date }
            .flatMapLatest { date -> healthMetricsRepository.getMetricsFlow(date) }

    private val _moodTrend: Flow<List<DailyMoodPoint>> =
        combine(_selectedDate, healthMetricsRepository.changes) { date, _ -> date }
            .flatMapLatest { date ->
                combine(
                    moodRepository.getMoodsBetween(date.minusDays(6), date),
                    healthMetricsRepository.getMetricsHistoryFlow(date, 7),
                    gamificationPreferences.moodEmojiSetFlow
                ) { moods, metrics, emojiSet -> buildMoodTrend(date, moods, metrics, emojiSet) }
            }

    private val _weather: StateFlow<WeatherData> =
        combine(_selectedDate, _weatherRequests) { date, request -> date to request }
            .flatMapLatest { (date, request) ->
                val force = request.force && request.id != servedForcedWeatherRequest
                if (force) servedForcedWeatherRequest = request.id
                // The refresh drives the loading/unavailable states, but a reading saved meanwhile — by
                // this refresh or by another caller (the board burn, the briefing) — shows as soon as it
                // exists. On the emulator a reading saved by another caller stayed hidden behind
                // "Weather unavailable".
                combine(weatherUpdates(date, force), weatherRepository.readingsFor(date)) { status, saved ->
                    newestWeather(status, saved)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WEATHER_LOADING)

    /** A saved reading beats a placeholder (loading/unavailable, code < 0) and an older reading. */
    private fun newestWeather(status: WeatherData, saved: WeatherData?): WeatherData = when {
        saved == null -> status
        status.code < 0 -> saved
        saved.fetchedAt > status.fetchedAt -> saved
        else -> status
    }

    private data class Board(
        val dashboard: DailyDashboardEntity?,
        val timeline: List<TimelineEntryEntity>,
        val tasks: List<DailyTaskEntity>,
        val scraps: List<ScratchNoteEntity>
    )

    private data class Vitals(
        val mood: DailyMoodData?,
        val health: DailyHealthMetrics?,
        val trend: List<DailyMoodPoint>,
        val weather: WeatherData
    )

    private val _board: Flow<Board> = combine(
        _selectedDate.flatMapLatest { dashboardRepository.getDashboard(it) },
        _selectedDate.flatMapLatest { dashboardRepository.getLiveTimeline(it) },
        _selectedDate.flatMapLatest { dashboardRepository.getLiveTasks(it) },
        scratchRepository.getActiveScraps()
    ) { dashboard, timeline, tasks, scraps -> Board(dashboard, timeline, tasks, scraps) }

    private val _vitals: Flow<Vitals> = combine(_currentDayMood, _healthMetrics, _moodTrend, _weather) { mood, health, trend, weather ->
        Vitals(mood, health, trend, weather)
    }

    // --- The Unified Reactive State ---
    val uiState: StateFlow<DailyNoteState> = combine(
        _selectedDate, _board, _vitals, _isLoading, _userMessage
    ) { date, board, vitals, isLoading, userMessage ->
        DailyNoteState(
            date = date,
            moodData = vitals.mood,
            healthMetrics = vitals.health,
            moodTrend = vitals.trend,
            mantra = board.dashboard?.dailyMantra?.takeIf { it.isNotBlank() } ?: DEFAULT_MANTRA,
            timelineEvents = board.timeline,
            dailyTasks = board.tasks,
            scratchNotes = board.scraps,
            weather = vitals.weather,
            isLoading = isLoading,
            userMessage = userMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DailyNoteState(date = appClock.today.value))

    // Spaced repetition echoes of decaying architectural and project notes
    private val _memoryEchoes = MutableStateFlow<List<cloud.wafflecommons.pixelbrainreader.data.model.MemoryEcho>>(emptyList())
    val memoryEchoes: StateFlow<List<cloud.wafflecommons.pixelbrainreader.data.model.MemoryEcho>> = _memoryEchoes.asStateFlow()

    init {
        loadDailyNote(_selectedDate.value)
        setupSecondBrain()
        refreshMemoryEchoes()
        // Follow the real day (midnight, clock/timezone changes, app returning after midnight).
        appClock.today
            .onEach { today ->
                if (today != _selectedDate.value) {
                    loadDailyNote(today)
                    refreshMemoryEchoes()
                }
            }
            .launchIn(viewModelScope)
        // Re-check the weather and memory echoes whenever the app returns to the foreground.
        appClock.foregroundEvents
            .onEach {
                refreshWeather()
                refreshMemoryEchoes()
            }
            .launchIn(viewModelScope)
    }

    fun refreshMemoryEchoes() {
        viewModelScope.launch {
            // Echoes are a nice-to-have: whatever goes wrong computing them (git history, the
            // index…) must never take the Daily screen down with it.
            try {
                _memoryEchoes.value = memoryEchoRepository.getEchoesForToday()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("DailyNoteViewModel", "Memory echoes unavailable: ${e.message}")
            }
        }
    }

    fun markEchoReviewed(path: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch {
            memoryEchoRepository.markEchoReviewed(path)
            _memoryEchoes.value = _memoryEchoes.value.filter { it.path != path }
        }
    }

    /** Your answer on a spaced echo moves its next return (K6). */
    fun answerEcho(path: String, answer: cloud.wafflecommons.pixelbrainreader.data.repository.SpacedReview.Answer) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch {
            memoryEchoRepository.answerSpaced(path, answer)
            _memoryEchoes.value = _memoryEchoes.value.filter { it.path != path }
        }
    }

    /** The folders the review picker offers, and the ones picked (K6). */
    suspend fun echoFolderChoices(): Pair<List<String>, Set<String>> =
        memoryEchoRepository.folderChoices() to memoryEchoRepository.reviewFolders()

    fun setEchoFolders(folders: Set<String>) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch {
            memoryEchoRepository.setReviewFolders(folders)
            refreshMemoryEchoes()
        }
    }

    /**
     * Re-requests the weather. A plain refresh reuses a recent cached reading (quick app switches
     * cost nothing); [force] always hits the network (pull-to-refresh, permission just granted).
     */
    fun refreshWeather(force: Boolean = false) {
        _weatherRequests.update { WeatherRequest(force = force, id = it.id + 1) }
    }

    /**
     * Pull-to-refresh: a full Git→Health→Git sync cycle. User-initiated, so it bypasses the cooldown
     * and runs in the application scope (it survives leaving the screen).
     */
    fun triggerSync() {
        syncOrchestrator.requestSync(force = true)
        refreshWeather(force = true)
        refreshMemoryEchoes()
    }

    private fun loadDailyNote(date: LocalDate) {
        if (date != _selectedDate.value) {
            // Save the day being left right away: an edit typed on the new day within the typing
            // debounce would otherwise replace its pending edit before it was written.
            _ideasEdits.value?.let { edit -> viewModelScope.launch { persistSecondBrain(edit, "IDEAS", _ideasEdits) } }
            _notesEdits.value?.let { edit -> viewModelScope.launch { persistSecondBrain(edit, "NOTES", _notesEdits) } }
            ideasText = ""
            notesText = ""
        }
        _selectedDate.value = date
        viewModelScope.launch {
            _isLoading.value = true
            try {
                // Ensure Buffer is Ready (Ingest if needed)
                if (!dashboardRepository.hasBuffer(date)) {
                    ingestFromFile(date)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load the board of $date", e)
            } finally {
                _isLoading.value = false
            }
        }
    }

    private suspend fun ingestFromFile(date: LocalDate) {
        val path = "10_Journal/${date.format(DateTimeFormatter.ISO_DATE)}.md"
        val content = fileRepository.readFile(path)
        dashboardRepository.ingest(date, content ?: "")
    }

    private fun weatherUpdates(date: LocalDate, force: Boolean): Flow<WeatherData> = flow {
        // 1. The last good reading, immediately — no spinner on resume or cold start.
        val cached = weatherRepository.getCachedWeather(date)
        // Something to show right away — which also lets a reading saved elsewhere replace it while
        // this refresh is still running.
        emit(cached ?: WEATHER_LOADING)
        // 2. Refresh, retrying: right after the app resumes the network often isn't ready yet.
        repeat(WEATHER_MAX_ATTEMPTS) { attempt ->
            val fresh = try {
                weatherRepository.getWeather(date, forceRefresh = force && attempt == 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Weather fetch failed for $date", e)
                null
            }
            if (fresh != null) {
                emit(fresh)
                return@flow
            }
            if (attempt == 0 && cached == null) emit(WEATHER_UNAVAILABLE)
            if (attempt < WEATHER_MAX_ATTEMPTS - 1) delay(WEATHER_RETRY_DELAY_MS * (attempt + 1))
        }
    }

    // --- Interactive Actions ---

    fun addTimelineEntry(content: String, time: LocalTime) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        viewModelScope.launch { dashboardRepository.addTimelineEntry(_selectedDate.value, content, time) }
    }

    /** 15.0's EC: writing on today's page may record where the owner is (PlaceRecorder's rules decide). */
    private fun wroteOnDaily() = placeRecorder.onDailyWrite(_selectedDate.value)

    /** 15.0's EC: the page's places, in the order first seen (the board's column). */
    val places: StateFlow<List<String>> = _selectedDate
        .flatMapLatest { date -> dashboardRepository.getDashboard(date) }
        .map { cloud.wafflecommons.pixelbrainreader.data.places.DayPlaces.of(it?.places.orEmpty()) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 15.0's EC: a wrong place taken out of the day (a long-press on the header, after a confirmation). */
    fun removePlace(name: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        val date = _selectedDate.value
        viewModelScope.launch {
            if (placeRecorder.removeFromDay(date, name)) _userMessage.value = "Removed from today's places"
        }
    }

    fun updateTimelineEntry(entry: TimelineEntryEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch { dashboardRepository.updateTimelineEntry(entry) }
    }

    fun addTask(label: String, targetDate: LocalDate? = null, scheduledTime: LocalTime? = null) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        viewModelScope.launch {
            taskRepository.addTask(label, targetDate ?: _selectedDate.value, scheduledTime)
        }
    }

    fun updateTask(task: DailyTaskEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch { dashboardRepository.updateTask(task) }
    }

    fun toggleTask(taskId: String, isDone: Boolean) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch { taskRepository.toggleTask(taskId, isDone) }
    }

    fun deleteTask(task: DailyTaskEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch {
            dashboardRepository.deleteTask(task.id)
            _userMessage.value = "Task removed"
        }
    }

    fun addGratitude(text: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        viewModelScope.launch { dailyNoteRepository.addGratitude(_selectedDate.value, text) }
    }

    fun saveScrap(content: String, color: Int = 0xFF000000.toInt()) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        viewModelScope.launch { scratchRepository.saveScrap(content, color) }
    }

    /** Appends one line to the day's Ideas (Second Brain), saved like a typed edit. */
    fun addIdea(text: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        val date = _selectedDate.value
        val newIdeas = if (ideasText.isBlank()) "- $text" else "${ideasText.trimEnd()}\n- $text"
        ideasText = newIdeas
        val edit = PendingEdit(date, newIdeas)
        _ideasEdits.value = edit
        viewModelScope.launch { persistSecondBrain(edit, "IDEAS", _ideasEdits) }
    }

    /**
     * The Daily "Add…" box: one line, filed where [CaptureRouter] (or the user's correction) says.
     * A moment without a written time is stamped now.
     */
    fun capture(guess: cloud.wafflecommons.pixelbrainreader.data.capture.CaptureGuess) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        val text = guess.text.trim()
        if (text.isEmpty()) return
        when (guess.kind) {
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.TASK -> addTask(text, scheduledTime = guess.time)
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.MOMENT ->
                addTimelineEntry(text, guess.time ?: LocalTime.now().withSecond(0).withNano(0))
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.GRATITUDE -> addGratitude(text)
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.IDEA -> addIdea(text)
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.SCRAP -> saveScrap(text)
        }
        _userMessage.value = when (guess.kind) {
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.TASK -> "Added to today's tasks"
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.MOMENT -> "Added to the timeline"
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.GRATITUDE -> "Added to gratitude"
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.IDEA -> "Added to ideas"
            cloud.wafflecommons.pixelbrainreader.data.capture.CaptureKind.SCRAP -> "Added to the scratchpad"
        }
    }

    /**
     * Voice capture: the to-dos go to the day's tasks, the rest becomes an `00_Inbox/` note, and
     * the timeline gets ONE line linking to it — a multi-line body in the timeline used to be cut
     * off at its first line the next time the daily note was parsed.
     */
    fun compileAndSaveVoiceNote(transcript: String) {
        if (VaultWriteGate.refusesNote(null)) return // a read-only device changes nothing
        if (transcript.isBlank()) return
        if (VaultWriteGate.secondDevice) return saveVoiceNoteToInbox(transcript)
        val date = _selectedDate.value
        wroteOnDaily()
        viewModelScope.launch {
            try {
                val compiled = voiceCompiler.compile(transcript)
                for (task in compiled.detectedTasks) {
                    taskRepository.addTask(task, date, null)
                }
                if (compiled.structuredMarkdown.isNotBlank()) {
                    val capturedAt = java.time.LocalDateTime.now()
                    val notePath = captureRepository.saveVoiceNote(capturedAt, compiled)
                    val noteTitle = notePath.substringAfterLast('/').removeSuffix(".md")
                    dashboardRepository.addTimelineEntry(
                        date = date,
                        content = "🎙️ ${cloud.wafflecommons.pixelbrainreader.data.ai.VoiceCompiler.summaryLine(compiled)} → [[$noteTitle]]",
                        time = capturedAt.toLocalTime()
                    )
                }
                val tasks = compiled.detectedTasks.size
                _userMessage.value = "Voice note saved · $tasks task${if (tasks == 1) "" else "s"} added"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DailyNoteViewModel", "Failed to save the voice note", e)
                _userMessage.value = "Couldn't save the voice note"
            }
        }
    }

    /**
     * The Add box on a second device (15.0's SD6): today's board is the phone's, so each line becomes
     * a note of its own in the inbox, as a capture from the tile does. In the app's scope: leaving the
     * screen never stops a capture half written.
     */
    fun captureToInbox(text: String) {
        if (VaultWriteGate.refusesNote(null)) return
        val line = text.trim()
        if (line.isEmpty()) return
        appScope.launch {
            _userMessage.value = try {
                captureRepository.saveQuickNote(java.time.LocalDateTime.now(), line, "daily")
                "Saved to your inbox"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DailyNoteViewModel", "Failed to save to the inbox: ${e.javaClass.simpleName}")
                "Couldn't save to your inbox"
            }
        }
    }

    /** A second device's voice note (15.0's SD6): all of it, its to-dos too, goes to the inbox, the timeline untouched. */
    private fun saveVoiceNoteToInbox(transcript: String) {
        appScope.launch {
            _userMessage.value = try {
                captureRepository.saveVoiceNote(java.time.LocalDateTime.now(), voiceCompiler.compile(transcript), tasksOnBoard = false)
                "Voice note saved to your inbox"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DailyNoteViewModel", "Failed to save the voice note: ${e.javaClass.simpleName}")
                "Couldn't save the voice note"
            }
        }
    }

    fun deleteScrap(scrap: ScratchNoteEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch { scratchRepository.deleteScrap(scrap) }
    }

    fun promoteScrapToIdeas(scrap: ScratchNoteEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        val date = _selectedDate.value
        val newIdeas = if (ideasText.isBlank()) scrap.content else "$ideasText\n\n${scrap.content}"
        ideasText = newIdeas
        val edit = PendingEdit(date, newIdeas)
        _ideasEdits.value = edit
        viewModelScope.launch {
            if (persistSecondBrain(edit, "IDEAS", _ideasEdits)) {
                scratchRepository.updateScrap(scrap.copy(isPromoted = true))
                _userMessage.value = "Scrap promoted to Second Brain"
            }
        }
    }

    fun onIdeasChanged(content: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        ideasText = content
        _saveState.value = SaveState.UNSAVED
        _ideasEdits.value = PendingEdit(_selectedDate.value, content)
    }

    fun onNotesChanged(content: String) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        wroteOnDaily()
        notesText = content
        _saveState.value = SaveState.UNSAVED
        _notesEdits.value = PendingEdit(_selectedDate.value, content)
    }

    private fun setupSecondBrain() {
        // Adopt the stored text for the day (first load, promoted scrap, sync ingest) — but never
        // overwrite text the user typed that hasn't been persisted yet.
        _selectedDate
            .flatMapLatest { date -> dashboardRepository.getDashboard(date).map { date to it } }
            .onEach { (date, dashboard) ->
                val storedIdeas = dashboard?.ideasContent.orEmpty()
                val storedNotes = dashboard?.notesContent.orEmpty()
                val pendingIdeas = _ideasEdits.value?.takeIf { it.date == date }?.content
                val pendingNotes = _notesEdits.value?.takeIf { it.date == date }?.content
                if (pendingIdeas == null || pendingIdeas == storedIdeas) ideasText = storedIdeas
                if (pendingNotes == null || pendingNotes == storedNotes) notesText = storedNotes
            }
            .launchIn(viewModelScope)

        // Debounced persistence. Each edit carries its own date, so an edit typed just before
        // midnight is saved to THAT day, never to the day that is on screen when the debounce fires.
        // (debounce before filterNotNull: an edit saved and cleared in the meantime is skipped.)
        _ideasEdits.debounce(TYPING_DEBOUNCE_MS).filterNotNull()
            .onEach { edit -> persistSecondBrain(edit, "IDEAS", _ideasEdits) }
            .launchIn(viewModelScope)
        _notesEdits.debounce(TYPING_DEBOUNCE_MS).filterNotNull()
            .onEach { edit -> persistSecondBrain(edit, "NOTES", _notesEdits) }
            .launchIn(viewModelScope)
    }

    /** Saves [edit]; returns false (and shows the error state) when it could not be written. */
    private suspend fun persistSecondBrain(
        edit: PendingEdit,
        type: String,
        pending: MutableStateFlow<PendingEdit?>
    ): Boolean {
        _saveState.value = SaveState.SAVING
        try {
            dashboardRepository.updateSecondBrain(edit.date, type, edit.content)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save $type for ${edit.date}", e)
            _saveState.value = SaveState.ERROR
            return false
        }
        // Saved: stop shielding this text (unless the user kept typing meanwhile).
        pending.compareAndSet(edit, null)
        scanContentForEventCommands(edit.content, edit.date)

        if (_ideasEdits.value != null || _notesEdits.value != null) {
            _saveState.value = SaveState.UNSAVED
            return true
        }
        _saveState.value = SaveState.SAVED
        savedBadgeJob?.cancel()
        savedBadgeJob = viewModelScope.launch {
            delay(SAVED_BADGE_MS)
            if (_saveState.value == SaveState.SAVED) _saveState.value = SaveState.IDLE
        }
        return true
    }

    fun clearUserMessage() { _userMessage.value = null }

    /**
     * viewModelScope is already cancelled here, and with it the typing debounce: an edit made right
     * before leaving the app was lost. What is still pending is saved from the application scope.
     */
    override fun onCleared() {
        _ideasEdits.value?.let { saveInBackground(it, "IDEAS") }
        _notesEdits.value?.let { saveInBackground(it, "NOTES") }
    }

    private fun saveInBackground(edit: PendingEdit, type: String) {
        appScope.launch {
            try {
                dashboardRepository.updateSecondBrain(edit.date, type, edit.content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Final save of $type for ${edit.date} failed", e)
            }
        }
    }

    // --- /event command surface ----------------------------------------------

    /**
     * Parses a `/event ...` command line and inserts the entry into the timeline.
     * Local-only — Google Calendar sync is import-only.
     */
    fun createEventFromCommand(line: String, date: LocalDate = _selectedDate.value) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        val parsed = MarkdownCommandParser.parseEvent(line, today = date)
            ?: run {
                _userMessage.value = "Couldn't parse /event command"
                return
            }
        val eventDate = parsed.startsAt.toLocalDate()
        val eventTime = parsed.startsAt.toLocalTime()
        viewModelScope.launch {
            // The command line stays in the note, so it is scanned again after a restart: an event
            // that is already on the timeline is not added a second time.
            val alreadyThere = dashboardRepository.getLiveTimeline(eventDate).first()
                .any { it.time == eventTime && it.content == parsed.title }
            if (alreadyThere) return@launch
            dashboardRepository.addTimelineEntry(date = eventDate, content = parsed.title, time = eventTime)
            _userMessage.value = "📅 Event added: ${parsed.title}"
        }
    }

    fun deleteTimelineEvent(entry: TimelineEntryEntity) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch {
            dashboardRepository.deleteTimelineEntry(entry.id)
            _userMessage.value = "Event removed"
        }
    }

    /**
     * Scans saved content for `/event` lines and dispatches the ones we
     * haven't seen yet for this date. Idempotent thanks to
     * [processedEventCommands]: re-saving the same content is a no-op.
     */
    private fun scanContentForEventCommands(content: String, date: LocalDate) {
        val processed = processedEventCommands.getOrPut(date) { mutableSetOf() }
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("/event", ignoreCase = true) && line !in processed) {
                processed += line
                createEventFromCommand(line, date)
            }
        }
    }

    fun compileDay() {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        viewModelScope.launch {
            try {
                dashboardRepository.burnToDisk(_selectedDate.value)
                _userMessage.value = "Day exported and closed successfully"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Day export failed", e)
                _userMessage.value = "Error during export"
            }
        }
    }

    companion object {
        private const val TAG = "DailyNoteVM"
        private const val TYPING_DEBOUNCE_MS = 1_500L
        private const val SAVED_BADGE_MS = 2_500L
        private const val WEATHER_MAX_ATTEMPTS = 3
        private const val WEATHER_RETRY_DELAY_MS = 15_000L

        /**
         * Seven daily points ending at [endDate]: average mood score, its face in [emojiSet], and
         * average heart rate. A day without a check-in has score 0 and the one "no check-in" mark
         * ([MoodMarks.NO_CHECK_IN], 13.5, MD15): the 7-day line breaks there.
         */
        internal fun buildMoodTrend(
            endDate: LocalDate,
            moods: List<MoodEntity>,
            metrics: List<DailyHealthMetrics>,
            emojiSet: MoodEmojiSet = MoodEmojiSets.DEFAULT
        ): List<DailyMoodPoint> {
            val moodsByDate = moods.groupBy { it.date }
            val bpmByDate = metrics.associate { it.date to it.averageHeartRate }
            return (6 downTo 0).map { offset ->
                val day = endDate.minusDays(offset.toLong())
                val key = day.toString()
                val dayMoods = moodsByDate[key].orEmpty()
                val bpm = bpmByDate[key] ?: 0
                if (dayMoods.isEmpty()) {
                    DailyMoodPoint(day, 0f, MoodMarks.NO_CHECK_IN, bpm)
                } else {
                    val avg = dayMoods.map { it.score }.average()
                    DailyMoodPoint(day, avg.toFloat(), emojiSet.forAverage(avg), bpm)
                }
            }
        }
    }
}
