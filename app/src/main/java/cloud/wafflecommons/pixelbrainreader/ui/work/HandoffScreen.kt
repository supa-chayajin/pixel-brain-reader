@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectFormat
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectSummary
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.components.EmptyHint
import cloud.wafflecommons.pixelbrainreader.ui.components.FormScaffold
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.utils.launchToTheEnd
import cloud.wafflecommons.pixelbrainreader.ui.utils.pageOpen
import cloud.wafflecommons.pixelbrainreader.ui.utils.rememberSay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Where a hand-off composer was opened from: a project or a note's folder, and the text it was given. */
data class HandoffPlace(val root: String?, val given: String)

/** What a composer holds: the project picked, the kind (null for a plain note) and the text. */
data class HandoffDraft(val root: String?, val kind: String?, val text: String)

/**
 * The hand-offs typed and not sent, until they are (15.0): a tap on a tab closes the composer opened over
 * Daily, and what was typed in it finds its place again when it opens from there. In memory only.
 */
@Singleton
class HandoffDrafts @Inject constructor() {
    private val unsent = ConcurrentHashMap<HandoffPlace, HandoffDraft>()

    fun of(place: HandoffPlace): HandoffDraft? = unsent[place]

    /** Keeps [draft]; one with no text of its own (blank, or only what the composer was given) is forgotten. */
    fun keep(place: HandoffPlace, draft: HandoffDraft) {
        if (draft.text.isBlank() || draft.text == DeskHandoffFormat.split(place.given).second) unsent.remove(place) else unsent[place] = draft
    }

    fun sent(place: HandoffPlace) {
        unsent.remove(place)
    }
}

@HiltViewModel
class HandoffViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val handoffRepository: DeskHandoffRepository,
    private val drafts: HandoffDrafts
) : ViewModel() {

    private val _projects = MutableStateFlow<List<ProjectSummary>?>(null)
    /** The visible projects, most recently active first; null while loading. */
    val projects: StateFlow<List<ProjectSummary>?> = _projects.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            _projects.value = try {
                projectRepository.projects()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    /** What was typed at [place] and never sent, or null. */
    fun unsent(place: HandoffPlace): HandoffDraft? = drafts.of(place)

    fun typed(place: HandoffPlace, draft: HandoffDraft) = drafts.keep(place, draft)

    /**
     * Appends the hand-off to the project's `Handoff.md` (read from disk first), then [onSent] if the page
     * is still open; [say] tells of one that couldn't be saved after it closed (15.1).
     */
    fun send(place: HandoffPlace, project: ProjectSummary, kind: String?, text: String, say: (String) -> Unit, onSent: () -> Unit) {
        if (_sending.value || text.isBlank()) return
        _sending.value = true
        launchToTheEnd {
            try {
                handoffRepository.add(project.root, project.title, DeskHandoffFormat.typed(kind, text))
                drafts.sent(place)
                if (pageOpen) onSent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val line = "Couldn't save the hand-off: ${e.message}"
                if (pageOpen) _messages.send(line) else say(line)
            } finally {
                _sending.value = false
            }
        }
    }
}

/** The kinds offered when handing off: English labels over the French prefixes the desktop reads. */
private val KIND_LABELS: List<Pair<String?, String>> =
    listOf<Pair<String?, String>>(null to "Note") + DeskHandoffFormat.KINDS.zip(listOf("Task", "Question", "Decision"))

/**
 * Hand off to desktop (C13), from anywhere: an open note ([initialText] links it), the share
 * sheet, the Projects widget. One line in the chosen project's `Handoff.md`, optionally typed.
 */
@Composable
fun HandoffScreen(
    initialRoot: String?,
    initialText: String,
    onBack: () -> Unit,
    onSent: () -> Unit,
    viewModel: HandoffViewModel = hiltViewModel()
) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val say = rememberSay()
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbarHostState.showSnackbar(it) } }

    val place = remember(initialRoot, initialText) { HandoffPlace(initialRoot?.takeIf { it.isNotBlank() }, initialText) }
    // Typed here before and not sent, else what the composer is given: a text given with its kind
    // ("question: …", from a game's Ask Claude) selects that chip.
    val start = remember(place) {
        viewModel.unsent(place) ?: DeskHandoffFormat.split(initialText).let { (kind, text) -> HandoffDraft(place.root, kind, text) }
    }
    var root by rememberSaveable { mutableStateOf(start.root) }
    var kind by rememberSaveable { mutableStateOf(start.kind) }
    var text by rememberSaveable { mutableStateOf(start.text) }
    LaunchedEffect(root, kind, text) { if (!sending) viewModel.typed(place, HandoffDraft(root, kind, text)) }
    val list = projects
    // The project holding what was given (a note's folder: its sub-project before its parent), else
    // the most recently active one.
    val chosen = list?.let { projects ->
        ProjectFormat.projectFor(projects.map { it.root }, root)?.let { r -> projects.firstOrNull { it.root == r } }
    } ?: list?.firstOrNull()

    FormScaffold(title = "Hand off to desktop", icon = Icons.Rounded.Computer, onBack = onBack, snackbarHostState = snackbarHostState) {
        // A hand-off writes the project's Handoff.md: never from a read-only device (12.15, S2); a
        // second device writes it like the desktop (15.0's SD6).
        val readOnly = VaultWriteGate.readOnlyDevice
        if (readOnly) ReadOnlyNotice()
        when {
            list == null -> EmptyHint("Reading your projects…")
            list.isEmpty() -> EmptyHint("No project to hand off to: a project is a folder under 20_Projects/.")
            else -> {
                SectionCard(title = "Project", icon = Icons.Rounded.Computer, subtitle = "Shown when your next desktop session on it starts.") {
                    list.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.RadioButton) { root = p.root }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = chosen?.root == p.root, onClick = { root = p.root })
                            Text(p.title, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KIND_LABELS.forEach { (value, label) ->
                        FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label) })
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("For your next session") },
                    minLines = 3
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !readOnly && !sending && chosen != null && text.isNotBlank(), shapes = ButtonDefaults.shapes(), onClick = { chosen?.let { viewModel.send(place, it, kind, text, say, onSent) } }) {
                        Text("Hand off")
                    }
                    if (sending) LoadingIndicator(modifier = Modifier.size(24.dp))
                }
                Text(
                    "One line in ${chosen?.name ?: "the project"}'s Handoff.md, pushed with your next batch. " +
                        "A typed hand-off starts with ${DeskHandoffFormat.KINDS.joinToString(", ") { "$it:" }}, which the desktop can group by.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
