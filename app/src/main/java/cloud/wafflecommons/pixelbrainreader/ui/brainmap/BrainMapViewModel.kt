package cloud.wafflecommons.pixelbrainreader.ui.brainmap

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.brainmap.BrainMap
import cloud.wafflecommons.pixelbrainreader.data.brainmap.BrainMapRepository
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ShownMap
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ShownMaps
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.remote.GitFileAges
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The brain map's pane (15.0's BM): the last map at once, drawn again when the index changed, shown
 * through the mode's visibility and the folder chips; the notes changed in the last week stand out.
 */
@HiltViewModel
class BrainMapViewModel @Inject constructor(
    private val repository: BrainMapRepository,
    modesRepository: ModesRepository,
    private val fileAges: GitFileAges,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val map = MutableStateFlow<BrainMap?>(null)
    private val drawing = MutableStateFlow(false)
    private val failed = MutableStateFlow(false)
    private val recent = MutableStateFlow<Set<String>>(emptySet())
    private val hiddenFolders = savedState.getStateFlow<List<String>>(HIDDEN_FOLDERS, emptyList())

    /** The search field's text, typed into directly (snapshot state, never a combined flow). */
    var query by mutableStateOf("")
        private set

    /** The map through the mode and the chips: rebuilt only when one of them, or the map, changes. */
    private val shown: StateFlow<ShownMap?> = combine(map, modesRepository.visibility, hiddenFolders, recent) { map, visibility, hidden, changed ->
        map?.takeIf { it.notes.isNotEmpty() }?.let { ShownMaps.of(it, visibility::isVisible, hidden.toSet(), changed) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val state: StateFlow<BrainMapState> = combine(map, shown, drawing, failed) { map, shown, drawing, failed ->
        BrainMapState.of(map, shown, drawing, failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrainMapState())

    /** Where the map is looked at: kept while the list pane hides (a note opened over it) and across a rotation. */
    val view = MapViewState()

    private var drawingJob: Job? = null
    private var recentJob: Job? = null

    /**
     * Each time the pane shows, and each return to the app while it shows: the last map at once, then
     * drawn again if the index changed since; the notes changed this week read again (the week moves
     * on, and notes change while the ViewModel lives on).
     */
    fun refresh() {
        if (drawingJob?.isActive != true) {
            drawingJob = viewModelScope.launch {
                if (map.value == null) map.value = repository.lastDrawn()
                drawing.value = true
                failed.value = false
                try {
                    map.value = repository.current()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "brain map not drawn (${e.javaClass.simpleName})")
                    failed.value = true
                } finally {
                    drawing.value = false
                }
            }
        }
        // An unchanged set changes nothing shown (the flow keeps equal values back).
        if (recentJob?.isActive != true) {
            recentJob = viewModelScope.launch { changedLately()?.let { recent.value = it } }
        }
    }

    fun onQuery(text: String) {
        query = text
    }

    fun toggleFolder(folder: String) {
        val now = hiddenFolders.value
        savedState[HIDDEN_FOLDERS] = ArrayList(if (folder in now) now - folder else now + folder)
    }

    /** The notes git saw change in the last [RECENT_DAYS] days, counted from now; null when git can't say (the last set kept). */
    private suspend fun changedLately(): Set<String>? = try {
        val history = fileAges.history()
        val since = System.currentTimeMillis() - RECENT_DAYS * DAY_MS
        history.lastChanged.filterValues { it >= since }.keys
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "recent notes unread (${e.javaClass.simpleName})")
        null
    }

    private companion object {
        const val TAG = "BrainMap"
        const val HIDDEN_FOLDERS = "brain_map_hidden_folders"
        const val RECENT_DAYS = 7L
        const val DAY_MS = 86_400_000L
    }
}
