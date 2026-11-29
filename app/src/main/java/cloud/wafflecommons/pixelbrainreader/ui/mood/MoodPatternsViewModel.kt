package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDays
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatternsResult
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/** "What moves my mood" (MD10–MD12): its window and its result, the last one kept while a new one is read. */
@Immutable
data class MoodPatternsState(
    val loading: Boolean = true,
    val months: Int = MoodPatterns.DEFAULT_WINDOW_MONTHS,
    val result: MoodPatternsResult? = null
)

/**
 * "What moves my mood" on the Mood tab (13.5, MD10–MD12): the patterns of the window the owner picked
 * (3, 6 or 12 months, kept on the device), ending yesterday. Computed off the main thread; while the
 * table is empty before this process's first scan of the day files, it stays loading (§2.4).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MoodPatternsViewModel @Inject constructor(
    moodRepository: MoodRepository,
    moodTagRepository: MoodTagRepository,
    private val userPreferences: UserPreferencesRepository,
    appClock: AppClock
) : ViewModel() {

    private data class Inputs(
        val rows: List<MoodEntity>,
        val scanned: Boolean,
        val book: MoodTagBook,
        val months: Int,
        val today: LocalDate
    )

    /** The result on screen: shown with the loading line while the next one is read. */
    @Volatile
    private var shown: MoodPatternsResult? = null

    val state: StateFlow<MoodPatternsState> = combine(
        moodRepository.getMoodFlow(),
        moodRepository.scanned,
        combine(moodTagRepository.tags, moodTagRepository.aliases) { tags, aliases -> MoodTagBook(tags, aliases) },
        userPreferences.moodPatternsMonths,
        appClock.today
    ) { rows, scanned, book, months, today -> Inputs(rows, scanned, book, months, today) }
        .distinctUntilChanged()
        .transformLatest { inputs ->
            emit(MoodPatternsState(loading = true, months = inputs.months, result = shown))
            // An empty table before the first scan is "not read yet": nothing to compute.
            if (inputs.rows.isEmpty() && !inputs.scanned) return@transformLatest
            val result = withContext(Dispatchers.Default) {
                MoodPatterns.of(MoodDays.of(inputs.rows, inputs.book), inputs.book, inputs.today, inputs.months)
            }
            shown = result
            emit(MoodPatternsState(loading = false, months = inputs.months, result = result))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoodPatternsState())

    init {
        viewModelScope.launch { moodTagRepository.ensureLoaded() }
    }

    /** The window, 3, 6 or 12 months: a device setting, usable on a read-only device. */
    fun setWindow(months: Int) {
        viewModelScope.launch { userPreferences.setMoodPatternsMonths(months) }
    }
}
