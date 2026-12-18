package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagUsage
import cloud.wafflecommons.pixelbrainreader.data.mood.TagUse
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagIcons
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the Moods page ([MoodTagSettingsScreen], 13.4, S10; 13.5, MD13 and MD14): the faces of this
 * device's moods and their score words, the mood tags with their uses, and the old tag names of the
 * check-ins. The tags and their mapping live in the vault ([MoodTagRepository], the source of truth):
 * every change to them is refused on a read-only device. The face set and the score words are this
 * device's own and stay usable there.
 */
@HiltViewModel
class MoodTagSettingsViewModel @Inject constructor(
    private val repository: MoodTagRepository,
    private val preferences: GamificationPreferences,
    private val widgetUpdateManager: WidgetUpdateManager,
    moodRepository: MoodRepository
) : ViewModel() {

    val tags: StateFlow<List<MoodTag>> = repository.tags

    /** The tag list and the mapping of old names (MD13): what a check-in's names read as. */
    val book: StateFlow<MoodTagBook> = combine(repository.tags, repository.aliases) { list, aliases -> MoodTagBook(list, aliases) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repository.book())

    /**
     * Each tag's uses and days through the mapping, and each name's as written (MD14). Null until the
     * check-ins are read: before this process's first scan an empty table means "not read yet" (the
     * first start after the v34 rebuild), never "not used".
     */
    val usage: StateFlow<MoodTagUsage?> = combine(moodRepository.getMoodFlow(), book, moodRepository.scanned) { rows, tagBook, scanned ->
        if (rows.isEmpty() && !scanned) null else MoodTagUsage.of(rows, tagBook)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The check-ins' names no tag of the list answers to (MD13); null until the check-ins are read. */
    val oldNames: StateFlow<List<OldName>?> = combine(book, usage) { tagBook, tagUsage ->
        tagUsage?.let { MoodTagSettingsLists.oldNames(tagBook, it) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The faces every mood on this device wears (the check-in, the history, the stats, the widgets). */
    val moodEmojiSet: StateFlow<MoodEmojiSet> = preferences.moodEmojiSetFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoodEmojiSets.DEFAULT)

    /** The device's words for the five scores (MD14, default 15): kept with the faces. */
    val scoreWords: StateFlow<MoodScoreWords> = preferences.moodScoreWordsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoodScoreWords.DEFAULT)

    init {
        viewModelScope.launch { repository.ensureLoaded() }
    }

    /**
     * Saves the device's mood emoji set. The screens follow the preference; the widgets are redrawn
     * (the Mood widget reads the set live, the Companion widget's chart from a rebuilt snapshot).
     */
    fun selectMoodEmojiSet(id: String) {
        viewModelScope.launch {
            preferences.setMoodEmojiSet(id)
            widgetUpdateManager.triggerUpdate()
            // Not suspending: nothing to cancel. WorkManager unavailable → the next rebuild picks it up.
            runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
        }
    }

    /** The five words, cleaned (trimmed, cut, a blank one back to its default). A device setting: no gate. */
    fun setScoreWords(words: List<String>) {
        viewModelScope.launch { preferences.setMoodScoreWords(MoodScoreWords.cleaned(words)) }
    }

    /** Back to Awful, Bad, Okay, Good, Great. */
    fun resetScoreWords() {
        viewModelScope.launch { preferences.resetMoodScoreWords() }
    }

    /** [icon]: the icon picked for the new tag, null for its default; [category]: its category key (12.19, M3). */
    fun addTag(tag: String, icon: String?, category: String?) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.addTag(tag, icon, category) }
    }

    fun removeTag(tag: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.removeTag(tag) }
    }

    fun moveTag(from: Int, to: Int) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.moveTag(from, to) }
    }

    /** null brings back the tag's default icon. */
    fun setIcon(tag: String, icon: String?) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.setIcon(tag, icon) }
    }

    fun setCategory(tag: String, category: MoodTagCategory) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.setCategory(tag, category.key) }
    }

    /**
     * Renames [tag] in its place (MD13): past check-ins keep their names and read as the new one. It
     * keeps the icon it shows (stored when it had none: a default icon follows the name) and, with
     * it, the category it shows; its stored category is carried as it is.
     */
    fun rename(tag: MoodTag, newName: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.rename(tag.name, newName, MoodTagSettingsLists.shownIconKey(tag)) }
    }

    /** The Mood Meter's words as the owner set them (15.0's MW). */
    val meterWords: StateFlow<MeterWords> = repository.meterWords

    /** [slot]'s word takes [text], its key kept: past check-ins show the new word (15.0's MW). */
    fun renameMeterWord(slot: Int, text: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.renameMeterWord(MoodFeelings.ALL[slot].key, text) }
    }

    /** [slot] takes [text] as a new word with its own count; past check-ins keep theirs (15.0's MW). */
    fun replaceMeterWord(slot: Int, text: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.replaceMeterWord(MoodFeelings.ALL[slot].key, text) }
    }

    /** [slot] holds its built-in word again (15.0's MW). */
    fun restoreMeterWord(slot: Int) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.restoreMeterWord(MoodFeelings.ALL[slot].key) }
    }

    /** Merges the tag [tag] into the tag [into]: its check-ins read as [into]; its icon and category go. */
    fun merge(tag: String, into: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.merge(tag, into) }
    }

    /** Maps the old name [oldName] to the tag [into]; mapping it again replaces the first mapping. */
    fun mapOldName(oldName: String, into: String) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.mapOldName(oldName, into) }
    }

    /** Brings the old name [oldName] back to the end of the list, in [category]. */
    fun bringBack(oldName: String, category: MoodTagCategory) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { repository.bringBack(oldName, category.key) }
    }

    /** Up or down past its neighbour in the same category; nothing at that end of it (the screen reader's moves). */
    fun moveWithinCategory(tag: String, up: Boolean) {
        if (VaultWriteGate.refuses()) return
        val (from, to) = MoodTagCategories.moveWithinCategory(tags.value, tag, up) ?: return
        viewModelScope.launch { repository.moveTag(from, to) }
    }

    /** To place [targetInCategory] among its category's tags (13.4, S5): a drag's drop. */
    fun moveWithinCategoryTo(tag: String, targetInCategory: Int) {
        if (VaultWriteGate.refuses()) return
        val (from, to) = MoodTagCategories.moveWithinCategoryTo(tags.value, tag, targetInCategory) ?: return
        viewModelScope.launch { repository.moveTag(from, to) }
    }
}

/**
 * A name of the check-ins that no tag of the list answers to (MD13), with its own uses (each name
 * counted as written) and the tag it reads as through the mapping, null when it reaches none.
 */
data class OldName(val name: String, val use: TagUse, val mappedTo: String?)

/** The Moods page's lists, pure. */
internal object MoodTagSettingsLists {

    /**
     * The history's names no tag answers to (unmapped first, by uses), then the mapped ones; each with
     * its own uses. A name that is a tag of the list (exactly, or in another case) is no old name;
     * a name mapped to a tag removed since reaches no tag and is unmapped again. Each part goes by
     * uses, most first, then A to Z.
     */
    fun oldNames(book: MoodTagBook, usage: MoodTagUsage): List<OldName> {
        val names = usage.byName
            .filterKeys { name -> name.isNotBlank() && !isTagOfTheList(book, name) }
            .map { (name, use) -> OldName(name, use, book.tagFor(name)?.name) }
        val order = compareByDescending<OldName> { it.use.uses }.thenBy { it.name.lowercase() }.thenBy { it.name }
        return names.filter { it.mappedTo == null }.sortedWith(order) + names.filter { it.mappedTo != null }.sortedWith(order)
    }

    /** The icon key [tag] shows now: its own, else its name's default (`MoodTagIcons.resolve(tag).key`). */
    fun shownIconKey(tag: MoodTag): String = tag.icon ?: MoodTagIcons.resolve(tag).key

    /** The book's own rule for a tag's name: exact, then ignoring case. */
    private fun isTagOfTheList(book: MoodTagBook, name: String): Boolean =
        book.tags.any { it.name == name || it.name.lowercase() == name.lowercase() }
}
