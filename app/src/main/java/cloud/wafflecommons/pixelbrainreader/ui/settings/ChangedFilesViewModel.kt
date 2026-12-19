package cloud.wafflecommons.pixelbrainreader.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.sync.ChangedFileDiff
import cloud.wafflecommons.pixelbrainreader.data.sync.ChangedFilesRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.PushNowOutcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings › Vault & device › Changed files (13.6, WM4): the files waiting for GitHub, a file's diff
 * (read when its row opens, computed off the main thread) and Push now.
 */
@HiltViewModel
class ChangedFilesViewModel @Inject constructor(
    private val repository: ChangedFilesRepository,
    private val modesRepository: ModesRepository
) : ViewModel() {

    data class UiState(
        /** Null while the first read runs. */
        val files: List<PendingFile>? = null,
        val unreadable: Boolean = false,
        val pushing: Boolean = false,
        val outcome: PushNowOutcome? = null,
        /** The file whose diff is open, and its diff once read (null while it is). */
        val open: PendingFile? = null,
        val diff: ChangedFileDiff? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** The mode's rules: work outside Work mode, and anything screen-share safe hides, show their path only. */
    val visibility: StateFlow<Visibility> = modesRepository.visibility

    private var diffJob: Job? = null
    private var loadJob: Job? = null

    /** False until the page has shown once: [init] reads the list for its first showing. */
    private var shownOnce = false

    init {
        reload()
    }

    /**
     * The page is on screen again. After a refused push it asks for a sync, made on Daily, and a page
     * kept on the back stack used to come back with the list it read before that sync.
     */
    fun onShown() {
        if (shownOnce) reload() else shownOnce = true
    }

    fun reload() {
        if (_state.value.pushing) return // Push now reads the list again when it ends
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val files = try {
                repository.files()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Changed files not read: ${e.javaClass.simpleName}")
                null
            }
            _state.update { it.copy(files = files.orEmpty(), unreadable = files == null) }
        }
    }

    fun open(file: PendingFile) {
        diffJob?.cancel()
        _state.update { it.copy(open = file, diff = null) }
        diffJob = viewModelScope.launch {
            val diff = try {
                repository.diff(file, modesRepository.visibility.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "A changed file's diff not read: ${e.javaClass.simpleName}")
                ChangedFileDiff.Unavailable
            }
            _state.update { if (it.open == file) it.copy(diff = diff) else it }
        }
    }

    fun close() {
        diffJob?.cancel()
        _state.update { it.copy(open = null, diff = null) }
    }

    /** A push-only commit + push, never a pull; refused on the read-only device, open to a second device (15.0's SD3). */
    fun pushNow() {
        if (VaultWriteGate.refusesGit() || _state.value.pushing) return
        _state.update { it.copy(pushing = true, outcome = null) }
        loadJob?.cancel() // a list read before the push would land after the one read after it
        viewModelScope.launch {
            val outcome = try {
                repository.pushNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Push now failed: ${e.javaClass.simpleName}")
                PushNowOutcome.FAILED
            }
            val files = try {
                repository.files()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            _state.update { it.copy(pushing = false, outcome = outcome, files = files.orEmpty(), unreadable = files == null) }
        }
    }

    fun dismissOutcome() {
        _state.update { it.copy(outcome = null) }
    }

    private companion object {
        const val TAG = "ChangedFiles"
    }
}
