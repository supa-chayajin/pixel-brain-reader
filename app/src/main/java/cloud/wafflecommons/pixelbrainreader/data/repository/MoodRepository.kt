package cloud.wafflecommons.pixelbrainreader.data.repository

import android.util.Log
import androidx.room.withTransaction
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.AppDatabase
import cloud.wafflecommons.pixelbrainreader.data.local.dao.MoodDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDayEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryMatch
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFiles
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One check-in (Domain).
 */
data class MoodEntry(
    val time: String,
    val score: Int,
    val label: String,
    val activities: List<String>,
    val note: String? = null,
    /** MD5: the id in its day file; "" for a new entry (the write gives it one) or one its file lacks. */
    val id: String = "",
    /** Its Room key in its day (MoodEntryIds.rowKeys): the LazyColumn key; "" for a new entry. */
    val key: String = "",
    /** Its index in the day file as written; -1 for a new entry. */
    val position: Int = -1,
    /** v14 (MM1): the energy's key as written (`MoodEnergy`); null when skipped. */
    val energy: String? = null,
    /** v14: the quadrant picked between two or more, as written; null when derived or skipped (`MoodMeter.quadrantOf`). */
    val quadrant: String? = null,
    /** v14: the feelings words' keys as written; empty when skipped. */
    val feelings: List<String> = emptyList()
)

/**
 * Summary statistics for a daily mood log. [mainEmoji] is the face of the average in the device's
 * mood emoji set, so it follows a change of set.
 */
data class MoodSummary(
    val averageScore: Double,
    val mainEmoji: String
)

/**
 * Container for daily mood data stored as JSON.
 */
data class DailyMoodData(
    val date: String,
    val entries: List<MoodEntry>,
    val summary: MoodSummary
)

// --- DTOs (Internal Serialization): 10_Journal/data/health/mood/<yyyy-MM-dd>.json ---

/**
 * One check-in in its day file. [id] (13.5, MD5): 8 lowercase hex characters, assigned by every write.
 * Then the Mood Meter's part (v14, MM1), each field left out of the file when skipped, so a check-in
 * without it is written as before: [energy] (a `MoodEnergy` key), [quadrant] (a `MoodQuadrant` key,
 * only a pick between quadrants) and [feelings] (the words' keys). A value this version doesn't know
 * survives an Undo and any fix made without a Mood Meter choice.
 */
@Serializable
data class MoodEntryDto(
    val time: String,
    val score: Int,
    val label: String,
    val activities: List<String> = emptyList(),
    val note: String? = null,
    val id: String? = null,
    val energy: String? = null,
    val quadrant: String? = null,
    val feelings: List<String> = emptyList()
)

@Serializable
data class MoodSummaryDto(
    val averageScore: Double,
    val mainEmoji: String
)

/**
 * A day's file. A day whose last check-in was deleted is `{"date": …, "entries": []}`: [entries] is
 * always written (kotlinx omits a value equal to its default), and [summary] is null and omitted
 * (there is no average of nothing).
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DailyMoodDataDto(
    val date: String = "",
    @EncodeDefault val entries: List<MoodEntryDto> = emptyList(),
    val summary: MoodSummaryDto? = null
)

/**
 * A quick log's check-in (v14, MM4): as its day file holds it, with its id and place, and whether this
 * tap wrote it (false: a same-minute, same-face repeat was already there, and that one is [entry]).
 */
data class QuickCheckIn(val entry: MoodEntry, val written: Boolean)

/** What an edit did (13.5). */
sealed interface MoodWrite {
    /** Written. [entry] is the check-in as the file now holds it; for a delete, as it was (its id and position: Undo). */
    data class Done(val entry: MoodEntry) : MoodWrite

    /** The check-in isn't in its day file as shown any more (a sync, the widget): nothing written. */
    data object Changed : MoodWrite

    data object ReadOnly : MoodWrite

    /** The day file couldn't be read or written. */
    data object Failed : MoodWrite
}

/**
 * The check-ins: the vault's day files are the source of truth, Room's `moods` table their index.
 *
 * Every write runs one sequence under [writeMutex], on IO: read the day's file from disk first,
 * apply the pure edit, give the day's entries their ids, write the file with its summary, then swap
 * the day's Room rows in one transaction. After the lock the widgets and the snapshot are refreshed
 * and a push is requested. Every writer reaches it: the sheet, the tab and the evening check-in
 * through [addEntry], the widget through [addEntryUnlessRepeated], fixes and deletes through
 * [updateEntry], [deleteEntry] and [restoreEntry].
 */
@Singleton
class MoodRepository @Inject constructor(
    private val fileRepository: FileRepository,
    private val moodDao: MoodDao,
    private val database: AppDatabase,
    private val pushScheduler: VaultPushScheduler,
    private val widgetUpdateManager: WidgetUpdateManager,
    private val gamificationPreferences: GamificationPreferences
) {
    // coerceInputValues: a `null` written for a list (`"feelings": null`, `"activities": null`, by a
    // desktop tool) reads as the empty list instead of making the whole day unreadable (MM7's review).
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
        coerceInputValues = true
    }

    /** Serializes read-modify-write of a day's JSON file (app + widget taps can race), and the scan. */
    private val writeMutex = Mutex()

    private val _scanned = MutableStateFlow(false)

    /**
     * True once this process's first scan of the day files has ended, whatever its outcome (13.5).
     * Before it an empty table means "not read yet" (the first start after the v34 rebuild), never
     * "no check-in".
     */
    val scanned: StateFlow<Boolean> = _scanned.asStateFlow()

    // SSOT: Room Database
    fun getMoodFlow(): Flow<List<MoodEntity>> {
        return moodDao.getAllMoods()
    }

    /** Moods for an inclusive date range — cheaper than streaming the whole table. */
    fun getMoodsBetween(start: LocalDate, end: LocalDate): Flow<List<MoodEntity>> =
        moodDao.getMoodsBetween(start.toString(), end.toString())

    /**
     * The reconcile: the day files into Room, writing nothing while the vault is unchanged.
     *
     * Only the folder's direct children named `yyyy-MM-dd.json` are days ([MoodFiles.dateOf]: the
     * legacy `config.json` is skipped, never deleted; a copy in a sub-folder never merges into its
     * day). A day is named by its file, whatever its `date` field says. A file that is blank or
     * doesn't parse is skipped and Room keeps that day's rows; a day of `entries: []` loses its rows,
     * and so does a day whose file is gone (renamed or deleted on the desktop). A missing folder, or
     * one without a day file that reads, changes nothing. Days are compared as sets and only the
     * changed and gone ones are replaced, in one transaction. Runs under the write lock, so a
     * widget's save never interleaves with it. [scanned] turns true however it ends.
     */
    suspend fun syncWithFileSystem() {
        val todayChanged = try {
            withContext(Dispatchers.IO) {
                writeMutex.withLock { reconcile() }
            }
        } finally {
            _scanned.value = true
        }
        // Today's widgets follow at once: after the v34 rebuild, and after a pull on a read-only device.
        if (todayChanged) {
            widgetUpdateManager.triggerUpdate()
            runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
        }
    }

    /** Caller holds [writeMutex]. True when today's rows changed. */
    private suspend fun reconcile(): Boolean {
        // A pull's rebase rewinds the working tree to GitHub's commit before it replays the phone's
        // own: meanwhile a day only an unpushed commit holds is missing. Checked before and after the
        // listing (never under the git lock, which isn't reentrant), so such a day is never cleared.
        val rebasingBefore = rebaseUnderWay()
        val root = fileRepository.getLocalFile(MoodFiles.DIR)
        val files = root.takeIf { it.isDirectory }?.listFiles()
        val midRebase = rebasingBefore || rebaseUnderWay()
        if (files == null) {
            Log.d(TAG, "Mood directory not found")
            return false
        }

        // Phase 1: read + parse every day file OUTSIDE any DB transaction. A day file counts as
        // present before it is read: a blank or unreadable one keeps its day's rows.
        val present = HashSet<String>()
        val parsed = LinkedHashMap<String, List<MoodEntity>>()
        var unreadable = 0
        files.filter { it.isFile }.forEach { file ->
            val date = MoodFiles.dateOf(file.name) ?: return@forEach
            present += date.toString()
            try {
                val content = file.readText()
                if (content.isBlank()) return@forEach
                val data = jsonParser.decodeFromString(DailyMoodDataDto.serializer(), content)
                parsed[date.toString()] = MoodRows.of(date, data.entries)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                unreadable++
                Log.e(TAG, "A mood day file couldn't be read: ${e.javaClass.simpleName}")
            }
        }
        if (unreadable > 0) Log.w(TAG, "Mood scan skipped $unreadable unreadable day file(s)")
        if (parsed.isEmpty()) return false

        // Phase 2: one short transaction for the days that actually changed, and the days whose
        // file is gone (they would otherwise count in every figure for good).
        val existingByDate = moodDao.getAllMoodsOnce().groupBy { it.date }
        val changed = parsed.filter { (date, rows) -> rows.toSet() != existingByDate[date].orEmpty().toSet() }
        val removed = if (midRebase) emptySet() else existingByDate.keys - present
        if (changed.isEmpty() && removed.isEmpty()) return false

        database.withTransaction {
            (changed.keys + removed).chunked(DATE_CHUNK_SIZE).forEach { moodDao.deleteMoodsForDates(it) }
            moodDao.insertMoods(changed.values.flatten())
        }
        Log.d(TAG, "Reconciled moods for ${changed.size} day(s), ${removed.size} day(s) without a file cleared")
        val today = LocalDate.now().toString()
        return today in changed.keys || today in removed
    }

    /** A rebase stopped or running in the vault's clone: its working tree may lack the phone's own days. */
    private fun rebaseUnderWay(): Boolean =
        REBASE_STATE.any { fileRepository.getLocalFile(it).exists() }

    /**
     * Observes mood data for a specific date (Reactive from DB), its summary emoji in the device's
     * mood emoji set (re-emitted when the set changes).
     */
    fun getDailyMood(date: LocalDate): Flow<DailyMoodData?> =
        combine(moodDao.getMood(date.toString()), gamificationPreferences.moodEmojiSetFlow) { entities, emojiSet ->
            if (entities.isNotEmpty()) mapToDomain(entities, date.toString(), emojiSet) else null
        }

    /**
     * Legacy synchronous accessor for Stats
     */
    suspend fun getMood(date: LocalDate): MoodEntry? {
        // Return the LATEST entry for the day based on time
        return getDailyMood(date).first()?.entries?.maxByOrNull { it.time }
    }

    /**
     * Adds a new check-in: appended to its day's file (a same-minute one is kept, never replaced),
     * the day's entries given their ids, then Room's day swapped and an immediate widget refresh.
     * The git push is only REQUESTED (batched in the background). A read-only device is refused by
     * the callers, and behind them by the file write (`ReadOnlyDeviceException`). Throws when the
     * day can't be read or written.
     */
    suspend fun addEntry(date: LocalDate, entry: MoodEntry) {
        add(date, entry, unlessRepeated = false)
    }

    /**
     * The widget's one-tap check-in: [addEntry], unless the day's file, read under the write lock,
     * already holds a check-in of the same minute and score (a double tap, two taps racing): then
     * nothing is written. True when the entry was written.
     */
    suspend fun addEntryUnlessRepeated(date: LocalDate, entry: MoodEntry): Boolean =
        add(date, entry, unlessRepeated = true).written

    /**
     * The quick logs' check-in (v14, MM4: the evening check-in, the Mood widget): [addEntryUnlessRepeated],
     * giving back the check-in as its day file holds it, with its id and place: the one written, or the
     * same-minute, same-face one a repeated tap found there. The energy asked next changes that one
     * ([setEnergy]).
     */
    suspend fun addQuickCheckIn(date: LocalDate, entry: MoodEntry): QuickCheckIn =
        add(date, entry, unlessRepeated = true)

    private suspend fun add(date: LocalDate, entry: MoodEntry, unlessRepeated: Boolean): QuickCheckIn {
        val wrote = WriteFlag()
        try {
            return withContext(Dispatchers.IO) {
                writeMutex.withLock {
                    val path = MoodFiles.path(date)
                    val day = readDay(path, date, moveAsideUnreadable = true)
                        ?: throw IOException("A mood day file couldn't be read")
                    val minute = MoodRows.normalizedTime(entry.time)
                    val repeat = if (unlessRepeated) {
                        day.entries.indexOfFirst { MoodRows.normalizedTime(it.time) == minute && it.score == entry.score }
                    } else {
                        -1
                    }
                    if (repeat >= 0) return@withLock QuickCheckIn(entryAt(date, day.entries, repeat), written = false)
                    val added = MoodDayEdits.newEntry(entry, entry.note.blankToNull())
                    val entries = MoodEntryIds.assign(MoodDayEdits.added(day.entries, added))
                    writeDay(path, date, day, entries, gamificationPreferences.moodEmojiSetFlow.first(), wrote)
                    QuickCheckIn(entryAt(date, entries, entries.lastIndex), written = true)
                }
            }
        } finally {
            if (wrote.done) {
                afterWrite()
                _checkInAdded.tryEmit(Unit)
            }
        }
    }

    private val _checkInAdded = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * A new check-in was written, wherever it came from: the sheet, a widget, the evening check-in or
     * the watch card (13.7: the watch card is posted again). Fixes, deletes and undos don't count.
     */
    val checkInAdded: SharedFlow<Unit> = _checkInAdded.asSharedFlow()

    /**
     * Fixes a shown check-in (MD4): its score, tags and note, and with [meter] its Mood Meter part
     * (v14, MM1: written by `MoodDayEdits.withMeter`; null keeps the part as the file holds it, but for a
     * quadrant the new face derives or rules out: `MoodDayEdits.keptQuadrant`). Its
     * time and id are kept, and its label too while the score is the same. [original] is found in the
     * file as read now ([MoodEntryMatch]); a check-in no longer there is [MoodWrite.Changed]. Nothing
     * changed: Done without a write.
     */
    suspend fun updateEntry(
        date: LocalDate,
        original: MoodEntry,
        score: Int,
        activities: List<String>,
        note: String?,
        meter: MoodMeterChoice? = null
    ): MoodWrite {
        if (VaultWriteGate.refuses()) return MoodWrite.ReadOnly
        return edit { wrote ->
            val path = MoodFiles.path(date)
            val day = readDay(path, date, moveAsideUnreadable = false) ?: return@edit MoodWrite.Failed
            val index = MoodEntryMatch.indexIn(day.entries, original) ?: return@edit MoodWrite.Changed
            val current = day.entries[index]
            val cleanNote = note.blankToNull()
            if (current.score == score && current.activities == activities && current.note.blankToNull() == cleanNote &&
                MoodDayEdits.meterUnchanged(current, score, meter)
            ) {
                return@edit MoodWrite.Done(entryAt(date, day.entries, index))
            }
            val emojiSet = gamificationPreferences.moodEmojiSetFlow.first()
            val label = if (current.score == score) current.label else emojiSet.forScore(score)
            val entries = MoodEntryIds.assign(MoodDayEdits.updated(day.entries, index, score, label, activities, cleanNote, meter))
            writeDay(path, date, day, entries, emojiSet, wrote)
            MoodWrite.Done(entryAt(date, entries, index))
        }
    }

    /**
     * Gives a quick log's check-in its energy (v14, MM4: the evening check-in's second step, the Mood
     * widget's energy row): [original] found in its day file as read now (by its id), its energy set
     * and nothing else chosen anew ([MoodDayEdits.withEnergy]), so a fix made meanwhile in the app keeps
     * its words. A check-in no longer there is [MoodWrite.Changed]; the energy it already has writes
     * nothing.
     */
    suspend fun setEnergy(date: LocalDate, original: MoodEntry, energy: MoodEnergy): MoodWrite {
        if (VaultWriteGate.refuses()) return MoodWrite.ReadOnly
        if (!MoodEntryIds.isValid(original.id)) return MoodWrite.Changed
        return edit { wrote ->
            val path = MoodFiles.path(date)
            val day = readDay(path, date, moveAsideUnreadable = false) ?: return@edit MoodWrite.Failed
            val index = MoodEntryMatch.indexIn(day.entries, original) ?: return@edit MoodWrite.Changed
            val current = day.entries[index]
            val changed = MoodDayEdits.withEnergy(current, energy)
            if (changed == current) return@edit MoodWrite.Done(entryAt(date, day.entries, index))
            val entries = MoodEntryIds.assign(day.entries.mapIndexed { i, entry -> if (i == index) changed else entry })
            writeDay(path, date, day, entries, gamificationPreferences.moodEmojiSetFlow.first(), wrote)
            MoodWrite.Done(entryAt(date, entries, index))
        }
    }

    /**
     * Deletes a shown check-in (MD4). The day's entries get their ids first, so the deleted one has
     * one for Undo: Done holds it as its file held it (its time, tags, note and Mood Meter part as
     * written, not Room's copy), with its id and its position. The day's last check-in leaves `entries: []` and
     * no summary, which clears its rows.
     */
    suspend fun deleteEntry(date: LocalDate, entry: MoodEntry): MoodWrite {
        if (VaultWriteGate.refuses()) return MoodWrite.ReadOnly
        return edit { wrote ->
            val path = MoodFiles.path(date)
            val day = readDay(path, date, moveAsideUnreadable = false) ?: return@edit MoodWrite.Failed
            val index = MoodEntryMatch.indexIn(day.entries, entry) ?: return@edit MoodWrite.Changed
            val withIds = MoodEntryIds.assign(day.entries)
            val raw = withIds[index]
            val removed = entryAt(date, withIds, index).copy(
                time = raw.time,
                activities = raw.activities,
                note = raw.note,
                energy = raw.energy,
                quadrant = raw.quadrant,
                feelings = raw.feelings
            )
            val entries = MoodEntryIds.assign(MoodDayEdits.removed(withIds, index))
            writeDay(path, date, day, entries, gamificationPreferences.moodEmojiSetFlow.first(), wrote)
            MoodWrite.Done(removed)
        }
    }

    /**
     * Undo: writes [entry] back with its id, at the position it had ([MoodEntry.position], clamped).
     * An entry with its id already there is Done without a write (a second Undo).
     */
    suspend fun restoreEntry(date: LocalDate, entry: MoodEntry): MoodWrite {
        if (VaultWriteGate.refuses()) return MoodWrite.ReadOnly
        return edit { wrote ->
            val path = MoodFiles.path(date)
            val day = readDay(path, date, moveAsideUnreadable = true) ?: return@edit MoodWrite.Failed
            val id = entry.id.takeIf { MoodEntryIds.isValid(it) }
            val existing = if (id == null) -1 else day.entries.indexOfFirst { it.id == id }
            if (existing >= 0) return@edit MoodWrite.Done(entryAt(date, day.entries, existing))
            val restored = MoodEntryDto(
                entry.time, entry.score, entry.label, entry.activities, entry.note.blankToNull(), id,
                energy = entry.energy, quadrant = entry.quadrant, feelings = entry.feelings
            )
            val at = entry.position.coerceIn(0, day.entries.size)
            val entries = MoodEntryIds.assign(MoodDayEdits.restored(day.entries, restored, at))
            writeDay(path, date, day, entries, gamificationPreferences.moodEmojiSetFlow.first(), wrote)
            MoodWrite.Done(entryAt(date, entries, at))
        }
    }

    /**
     * Runs a fix, a delete or a restore under the write lock, on IO. Any failure but a cancellation
     * is [MoodWrite.Failed]; a call that wrote its file refreshes the widgets and requests a push.
     */
    private suspend fun edit(block: suspend (WriteFlag) -> MoodWrite): MoodWrite {
        val wrote = WriteFlag()
        val result = try {
            withContext(Dispatchers.IO) {
                writeMutex.withLock { block(wrote) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "A mood edit failed: ${e.javaClass.simpleName}")
            MoodWrite.Failed
        } finally {
            if (wrote.done) afterWrite()
        }
        return result
    }

    /**
     * The day's file as it is on disk now. A missing or blank file is a fresh day; an unreadable one
     * is moved aside ([FileRepository.moveAsideCorrupt], an [IOException] when it can't be: never
     * written over) and read as a fresh day when [moveAsideUnreadable], else null. A failed read
     * throws: a day that couldn't be read is never written over.
     */
    private suspend fun readDay(path: String, date: LocalDate, moveAsideUnreadable: Boolean): DailyMoodDataDto? {
        val content = fileRepository.readFile(path)
        if (content.isNullOrBlank()) return DailyMoodDataDto(date = date.toString())
        return try {
            jsonParser.decodeFromString(DailyMoodDataDto.serializer(), content)
        } catch (e: Exception) {
            if (!moveAsideUnreadable) {
                Log.w(TAG, "A mood day file couldn't be read: ${e.javaClass.simpleName}")
                return null
            }
            fileRepository.moveAsideCorrupt(path)
                ?: throw IOException("An unreadable mood day file could not be preserved", e)
            Log.e(TAG, "An unreadable mood day file was moved aside: ${e.javaClass.simpleName}")
            DailyMoodDataDto(date = date.toString())
        }
    }

    /** Writes the day's file with its summary, then swaps its Room rows. Caller holds [writeMutex]. */
    private suspend fun writeDay(
        path: String,
        date: LocalDate,
        day: DailyMoodDataDto,
        entries: List<MoodEntryDto>,
        emojiSet: MoodEmojiSet,
        wrote: WriteFlag
    ) {
        val data = day.copy(date = date.toString(), entries = entries, summary = MoodDayEdits.summaryOf(entries, emojiSet))
        fileRepository.saveFileLocally(path, jsonParser.encodeToString(DailyMoodDataDto.serializer(), data))
        wrote.done = true
        replaceDay(date, entries)
    }

    /** The day's Room rows, replaced in one transaction ([MoodRows.of] is the only row maker). */
    private suspend fun replaceDay(date: LocalDate, entries: List<MoodEntryDto>) {
        val rows = MoodRows.of(date, entries)
        database.withTransaction {
            moodDao.deleteMoodsForDates(listOf(date.toString()))
            if (rows.isNotEmpty()) moodDao.insertMoods(rows)
        }
    }

    /**
     * triggerUpdate() re-renders the live MoodWidget instantly; scheduleSnapshotUpdate() rebuilds the
     * snapshot so the Companion widget's mood emoji (read from the snapshot) follows too.
     */
    private fun afterWrite() {
        widgetUpdateManager.triggerUpdate()
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
        pushScheduler.requestPush()
    }

    /** The check-in at [index] as Room will show it once [entries] are written. */
    private fun entryAt(date: LocalDate, entries: List<MoodEntryDto>, index: Int): MoodEntry =
        MoodRows.toEntry(MoodRows.of(date, entries)[index])

    // --- Mappers ---

    private fun mapToDomain(entities: List<MoodEntity>, dateIdx: String, emojiSet: MoodEmojiSet): DailyMoodData {
        val entries = entities.map(MoodRows::toEntry)
        val avg = if (entries.isNotEmpty()) entries.map { it.score }.average() else 0.0
        val summary = MoodSummary(avg, emojiSet.forAverage(avg))
        return DailyMoodData(dateIdx, entries, summary)
    }

    private fun String?.blankToNull(): String? = this?.takeIf { it.isNotBlank() }

    /** Set once a call's file is written: the widgets and the push follow even if Room's swap fails. */
    private class WriteFlag {
        @Volatile
        var done = false
    }

    private companion object {
        const val TAG = "MoodRepository"
        const val DATE_CHUNK_SIZE = 500

        /** What JGit keeps in the clone from a rebase's start to its last pick or its abort. */
        val REBASE_STATE = listOf(".git/rebase-merge", ".git/rebase-apply")
    }
}
