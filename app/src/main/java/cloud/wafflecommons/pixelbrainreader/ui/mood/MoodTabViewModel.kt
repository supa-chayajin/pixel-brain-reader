package cloud.wafflecommons.pixelbrainreader.ui.mood

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.DayBand
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodBands
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDay
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDays
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagEdits
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.inject.Inject

/** The calendar's three sizes (MD8): the week strip, the month and the year, opened in place. */
enum class MoodCalendarMode { WEEK, MONTH, YEAR }

/** A day on the calendar: its average (each day first, MD16), its check-ins, its band (MD6) and its dot. */
@Immutable
data class MoodDayView(val date: LocalDate, val average: Double, val count: Int, val band: DayBand, val hadLow: Boolean)

@Immutable
data class MoodTabState(
    val today: LocalDate,
    /** The chosen day; today until another is picked, and it follows midnight while it is today. */
    val selected: LocalDate,
    val loading: Boolean = true,
    val readOnly: Boolean = VaultWriteGate.readOnly,
    val days: Map<LocalDate, MoodDayView> = emptyMap(),
    val firstDay: LocalDate? = null,
    /** The chosen day's check-ins, newest first; the pending deletes left out. */
    val entries: List<MoodEntry> = emptyList(),
    /** The chosen day's tags through the mapping with their check-in counts, by category (MoodTagLook.byCategory). */
    val dayTags: List<Pair<String, Int>> = emptyList(),
    val mode: MoodCalendarMode = MoodCalendarMode.WEEK,
    val month: YearMonth,
    val year: Int,
    val highlightTag: String? = null,
    val highlightDays: Set<LocalDate> = emptySet(),
    val emojiSet: MoodEmojiSet = MoodEmojiSets.DEFAULT,
    val words: MoodScoreWords = MoodScoreWords.DEFAULT,
    val book: MoodTagBook = MoodTagBook()
) {
    val day: MoodDayView? get() = days[selected]
    val todayDay: MoodDayView? get() = days[today]
    val weekCount: Int get() = MoodCalendarMath.weekCount(firstDay, today)
}

/** The check-in sheet the tab has open (a StateFlow, so a rotation keeps it; saved, so the process's death does too). */
sealed interface MoodSheet {
    data class New(val date: LocalDate, val score: Int?) : MoodSheet
    data class Edit(val date: LocalDate, val entry: MoodEntry) : MoodSheet

    /**
     * MD18: while screen-share safe hides the page, only a new check-in's sheet shows (it holds no
     * figure); an Edit sheet, with a check-in's face, tags and note, waits closed until it is off.
     */
    fun shownWhile(healthHidden: Boolean): Boolean = !healthHidden || this is New
}

/** A line for the tab's snackbar, with its Undo when it has one. */
data class MoodMessage(val text: String, val undo: MoodUndo? = null)

/** Every delete whose Undo is still offered, in the order they were made (one or more). */
sealed interface MoodUndo {
    data class Restore(val items: List<Pair<LocalDate, MoodEntry>>) : MoodUndo
}

/**
 * The Mood tab (13.5, MD1–MD9): the days, the calendar, the chosen day's check-ins, the sheet and
 * the writes. Every mood write runs in this process and goes through Room, which re-emits (the
 * sheet, the tab, the widget, the evening check-in, a sync's reconcile), so the page follows
 * without `foregroundEvents`; [AppClock.today] covers midnight, a time change and a zone change.
 * A check-in from the tab earns no XP (MD20). The page's choices and its open sheet are kept in
 * [savedState]: when the system kills the process, the NavHost brings the tab back with its pager's
 * page and the sheet's draft, which wait for the same day and an equal sheet.
 */
@HiltViewModel
class MoodTabViewModel @Inject constructor(
    private val moodRepository: MoodRepository,
    private val moodTagRepository: MoodTagRepository,
    gamificationPreferences: GamificationPreferences,
    private val syncOrchestrator: SyncOrchestrator,
    private val appClock: AppClock,
    private val savedState: SavedStateHandle
) : ViewModel() {

    /** What the page chose: null [TabUi.selectedDay] is today, so the page follows midnight. */
    private data class TabUi(
        val selectedDay: LocalDate? = null,
        val mode: MoodCalendarMode = MoodCalendarMode.WEEK,
        val month: YearMonth? = null,
        val year: Int? = null,
        val highlight: String? = null,
        /** "<date>/<row key>" of the deletes not read back yet: their rows leave at once. */
        val pending: Set<String> = emptySet()
    )

    /** The rows as the page reads them, built once per change of the rows or the tag book (off the main thread). */
    private class Derived(
        val rows: List<MoodEntity>,
        val book: MoodTagBook,
        val days: Map<LocalDate, MoodDay>,
        val views: Map<LocalDate, MoodDayView>,
        val firstDay: LocalDate?,
        val rowsByDate: Map<String, List<MoodEntity>>
    ) {
        /** The days whose check-ins carry [tag], through the mapping. */
        fun daysHolding(tag: String): Set<LocalDate> {
            val name = book.resolve(tag)
            return days.filterValues { day -> day.checkIns.any { name in it.tags } }.keys
        }

        companion object {
            fun of(rows: List<MoodEntity>, book: MoodTagBook): Derived {
                val days = MoodDays.of(rows, book)
                val bands = MoodBands.of(days.mapValues { it.value.average })
                val views = days.mapValues { (date, day) ->
                    MoodDayView(date, day.average, day.count, bands[date] ?: DayBand.UNKNOWN, day.hadLow)
                }
                // The DAO's order (newest first, the later of two same-minute check-ins first) is kept by groupBy.
                return Derived(rows, book, days, views, days.keys.minOrNull(), rows.groupBy { it.date })
            }
        }
    }

    private val ui = MutableStateFlow(restoredUi(appClock.today.value))

    /** The Edit sheet open when the process died (its day and row key), until the first rows are read. */
    @Volatile
    private var restoringEdit: Pair<LocalDate, String>? = savedEdit()

    private val _sheet = MutableStateFlow(savedNew())
    val sheet: StateFlow<MoodSheet?> = _sheet.asStateFlow()

    private val _messages = Channel<MoodMessage>(Channel.BUFFERED)
    val messages: Flow<MoodMessage> = _messages.receiveAsFlow()

    val syncState: StateFlow<SyncState> = syncOrchestrator.syncState

    /** The batch whose Undo is on screen or queued. Touched on the main thread only. */
    private var openUndo: MoodUndo.Restore? = null

    /** The last rows read, for the actions that need the first day or a tag's days. */
    @Volatile
    private var lastDerived: Derived? = null

    private val book: Flow<MoodTagBook> =
        combine(moodTagRepository.tags, moodTagRepository.aliases) { tags, aliases -> MoodTagBook(tags, aliases) }

    private val derived: Flow<Derived> = combine(moodRepository.getMoodFlow(), book) { rows, tagBook -> Derived.of(rows, tagBook) }
        .flowOn(Dispatchers.Default)
        .onEach { read ->
            lastDerived = read
            forgetReadBack(read)
            restoreEdit(read)
        }

    private val look: Flow<Pair<MoodEmojiSet, MoodScoreWords>> =
        combine(gamificationPreferences.moodEmojiSetFlow, gamificationPreferences.moodScoreWordsFlow) { set, words -> set to words }

    val state: StateFlow<MoodTabState> =
        combine(derived, moodRepository.scanned, look, appClock.today, ui) { read, scanned, appearance, today, chosen ->
            build(read, scanned, appearance.first, appearance.second, today, chosen)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialState(appClock.today.value))

    init {
        viewModelScope.launch { moodTagRepository.ensureLoaded() }
        // Written on the main thread only, as each choice settles.
        viewModelScope.launch { ui.collect { saveUi(it) } }
        viewModelScope.launch { _sheet.collect { saveSheet(it) } }
    }

    // --- The calendar ---

    /** Ignored unless the calendar can pick it (not after today, not before its first day). Today follows midnight. */
    fun select(date: LocalDate) {
        val today = appClock.today.value
        if (!MoodCalendarMath.canPick(date, lastDerived?.firstDay, today)) return
        ui.update { it.copy(selectedDay = date.takeIf { day -> day != today }) }
    }

    /** A swipe of the strip: the same weekday in that week, clamped to today. */
    fun showWeek(page: Int) {
        val today = appClock.today.value
        val first = lastDerived?.firstDay
        ui.update { current ->
            val day = MoodCalendarMath.sameWeekday(page, current.selectedDay ?: today, first, today)
            current.copy(selectedDay = day.takeIf { it != today })
        }
    }

    /** MONTH from WEEK opens the chosen day's month; YEAR opens the shown month's year. */
    fun setMode(mode: MoodCalendarMode) {
        val today = appClock.today.value
        val first = lastDerived?.firstDay
        ui.update { current ->
            val selected = current.selectedDay ?: today
            when (mode) {
                MoodCalendarMode.WEEK -> current.copy(mode = MoodCalendarMode.WEEK)
                MoodCalendarMode.MONTH -> {
                    val month = if (current.mode == MoodCalendarMode.YEAR) {
                        YearMonth.of(current.year ?: selected.year, selected.monthValue)
                    } else {
                        YearMonth.from(selected)
                    }
                    current.copy(mode = MoodCalendarMode.MONTH, month = clampMonth(month, first, today))
                }
                MoodCalendarMode.YEAR -> {
                    val year = if (current.mode == MoodCalendarMode.MONTH) (current.month ?: YearMonth.from(selected)).year else selected.year
                    current.copy(mode = MoodCalendarMode.YEAR, year = clampYear(year, first, today))
                }
            }
        }
    }

    /** Within [firstDay's month, today's month]. */
    fun stepMonth(by: Int) {
        val today = appClock.today.value
        val first = lastDerived?.firstDay
        ui.update { current ->
            val shown = current.month ?: YearMonth.from(current.selectedDay ?: today)
            current.copy(month = clampMonth(shown.plusMonths(by.toLong()), first, today))
        }
    }

    /** Within [firstDay's year, today's year]. */
    fun stepYear(by: Int) {
        val today = appClock.today.value
        val first = lastDerived?.firstDay
        ui.update { current ->
            val shown = current.year ?: (current.selectedDay ?: today).year
            current.copy(year = clampYear(shown + by, first, today))
        }
    }

    /** A year row's label: MONTH on it. */
    fun showMonth(month: YearMonth) {
        val today = appClock.today.value
        val first = lastDerived?.firstDay
        ui.update { it.copy(mode = MoodCalendarMode.MONTH, month = clampMonth(month, first, today)) }
    }

    fun goToday() {
        ui.update { it.copy(selectedDay = null, month = null, year = null) }
    }

    /** Shows [tag]'s days on the calendar (MD10, MD11); null clears. WEEK → MONTH on the latest day holding it. */
    fun highlight(tag: String?) {
        if (tag == null) {
            ui.update { it.copy(highlight = null) }
            return
        }
        val latest = lastDerived?.daysHolding(tag)?.maxOrNull()
        val today = appClock.today.value
        ui.update { current ->
            if (current.mode != MoodCalendarMode.WEEK) {
                current.copy(highlight = tag)
            } else {
                current.copy(
                    highlight = tag,
                    mode = MoodCalendarMode.MONTH,
                    month = YearMonth.from(latest ?: current.selectedDay ?: today)
                )
            }
        }
    }

    /** Pull to refresh starts a sync (default 12): a read-only device pulls too. */
    fun refresh() {
        syncOrchestrator.requestSync(force = true)
    }

    // --- The sheet ---

    fun openNew(date: LocalDate, score: Int?) {
        if (VaultWriteGate.refuses()) return
        _sheet.value = MoodSheet.New(date, score)
    }

    fun openEdit(date: LocalDate, entry: MoodEntry) {
        if (VaultWriteGate.refuses()) return
        _sheet.value = MoodSheet.Edit(date, entry)
    }

    fun closeSheet() {
        _sheet.value = null
    }

    /** The open sheet's Save: New → addEntry, Edit → updateEntry. No XP (MD20). */
    fun save(draft: MoodCheckInDraft) {
        if (VaultWriteGate.refuses()) return
        val sheet = _sheet.value ?: return
        val shown = state.value
        viewModelScope.launch {
            when (sheet) {
                is MoodSheet.New -> saveNew(draft, shown.emojiSet)
                is MoodSheet.Edit -> saveEdit(sheet, draft, shown.book)
            }
        }
    }

    private suspend fun saveNew(draft: MoodCheckInDraft, emojiSet: MoodEmojiSet) {
        // The moment is taken at Save while the chip says Now (MD17).
        val at = draft.at ?: LocalDateTime.now()
        if (at.isAfter(LocalDateTime.now())) {
            send(MoodMessage("Pick a time that has passed"))
            return
        }
        val entry = MoodEntry(
            time = at.format(TIME),
            score = draft.score,
            label = emojiSet.forScore(draft.score),
            activities = draft.activities,
            note = draft.note.ifBlank { null },
            // The Mood Meter's part (v14, MM3): the writer keeps what the rules allow.
            energy = draft.meter?.energy?.key,
            quadrant = draft.meter?.quadrant?.key,
            feelings = draft.meter?.feelings.orEmpty()
        )
        try {
            moodRepository.addEntry(at.toLocalDate(), entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "A check-in couldn't be saved: ${e.javaClass.simpleName}")
            send(MoodMessage("Couldn't save the check-in"))
            return
        }
        // The saved check-in's day becomes the chosen day.
        val day = at.toLocalDate()
        val today = appClock.today.value
        ui.update { current ->
            current.copy(
                selectedDay = day.takeIf { it != today },
                month = if (current.mode == MoodCalendarMode.MONTH) YearMonth.from(day) else current.month,
                year = if (current.mode == MoodCalendarMode.YEAR) day.year else current.year
            )
        }
        send(MoodMessage("Check-in saved"))
    }

    private suspend fun saveEdit(sheet: MoodSheet.Edit, draft: MoodCheckInDraft, book: MoodTagBook) {
        // The day file keeps the names a check-in was saved with (MD13).
        val activities = MoodTagEdits.written(sheet.entry.activities, draft.activities, book)
        // The Mood Meter's part only when one of its pages changed it (null keeps the file's: MM1's review).
        when (moodRepository.updateEntry(sheet.date, sheet.entry, draft.score, activities, draft.note, draft.meter)) {
            is MoodWrite.Done -> send(MoodMessage("Check-in updated"))
            MoodWrite.Changed -> send(MoodMessage(CHANGED))
            MoodWrite.Failed -> send(MoodMessage("Couldn't save the check-in"))
            MoodWrite.ReadOnly -> Unit
        }
    }

    // --- Delete and Undo (MD4) ---

    /** Optimistic: the row leaves at once, then the delete; a delete while an Undo is offered joins its batch. */
    fun delete(date: LocalDate, entry: MoodEntry) {
        if (VaultWriteGate.refuses()) return
        val key = pendingKey(date, entry.key)
        ui.update { it.copy(pending = it.pending + key) }
        viewModelScope.launch {
            when (val result = moodRepository.deleteEntry(date, entry)) {
                is MoodWrite.Done -> {
                    // The shown row's key (the one in the pending set); the id and position are the file's, for the restore.
                    val batch = openUndo?.items.orEmpty() + (date to result.entry.copy(key = entry.key))
                    val undo = MoodUndo.Restore(batch)
                    openUndo = undo
                    val text = if (batch.size == 1) "Check-in deleted" else "${batch.size} check-ins deleted"
                    send(MoodMessage(text, undo))
                }
                MoodWrite.Changed -> {
                    forget(key)
                    send(MoodMessage(CHANGED))
                }
                MoodWrite.Failed -> {
                    forget(key)
                    send(MoodMessage("Couldn't delete the check-in"))
                }
                // The gate shows its own line.
                MoodWrite.ReadOnly -> forget(key)
            }
        }
    }

    /** Brings a batch back, the last delete first: each restore puts its entry back where it was when deleted. */
    fun undo(undo: MoodUndo) {
        if (VaultWriteGate.refuses()) return
        if (openUndo === undo) openUndo = null
        val items = when (undo) {
            is MoodUndo.Restore -> undo.items
        }
        // A restored check-in shows again even when Room delivers the delete and the restore in one emission.
        val keys = items.flatMap { (date, entry) -> listOf(pendingKey(date, entry.key), pendingKey(date, entry.id)) }.toSet()
        ui.update { it.copy(pending = it.pending - keys) }
        viewModelScope.launch {
            var failed = 0
            items.asReversed().forEach { (date, entry) ->
                when (moodRepository.restoreEntry(date, entry)) {
                    is MoodWrite.Done, MoodWrite.ReadOnly -> Unit
                    MoodWrite.Changed, MoodWrite.Failed -> failed++
                }
            }
            if (failed > 0) {
                send(MoodMessage(if (failed == 1) "Couldn't bring the check-in back" else "Couldn't bring $failed check-ins back"))
            }
        }
    }

    /** Its snackbar ended without Undo: the batch is forgotten only while it is still the current one. */
    fun undoGone(undo: MoodUndo) {
        if (openUndo === undo) openUndo = null
    }

    // --- What outlives the process ---

    /** The choices saved before the process died; a saved day that is no longer in the past is today again. */
    private fun restoredUi(today: LocalDate): TabUi = TabUi(
        selectedDay = savedState.get<String>(KEY_DAY)?.let(::dateOrNull)?.takeIf { it.isBefore(today) },
        mode = savedState.get<String>(KEY_MODE)?.let { name -> MoodCalendarMode.entries.firstOrNull { it.name == name } }
            ?: MoodCalendarMode.WEEK,
        month = savedState.get<String>(KEY_MONTH)?.let(::monthOrNull),
        year = savedState.get<Int>(KEY_YEAR),
        highlight = savedState.get<String>(KEY_HIGHLIGHT)
    )

    /** The pending deletes are never saved: their rows are read again. */
    private fun saveUi(chosen: TabUi) {
        savedState[KEY_DAY] = chosen.selectedDay?.toString()
        savedState[KEY_MODE] = chosen.mode.name
        savedState[KEY_MONTH] = chosen.month?.toString()
        savedState[KEY_YEAR] = chosen.year
        savedState[KEY_HIGHLIGHT] = chosen.highlight
    }

    /** A new check-in's sheet as it was saved: rebuilt at once (an equal sheet gets its draft back). */
    private fun savedNew(): MoodSheet? {
        if (VaultWriteGate.readOnly || savedState.get<String>(KEY_SHEET) != SHEET_NEW) return null
        val date = savedState.get<String>(KEY_SHEET_DATE)?.let(::dateOrNull) ?: return null
        return MoodSheet.New(date, savedState.get<Int>(KEY_SHEET_SCORE))
    }

    /** An Edit sheet as it was saved: its check-in is looked up in the first rows read ([restoreEdit]). */
    private fun savedEdit(): Pair<LocalDate, String>? {
        if (VaultWriteGate.readOnly || savedState.get<String>(KEY_SHEET) != SHEET_EDIT) return null
        val date = savedState.get<String>(KEY_SHEET_DATE)?.let(::dateOrNull) ?: return null
        val key = savedState.get<String>(KEY_SHEET_ENTRY)?.takeIf { it.isNotEmpty() } ?: return null
        return date to key
    }

    /** The saved Edit sheet opens again on its check-in as read now; a check-in that is gone leaves it closed. */
    private fun restoreEdit(read: Derived) {
        val (date, key) = restoringEdit ?: return
        restoringEdit = null
        val row = read.rowsByDate[date.toString()]?.firstOrNull { it.entryKey == key } ?: return
        _sheet.compareAndSet(null, MoodSheet.Edit(date, MoodRows.toEntry(row)))
    }

    private fun saveSheet(sheet: MoodSheet?) {
        savedState[KEY_SHEET] = when (sheet) {
            null -> null
            is MoodSheet.New -> SHEET_NEW
            is MoodSheet.Edit -> SHEET_EDIT
        }
        savedState[KEY_SHEET_DATE] = when (sheet) {
            null -> null
            is MoodSheet.New -> sheet.date.toString()
            is MoodSheet.Edit -> sheet.date.toString()
        }
        savedState[KEY_SHEET_SCORE] = (sheet as? MoodSheet.New)?.score
        savedState[KEY_SHEET_ENTRY] = (sheet as? MoodSheet.Edit)?.entry?.key
    }

    // --- Helpers ---

    private fun send(message: MoodMessage) {
        _messages.trySend(message)
    }

    private fun forget(key: String) {
        ui.update { it.copy(pending = it.pending - key) }
    }

    /** A pending key is forgotten once the rows no longer hold it. */
    private fun forgetReadBack(read: Derived) {
        ui.update { current ->
            if (current.pending.isEmpty()) return@update current
            val kept = current.pending.filterTo(HashSet()) { key ->
                val date = key.substringBefore('/')
                val rowKey = key.substringAfter('/')
                read.rowsByDate[date].orEmpty().any { it.entryKey == rowKey }
            }
            if (kept.size == current.pending.size) current else current.copy(pending = kept)
        }
    }

    private fun build(read: Derived, scanned: Boolean, set: MoodEmojiSet, words: MoodScoreWords, today: LocalDate, chosen: TabUi): MoodTabState {
        val selected = chosen.selectedDay ?: today
        val entries = read.rowsByDate[selected.toString()].orEmpty()
            .map(MoodRows::toEntry)
            .filter { pendingKey(selected, it.key) !in chosen.pending }
        // Each check-in counts once per name it resolves to.
        val counts = LinkedHashMap<String, Int>()
        entries.forEach { entry ->
            entry.activities.filter { it.isNotBlank() }.map(read.book::resolve).distinct().forEach { name ->
                counts[name] = (counts[name] ?: 0) + 1
            }
        }
        val dayTags = MoodTagLook.byCategory(counts.keys.toList(), read.book).map { it to (counts[it] ?: 0) }
        return MoodTabState(
            today = today,
            selected = selected,
            // An empty table before this process's first scan is "not read yet" (§2.4), never "no check-in".
            loading = read.rows.isEmpty() && !scanned,
            readOnly = VaultWriteGate.readOnly,
            days = read.views,
            firstDay = read.firstDay,
            entries = entries,
            dayTags = dayTags,
            mode = chosen.mode,
            month = chosen.month ?: YearMonth.from(selected),
            year = chosen.year ?: selected.year,
            highlightTag = chosen.highlight,
            highlightDays = chosen.highlight?.let { read.daysHolding(it) } ?: emptySet(),
            emojiSet = set,
            words = words,
            book = read.book
        )
    }

    private fun clampMonth(month: YearMonth, first: LocalDate?, today: LocalDate): YearMonth {
        val earliest = YearMonth.from(MoodCalendarMath.start(first, today))
        val latest = YearMonth.from(today)
        return when {
            month.isBefore(earliest) -> earliest
            month.isAfter(latest) -> latest
            else -> month
        }
    }

    private fun clampYear(year: Int, first: LocalDate?, today: LocalDate): Int =
        year.coerceIn(MoodCalendarMath.start(first, today).year, today.year)

    private companion object {
        const val TAG = "MoodTabViewModel"
        const val CHANGED = "This check-in changed. Pull to refresh."
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        // The saved state's keys (the process's own, never written to the vault or the preferences).
        const val KEY_DAY = "mood_tab_day"
        const val KEY_MODE = "mood_tab_mode"
        const val KEY_MONTH = "mood_tab_month"
        const val KEY_YEAR = "mood_tab_year"
        const val KEY_HIGHLIGHT = "mood_tab_highlight"
        const val KEY_SHEET = "mood_tab_sheet"
        const val KEY_SHEET_DATE = "mood_tab_sheet_date"
        const val KEY_SHEET_SCORE = "mood_tab_sheet_score"
        const val KEY_SHEET_ENTRY = "mood_tab_sheet_entry"
        const val SHEET_NEW = "new"
        const val SHEET_EDIT = "edit"

        fun pendingKey(date: LocalDate, key: String): String = "$date/$key"

        fun dateOrNull(text: String): LocalDate? = try {
            LocalDate.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }

        fun monthOrNull(text: String): YearMonth? = try {
            YearMonth.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }

        fun initialState(today: LocalDate) = MoodTabState(
            today = today,
            selected = today,
            month = YearMonth.from(today),
            year = today.year
        )
    }
}
