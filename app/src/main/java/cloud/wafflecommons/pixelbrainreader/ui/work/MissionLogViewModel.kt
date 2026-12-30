package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraft
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraftPlace
import cloud.wafflecommons.pixelbrainreader.data.work.LogDrafts
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import cloud.wafflecommons.pixelbrainreader.ui.utils.launchToTheEnd
import cloud.wafflecommons.pixelbrainreader.ui.utils.pageOpen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth
import javax.inject.Inject

/** A month of the log, newest first; [error] when it couldn't be read (an encrypted log without the password). */
data class LogMonthState(
    val loading: Boolean = true,
    val entries: List<LogEntry> = emptyList(),
    val error: String? = null
) {
    val offTicketMinutes: Int get() = entries.filter { it.kind == LogKind.OFF_TICKET }.sumOf { it.minutes ?: 0 }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MissionLogViewModel @Inject constructor(
    private val repository: MissionLogRepository,
    modesRepository: ModesRepository,
    private val drafts: LogDrafts
) : ViewModel() {

    val settings: StateFlow<MissionLogSettings> = repository.settings
    val visibility: StateFlow<Visibility> = modesRepository.visibility

    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    private val _filter = MutableStateFlow<LogKind?>(null)
    val filter: StateFlow<LogKind?> = _filter.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    val state: StateFlow<LogMonthState> = combine(_month, repository.changes, repository.settings) { month, _, _ -> month }
        .mapLatest { month ->
            try {
                LogMonthState(loading = false, entries = repository.entries(month).sortedByDescending { it.at })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogMonthState(loading = false, error = e.message ?: "The log couldn't be read.")
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogMonthState())

    init {
        viewModelScope.launch { repository.reloadSettings() }
    }

    fun previousMonth() = _month.update { it.minusMonths(1) }

    fun nextMonth() = _month.update { it.plusMonths(1) }

    fun setFilter(kind: LogKind?) {
        _filter.value = kind
    }

    /** The new entry whose sheet is open, as it was last kept (15.1); null while nothing is typed, or no sheet is open. */
    private var onScreen: LogDrafts.Kept? = null

    /** What the screen shows of work now: the mode may change under an open sheet. */
    private val place: LogDraftPlace get() = LogDraftPlace.of(visibility.value)

    /** The new entry on screen, its sheet drawn again; else the one typed here and never saved, or null. */
    fun unsaved(): LogDraft? {
        onScreen = onScreen ?: drafts.of(place)
        return onScreen?.draft
    }

    /** Keeps the new entry as it is typed. */
    fun typed(draft: LogDraft) {
        onScreen = drafts.keep(onScreen, draft, place)
    }

    /** True while the screen is shared and the new entry on it was typed before: work it shows no more. */
    fun hidesTyped(): Boolean = place.screenShared && onScreen?.places?.contains(place) == false

    /** The new entry's sheet was put away: what was typed waits. */
    fun putAway() {
        onScreen = null
    }

    /** The new entry isn't wanted any more: its Cancel button. */
    fun cancelled() {
        onScreen?.let(drafts::take)
        onScreen = null
    }

    /**
     * Adds [entry], or replaces [original] by it, to the end even if the page closes meanwhile. A new one is
     * no draft from here on, so the next starts blank; it is one again when it couldn't be saved. [say]
     * tells of that once the page has closed.
     */
    fun save(original: LogEntry?, entry: LogEntry, say: (String) -> Unit) {
        val typed = onScreen.takeIf { original == null }
        if (original == null) cancelled()
        launchToTheEnd {
            try {
                if (original == null) repository.add(entry) else repository.update(original, entry)
                _month.value = YearMonth.from(entry.at)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (typed != null) drafts.putBack(typed)
                val line = "Couldn't save the entry: ${e.message}"
                if (pageOpen) _messages.send(line) else say(line)
            }
        }
    }

    fun delete(entry: LogEntry) = run("Couldn't delete the entry") { repository.delete(entry) }

    /** Writes the decision's ADR note, links it from the entry, then hands its path to [open]. */
    fun createDecisionNote(entry: LogEntry, open: (String) -> Unit) = run("Couldn't create the decision note") {
        open(repository.createDecisionNote(entry))
    }

    fun setFolder(folder: String) = run("Couldn't save the settings") {
        repository.updateSettings { it.copy(folder = folder.trim().trim('/')) }
    }

    fun setEncrypted(encrypted: Boolean) = run("Couldn't save the settings") {
        repository.updateSettings { it.copy(encrypted = encrypted) }
    }

    fun addRole(role: String) = run("Couldn't save the settings") {
        repository.updateSettings { s -> if (s.roles.any { it.equals(role, true) }) s else s.copy(roles = s.roles + role.trim()) }
    }

    fun removeRole(role: String) = run("Couldn't save the settings") {
        repository.updateSettings { it.copy(roles = it.roles - role) }
    }

    /** One tap on a template logs it now (E4). */
    fun logTemplate(template: cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) = run("Couldn't save the entry") {
        val entry = LogEntry(
            at = java.time.LocalDateTime.now().withSecond(0).withNano(0),
            kind = template.logKind(),
            text = template.text,
            role = template.role
        )
        repository.add(entry)
        _month.value = YearMonth.from(entry.at)
    }

    /** Keeps an entry as a template, once (E4). */
    fun saveTemplate(template: cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) = run("Couldn't save the settings") {
        repository.updateSettings { s ->
            if (s.templates.any { it.text.equals(template.text, ignoreCase = true) }) s else s.copy(templates = s.templates + template)
        }
    }

    fun removeTemplate(template: cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) = run("Couldn't save the settings") {
        repository.updateSettings { it.copy(templates = it.templates - template) }
    }

    private fun run(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send("$failure: ${e.message}")
            }
        }
    }

    private inline fun <T> MutableStateFlow<T>.update(transform: (T) -> T) {
        value = transform(value)
    }
}
