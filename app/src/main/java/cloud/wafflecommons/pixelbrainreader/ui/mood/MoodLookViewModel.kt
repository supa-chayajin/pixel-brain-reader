package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The shared look of a mood (13.5, MD15): the tag book (the list and its old names), the device's
 * face set and its score words, for Daily, the reader and every page that draws a check-in the Mood
 * tab's way. Device and vault settings only: it writes nothing.
 */
@HiltViewModel
class MoodLookViewModel @Inject constructor(
    moodTagRepository: MoodTagRepository,
    gamificationPreferences: GamificationPreferences
) : ViewModel() {

    /** The tag list and the mapping of old names: every read of a check-in's tags goes through it. */
    val book: StateFlow<MoodTagBook> =
        combine(moodTagRepository.tags, moodTagRepository.aliases) { tags, aliases -> MoodTagBook(tags, aliases) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, MoodTagBook())

    val emojiSet: StateFlow<MoodEmojiSet> = gamificationPreferences.moodEmojiSetFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodEmojiSets.DEFAULT)

    val words: StateFlow<MoodScoreWords> = gamificationPreferences.moodScoreWordsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodScoreWords.DEFAULT)

    init {
        // The list as saved in the vault (the seeds until the first edit), never only the defaults.
        viewModelScope.launch { moodTagRepository.ensureLoaded() }
    }
}
