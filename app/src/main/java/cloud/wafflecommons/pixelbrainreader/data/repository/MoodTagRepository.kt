package cloud.wafflecommons.pixelbrainreader.data.repository

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdit
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordSave
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordsFile
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagAliases
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A mood activity tag, the icon picked for it and its category: an icon key of the picker's catalog
 * (`ui/mood/MoodTagIcons`), or null for the tag's default icon; a [MoodTagCategory] key, or null
 * until one is chosen (the tag then shows the guess from its icon, `ui/mood/MoodTagCategories`).
 * Both keys are kept as written, so a key this version doesn't know survives an edit.
 */
data class MoodTag(val name: String, val icon: String? = null, val category: String? = null)

/**
 * The three categories of mood tags (12.19, owner's M1): fixed, and separate from the icon picker's
 * groups. The keys are stored in the vault: never rename one.
 */
enum class MoodTagCategory(val key: String) {
    ACTIVITIES("activities"),
    PEOPLE("people"),
    PLACES("places");

    companion object {
        /** The category saved under [key], or null when there is none or this version doesn't know it. */
        fun of(key: String?): MoodTagCategory? {
            val wanted = key?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.key == wanted }
        }
    }
}

/** What a tag edit did (13.5). */
enum class MoodTagEdit { SAVED, UNCHANGED, REFUSED }

/**
 * On-disk shape of the mood-tag config file. [icons] (tag → icon key, 12.7.0), [categories]
 * (tag → category key, 12.19) and [aliases] (old name → name, 13.5, MD13) sit NEXT TO the unchanged
 * [tags] list instead of turning it into objects: an older app version still reads the list (it
 * ignores unknown keys) rather than failing to parse it and seeding the defaults. A tag without an
 * entry shows its default icon and the guess from it; an empty map is omitted, so with nothing
 * picked and nothing mapped the file is exactly the old one.
 */
@Serializable
private data class MoodTagsDto(
    val tags: List<String> = emptyList(),
    val icons: Map<String, String> = emptyMap(),
    val categories: Map<String, String> = emptyMap(),
    val aliases: Map<String, String> = emptyMap()
)

/**
 * Canonical list of activity tags offered when logging a mood, each with its icon, and the mapping
 * of old names (13.5, MD13: `aliases`, read through [MoodTagBook]).
 *
 * Local-first: the source of truth is a single JSON file in the vault
 * ([TAGS_PATH]), so the list syncs across devices via git just like notes and mood
 * entries. Room is not involved — tags are a small, user-authored config, not derived
 * state. Historical [MoodEntity] rows keep whatever tags they were saved with; editing
 * this list only changes what is *offered* going forward, and the mapping how past names read.
 *
 * On the very first run (no file yet) the in-memory list falls back to
 * [DEFAULT_TAGS]; nothing is written until the user makes an edit, so merely opening
 * the mood sheet never creates a commit.
 *
 * Also the Mood Meter's words as the owner set them (15.0's MW, [meterWords]), from their own file
 * beside the tags ([WORDS_PATH]): loaded and reloaded with the tags, under the same lock.
 */
@Singleton
class MoodTagRepository @Inject constructor(
    private val fileRepository: FileRepository,
    private val pushScheduler: VaultPushScheduler
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }

    /** Serializes disk reads/writes so a rapid add/remove/reorder burst can't interleave. */
    private val ioMutex = Mutex()

    private val _tags = MutableStateFlow(defaultTags())
    /** Reactive canonical tag list. Observed by the check-in sheet and the settings page. */
    val tags: StateFlow<List<MoodTag>> = _tags.asStateFlow()

    private val _aliases = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The mapping of old names (old name → name, 13.5). Consumers that need both: `combine(tags, aliases, ::MoodTagBook)`. */
    val aliases: StateFlow<Map<String, String>> = _aliases.asStateFlow()

    @Volatile
    private var loaded = false

    /** The list and the mapping as this process knows them now. */
    fun book(): MoodTagBook = MoodTagBook(_tags.value, _aliases.value)

    private val _meterWords = MutableStateFlow(MeterWords.BUILT_IN)

    /** The Mood Meter's words (15.0's MW): the built-in ones until the file says otherwise. */
    val meterWords: StateFlow<MeterWords> = _meterWords.asStateFlow()

    /**
     * Loads the tag list from the vault, seeding the in-memory list with [DEFAULT_TAGS]
     * only when there is **no** saved file yet (absent / blank / unparseable). A validly
     * parsed list is respected as-is — including a deliberately emptied one, so clearing
     * every tag survives a restart and syncs. Idempotent; only the first call touches disk
     * and it never writes (seeding is in-memory only; the file is created on the first edit).
     */
    suspend fun ensureLoaded() {
        if (loaded) return
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                if (!loaded) loadFromDisk()
            }
        }
    }

    /**
     * Re-reads the tag file. Called after every sync, which may have pulled a list edited on another
     * device — the list used to be read once per process, so such edits stayed invisible until restart.
     */
    suspend fun reload() {
        withContext(Dispatchers.IO) {
            ioMutex.withLock { loadFromDisk() }
        }
    }

    /** Caller holds [ioMutex]. The Mood Meter's words first, so [loaded] covers both. */
    private suspend fun loadFromDisk() {
        loadWordsFromDisk()
        val parsed: MoodTagBook? = try {
            fileRepository.readFile(TAGS_PATH)
                ?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(MoodTagsDto.serializer(), it).toBook() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (loaded) {
                // A reload (after a sync) that can't read the file keeps the list already shown.
                Log.w(TAG, "Failed to re-read mood tags; keeping the current list: ${e.javaClass.simpleName}")
                return
            }
            Log.w(TAG, "Failed to read mood tags; falling back to defaults: ${e.javaClass.simpleName}")
            null
        }
        // parsed == null ⇒ no saved file; parsed with [] ⇒ user cleared the list (kept).
        val book = parsed ?: MoodTagBook(defaultTags())
        _tags.value = book.tags
        _aliases.value = book.aliases
        loaded = true
    }

    /**
     * Appends a new tag (trimmed, case-insensitively de-duplicated), with [icon] if one was picked and
     * its [category] key (12.19: chosen when it's added). No-op if blank/duplicate. A name that is an
     * old name of the mapping is brought back: its alias goes (13.5).
     */
    suspend fun addTag(raw: String, icon: String? = null, category: String? = null) {
        val name = raw.trim()
        if (name.isBlank()) return
        ensureLoaded()
        update { book -> MoodTagAliases.added(book, MoodTag(name, icon.orNullIfBlank(), category.orNullIfBlank())) }
    }

    /**
     * Removes a tag (and its icon) from the offered list. Historical mood entries are untouched, and
     * so is the mapping: names mapped to a removed tag show as old names again.
     */
    suspend fun removeTag(name: String) {
        ensureLoaded()
        update { book ->
            if (book.tags.any { it.name == name }) book.copy(tags = book.tags.filterNot { it.name == name }) else book
        }
    }

    /** Moves the tag at [from] to index [to], preserving the rest of the order. */
    suspend fun moveTag(from: Int, to: Int) {
        ensureLoaded()
        update { book ->
            val current = book.tags
            if (from !in current.indices || to !in current.indices || from == to) {
                book
            } else {
                book.copy(tags = current.toMutableList().apply { add(to, removeAt(from)) })
            }
        }
    }

    /** Sets the icon of the tag [name]; null (or blank) brings back its default icon. */
    suspend fun setIcon(name: String, icon: String?) {
        ensureLoaded()
        val chosen = icon.orNullIfBlank()
        update { book -> book.copy(tags = book.tags.map { if (it.name == name) it.copy(icon = chosen) else it }) }
    }

    /** Sets the category of the tag [name] (a [MoodTagCategory] key); null brings back the guess from its icon. */
    suspend fun setCategory(name: String, category: String?) {
        ensureLoaded()
        val chosen = category.orNullIfBlank()
        update { book -> book.copy(tags = book.tags.map { if (it.name == name) it.copy(category = chosen) else it }) }
    }

    /**
     * Renames the tag [name] to [newName] in its place (MD13): past check-ins keep their names and
     * read as the new one through the mapping. [shownIconKey]: the icon the tag shows now
     * (MoodTagSettingsLists.shownIconKey), stored when it has none.
     */
    suspend fun rename(name: String, newName: String, shownIconKey: String?): MoodTagEdit {
        ensureLoaded()
        return update { book -> MoodTagAliases.renamed(book, name, newName, shownIconKey) }
    }

    /** Merges the tag [name] into the tag [into]: its check-ins read as [into], its icon and category go. */
    suspend fun merge(name: String, into: String): MoodTagEdit {
        ensureLoaded()
        return update { book -> MoodTagAliases.merged(book, name, into) }
    }

    /** Maps the old name [oldName] (not a current tag) to the tag [into]; a second map replaces the first. */
    suspend fun mapOldName(oldName: String, into: String): MoodTagEdit {
        ensureLoaded()
        return update { book -> MoodTagAliases.mapped(book, oldName, into) }
    }

    /** Brings the old name [oldName] back to the list, at its end, with [category] (a [MoodTagCategory] key). */
    suspend fun bringBack(oldName: String, category: String?): MoodTagEdit {
        ensureLoaded()
        return update { book -> MoodTagAliases.broughtBack(book, oldName, category) }
    }

    /**
     * Atomic read-modify-write under [ioMutex], from the file as it is on disk NOW (a sync may have
     * changed it since the last read, and a reload may have failed): a parsed file is the base, and
     * the screens take it at once; an absent or blank one leaves the list already known (the seeds
     * until the first edit); an unreadable one is moved aside before anything is written over it
     * (nothing written when it can't be), the last list read as the base. A refused or no-op
     * [transform] writes nothing. A failed write changes nothing on screen; a written one updates the
     * screens and requests a push (batched in the background). A read-only device changes nothing,
     * not even the list on screen.
     */
    private suspend fun update(transform: (MoodTagBook) -> MoodTagBook?): MoodTagEdit {
        if (VaultWriteGate.refuses()) return MoodTagEdit.REFUSED
        return withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val onDisk = readForEdit() ?: return@withLock MoodTagEdit.REFUSED
                val base = when (onDisk) {
                    is OnDisk.Parsed -> onDisk.book.also {
                        _tags.value = it.tags
                        _aliases.value = it.aliases
                    }
                    OnDisk.Absent, OnDisk.Unreadable -> book()
                }
                loaded = true
                val next = transform(base) ?: return@withLock MoodTagEdit.REFUSED
                if (next == base) return@withLock MoodTagEdit.UNCHANGED
                if (onDisk == OnDisk.Unreadable && fileRepository.moveAsideCorrupt(TAGS_PATH) == null) {
                    Log.w(TAG, "An unreadable mood tag file couldn't be moved aside; nothing written")
                    return@withLock MoodTagEdit.REFUSED
                }
                try {
                    fileRepository.saveFileLocally(TAGS_PATH, json.encodeToString(MoodTagsDto.serializer(), next.toDto()))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write mood tags to vault: ${e.javaClass.simpleName}")
                    return@withLock MoodTagEdit.REFUSED
                }
                _tags.value = next.tags
                _aliases.value = next.aliases
                pushScheduler.requestPush()
                MoodTagEdit.SAVED
            }
        }
    }

    /** [slot]'s Mood Meter word takes [text] and keeps its key: past check-ins show the new word (15.0's MW). */
    suspend fun renameMeterWord(slot: String, text: String): MeterWordSave = updateWords { MeterWordEdits.rename(it, slot, text) }

    /** [slot] takes [text] as a new word with its own count; past check-ins keep the word they named (15.0's MW). */
    suspend fun replaceMeterWord(slot: String, text: String): MeterWordSave = updateWords { MeterWordEdits.replace(it, slot, text) }

    /** [slot] holds its built-in word again (15.0's MW). */
    suspend fun restoreMeterWord(slot: String): MeterWordSave = updateWords { MeterWordEdits.restore(it, slot) }

    /**
     * The words' read-modify-write, as [update] does the tags': from the file on disk now (a parsed one
     * is the base and the screens take it at once; none = the built-in words; an unreadable one is moved
     * aside before anything is written over it, the words last read as the base). A refused or no-op
     * edit writes nothing; a written one updates the screens and requests a push. A read-only device,
     * and a second one (the phone's words), change nothing.
     */
    private suspend fun updateWords(edit: (MeterWords) -> MeterWordEdit): MeterWordSave {
        if (VaultWriteGate.refuses()) return MeterWordSave.REFUSED
        return withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val onDisk = readWords() ?: return@withLock MeterWordSave.REFUSED
                val base = when (onDisk) {
                    is WordsOnDisk.Parsed -> MeterWords.from(onDisk.file).also { _meterWords.value = it }
                    WordsOnDisk.Absent -> MeterWords.BUILT_IN.also { _meterWords.value = it }
                    WordsOnDisk.Unreadable -> _meterWords.value
                }
                val next = when (val result = edit(base)) {
                    is MeterWordEdit.Done -> result.words
                    is MeterWordEdit.NoChange -> return@withLock result.outcome
                }
                if (next == base) return@withLock MeterWordSave.UNCHANGED
                if (onDisk == WordsOnDisk.Unreadable && fileRepository.moveAsideCorrupt(WORDS_PATH) == null) {
                    Log.w(TAG, "An unreadable Mood Meter words file couldn't be moved aside; nothing written")
                    return@withLock MeterWordSave.REFUSED
                }
                try {
                    fileRepository.saveFileLocally(WORDS_PATH, json.encodeToString(MeterWordsFile.serializer(), MeterWords.toFile(next)))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write the Mood Meter words to vault: ${e.javaClass.simpleName}")
                    return@withLock MeterWordSave.REFUSED
                }
                _meterWords.value = next
                pushScheduler.requestPush()
                MeterWordSave.SAVED
            }
        }
    }

    /** Caller holds [ioMutex]. No file = the built-in words; one that can't be read or parsed keeps the words known. */
    private suspend fun loadWordsFromDisk() {
        when (val onDisk = readWords()) {
            is WordsOnDisk.Parsed -> _meterWords.value = MeterWords.from(onDisk.file)
            WordsOnDisk.Absent -> _meterWords.value = MeterWords.BUILT_IN
            WordsOnDisk.Unreadable, null -> Unit
        }
    }

    /** What the words file holds now; null when it couldn't even be read. Caller holds [ioMutex]. */
    private suspend fun readWords(): WordsOnDisk? {
        val content = try {
            fileRepository.readFile(WORDS_PATH)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read the Mood Meter words: ${e.javaClass.simpleName}")
            return null
        }
        if (content.isNullOrBlank()) return WordsOnDisk.Absent
        return try {
            WordsOnDisk.Parsed(json.decodeFromString(MeterWordsFile.serializer(), content))
        } catch (e: Exception) {
            Log.w(TAG, "The Mood Meter words file doesn't parse: ${e.javaClass.simpleName}")
            WordsOnDisk.Unreadable
        }
    }

    private sealed interface WordsOnDisk {
        data class Parsed(val file: MeterWordsFile) : WordsOnDisk
        data object Absent : WordsOnDisk
        data object Unreadable : WordsOnDisk
    }

    /** What the tag file holds now; null when it couldn't even be read (nothing is written then). Caller holds [ioMutex]. */
    private suspend fun readForEdit(): OnDisk? {
        val content = try {
            fileRepository.readFile(TAGS_PATH)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read mood tags before an edit: ${e.javaClass.simpleName}")
            return null
        }
        if (content.isNullOrBlank()) return OnDisk.Absent
        return try {
            OnDisk.Parsed(json.decodeFromString(MoodTagsDto.serializer(), content).toBook())
        } catch (e: Exception) {
            Log.w(TAG, "The mood tag file doesn't parse: ${e.javaClass.simpleName}")
            OnDisk.Unreadable
        }
    }

    private sealed interface OnDisk {
        data class Parsed(val book: MoodTagBook) : OnDisk
        data object Absent : OnDisk
        data object Unreadable : OnDisk
    }

    private fun MoodTagsDto.toBook(): MoodTagBook = MoodTagBook(
        tags = tags.distinct().map { name -> MoodTag(name, icons[name].orNullIfBlank(), categories[name].orNullIfBlank()) },
        aliases = aliases.filter { (oldName, name) -> oldName.isNotBlank() && name.isNotBlank() }
    )

    /** Icons and categories follow the tag order, so a reorder rewrites the file in the same order. */
    private fun MoodTagBook.toDto(): MoodTagsDto = MoodTagsDto(
        tags = tags.map { it.name },
        icons = tags.mapNotNull { tag -> tag.icon?.let { tag.name to it } }.toMap(),
        categories = tags.mapNotNull { tag -> tag.category?.let { tag.name to it } }.toMap(),
        aliases = aliases
    )

    private fun String?.orNullIfBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        private const val TAG = "MoodTagRepository"
        const val TAGS_PATH = "10_Journal/data/config/mood_tags.json"

        /** The Mood Meter's words as the owner set them (15.0's MW), beside the tags. */
        const val WORDS_PATH = "10_Journal/data/config/mood_meter_words.json"

        /** Seed list — mirrors the tags that were previously hardcoded in the check-in sheet. */
        val DEFAULT_TAGS: List<String> = listOf(
            "Coding", "Working", "Gaming", "Chilling",
            "Solo", "Family", "Friends",
            "Home", "Work", "Out"
        )

        private fun defaultTags(): List<MoodTag> = DEFAULT_TAGS.map { MoodTag(it) }
    }
}
