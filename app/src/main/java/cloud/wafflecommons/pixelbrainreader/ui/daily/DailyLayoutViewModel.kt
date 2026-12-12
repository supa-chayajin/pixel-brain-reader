package cloud.wafflecommons.pixelbrainreader.ui.daily

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.model.DailySection
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The Daily blocks' order, which ones are always shown, and whether the "More today" fold is open;
 * 13.7 (OH, the owner's A9): the modes each block and Focus show in, kept in the vault's modes file.
 */
@HiltViewModel
class DailyLayoutViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val modes: ModesRepository
) : ViewModel() {

    val shown: StateFlow<Set<DailySection>> = preferences.dailyShownSections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DailySection.DEFAULT_SHOWN)

    val order: StateFlow<List<DailySection>> = preferences.dailySectionOrder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DailySection.entries.toList())

    val moreExpanded: StateFlow<Boolean> = preferences.dailyMoreExpanded
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The modes file: the modes each block and Focus show in ([ModeBlocks]), and the modes' names. */
    val modesConfig: StateFlow<ModesConfig> = modes.config

    fun setShown(section: DailySection, shown: Boolean) {
        viewModelScope.launch { preferences.setDailySectionShown(section, shown) }
    }

    /**
     * [section] to place [targetInGroup] of its group (13.4, S5): a drag's drop or a screen reader's
     * Move up / Move down, read and written in one edit.
     */
    fun moveTo(section: DailySection, targetInGroup: Int) {
        viewModelScope.launch { preferences.moveDailySectionTo(section, targetInGroup) }
    }

    fun setMoreExpanded(expanded: Boolean) {
        viewModelScope.launch { preferences.setDailyMoreExpanded(expanded) }
    }

    /** [key] ([ModeBlocks.KEYS]) shown in the modes of [shown], hidden in the others: a vault write, refused on a read-only device. */
    fun setShownIn(key: String, shown: Set<ContextMode>) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch {
            try {
                modes.updateConfig { ModeBlocks.withShownIn(it, key, shown) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "A block's modes couldn't be saved: ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val TAG = "DailyLayoutViewModel"
    }
}
