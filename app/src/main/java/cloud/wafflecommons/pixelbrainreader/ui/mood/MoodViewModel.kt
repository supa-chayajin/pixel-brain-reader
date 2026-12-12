package cloud.wafflecommons.pixelbrainreader.ui.mood

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyMoodData
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.utils.UiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * The mood of one day, as the reader's header shows it. [selectedDate] comes from [AppClock]: never
 * a `LocalDate.now()` captured once.
 */
data class MoodState(
    val selectedDate: LocalDate,
    val moodData: DailyMoodData? = null,
    val isLoading: Boolean = false
)

/**
 * The shared instance for Daily's check-in sheet and the reader's mood header (MainScreen holds
 * it). A check-in from the sheet earns no XP (MD20).
 */
@HiltViewModel
class MoodViewModel @Inject constructor(
    private val moodRepository: MoodRepository,
    moodTagRepository: MoodTagRepository,
    appClock: AppClock,
    gamificationPreferences: GamificationPreferences
) : ViewModel() {

    private val _uiState = MutableStateFlow(MoodState(selectedDate = appClock.today.value))
    val uiState: StateFlow<MoodState> = _uiState.asStateFlow()

    /** Canonical, vault-synced activity tags (with their icons) offered in the check-in sheet. */
    val availableTags: StateFlow<List<MoodTag>> = moodTagRepository.tags

    /** The tag list and its old names (13.5, MD13): the sheet's "Not in your list" card reads it. */
    val tagBook: StateFlow<MoodTagBook> =
        combine(moodTagRepository.tags, moodTagRepository.aliases) { tags, aliases -> MoodTagBook(tags, aliases) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, MoodTagBook())

    /**
     * The device's mood emoji set: the sheet's faces, the history's faces, and the label a new entry
     * is saved with. Eager, so [addMoodEntry] stores the faces the sheet showed.
     */
    val emojiSet: StateFlow<MoodEmojiSet> = gamificationPreferences.moodEmojiSetFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodEmojiSets.DEFAULT)

    /** The owner's words for the five scores (13.5, MD14), read by the sheet's faces for TalkBack. */
    val scoreWords: StateFlow<MoodScoreWords> = gamificationPreferences.moodScoreWordsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodScoreWords.DEFAULT)

    /** The real day, following midnight and a change of time or zone. */
    val today: StateFlow<LocalDate> = appClock.today

    // One-shot UI events (toasts). Buffered so emitting never suspends the save coroutine.
    private val _uiEvent = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val uiEvent: SharedFlow<UiEvent> = _uiEvent.asSharedFlow()

    private var loadJob: Job? = null

    init {
        loadMood(appClock.today.value)
        // Hydrate the offered-tags list from the vault (seeds defaults on first run).
        viewModelScope.launch { moodTagRepository.ensureLoaded() }
        // Keep "Today" on the real day: if the date rolls over while today is shown, follow it.
        // A past day the user navigated to stays selected.
        var previousToday = appClock.today.value
        appClock.today
            .onEach { today ->
                if (today != previousToday && _uiState.value.selectedDate == previousToday) loadMood(today)
                previousToday = today
            }
            .launchIn(viewModelScope)
    }

    /**
     * Changes the selected date and reloads data.
     */
    fun selectDate(date: LocalDate) {
        loadMood(date)
    }

    /**
     * Observes mood data for a specific date (a live Room flow: it follows new entries and syncs).
     */
    fun loadMood(date: LocalDate) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedDate = date) }

            moodRepository.getDailyMood(date)
                .catch { e ->
                    Log.e(TAG, "A day's mood couldn't be read: ${e.javaClass.simpleName}")
                    _uiState.update { it.copy(moodData = null, isLoading = false) }
                }
                .collect { data ->
                    _uiState.update { it.copy(moodData = data, isLoading = false) }
                }
        }
    }

    /**
     * Records a new check-in (MD17). The moment is [customTimestamp], else the time of the call (the
     * sheet calls at Save); a moment still to come is refused. Saving is local (vault JSON + Room);
     * the git push is batched in the background, so the sheet never waits on the network.
     */
    fun addMoodEntry(
        score: Int,
        activities: List<String>,
        note: String,
        customTimestamp: LocalDateTime? = null,
        meter: MoodMeterChoice? = null
    ) {
        if (VaultWriteGate.refuses()) return // a read-only device changes nothing
        val moment = customTimestamp ?: LocalDateTime.now()
        if (moment.isAfter(LocalDateTime.now())) {
            _uiEvent.tryEmit(UiEvent.ShowToast("Pick a time that has passed"))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val message = try {
                val entry = MoodEntry(
                    time = moment.format(TIME),
                    score = score,
                    // The label is the face the sheet showed for this score.
                    label = emojiSet.value.forScore(score),
                    activities = activities,
                    note = note.ifBlank { null },
                    // The Mood Meter's part (v14, MM3): the writer keeps what the rules allow.
                    energy = meter?.energy?.key,
                    quadrant = meter?.quadrant?.key,
                    feelings = meter?.feelings.orEmpty()
                )
                moodRepository.addEntry(moment.toLocalDate(), entry)
                "Check-in saved"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "A check-in couldn't be saved: ${e.javaClass.simpleName}")
                "Couldn't save the check-in"
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
            _uiEvent.emit(UiEvent.ShowToast(message))
        }
    }

    private companion object {
        const val TAG = "MoodViewModel"
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    }
}
