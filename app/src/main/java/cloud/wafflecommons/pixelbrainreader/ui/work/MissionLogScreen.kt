package cloud.wafflecommons.pixelbrainreader.ui.work

import cloud.wafflecommons.pixelbrainreader.ui.utils.centeredMaxWidth
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import cloud.wafflecommons.pixelbrainreader.ui.components.switchThumb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraft
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.readOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.PickDateDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.PickTimeDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.RemovableRow
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.components.TextPromptDialog
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import cloud.wafflecommons.pixelbrainreader.ui.utils.DictationListeningDialog
import cloud.wafflecommons.pixelbrainreader.ui.utils.rememberOnDeviceDictation
import cloud.wafflecommons.pixelbrainreader.ui.utils.rememberSay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import androidx.compose.material.icons.rounded.EditNote

internal fun LogKind.icon(): ImageVector = when (this) {
    LogKind.FACT -> Icons.Rounded.Info
    LogKind.DECISION -> Icons.Rounded.Gavel
    LogKind.REQUEST -> Icons.Rounded.MoveToInbox
    LogKind.REFUSAL -> Icons.Rounded.Block
    LogKind.OFF_TICKET -> Icons.Rounded.Timer
}

internal fun durationLabel(minutes: Int): String = if (minutes >= 60) "${minutes / 60}h%02d".format(minutes % 60) else "${minutes}m"

/** When something left unfinished was started: "at 14:05" today, "on 28 Dec 2026 at 14:05" another day. */
internal fun startedLabel(at: LocalDateTime, today: LocalDate): String {
    val time = at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val day = at.toLocalDate()
    return if (day == today) "at $time" else "on ${day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))} at $time"
}

/** The mission log (#1): this month's facts, decisions, requests, refusals and off-ticket time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionLogScreen(
    startWithAdd: Boolean,
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit = {},
    viewModel: MissionLogViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val visibility by viewModel.visibility.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val say = rememberSay()
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbarHostState.showSnackbar(it) } }

    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    // A read-only device reads the log and writes nothing to it (12.15, S2).
    val editable = !VaultWriteGate.readOnly
    var adding by rememberSaveable { mutableStateOf(startWithAdd && editable) }
    var editing by remember { mutableStateOf<LogEntry?>(null) }

    Scaffold(
        topBar = {
            cloud.wafflecommons.pixelbrainreader.ui.components.CortexTopAppBar(
                title = "Mission log",
                icon = Icons.Rounded.EditNote,
                navigationIcon = {
                    CortexIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        },
        floatingActionButton = {
            if (editable) ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("Log") },
                modifier = Modifier.padding(bottom = NavBarClearance)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = NavBarClearance)) }
    ) { padding ->
        if (visibility.hideWork) {
            HiddenWork(visibility.workLabel, editable, Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize().centeredMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = NavBarClearance + 72.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!editable) item(key = "read-only") { ReadOnlyNotice() }
                item(key = "month") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = viewModel::previousMonth, shapes = IconButtonDefaults.shapes()) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        Text(
                            month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale) + " " + month.year,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = viewModel::nextMonth, shapes = IconButtonDefaults.shapes()) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }
                }
                item(key = "summary") { KindFilters(state, filter, viewModel::setFilter) }
                state.error?.let { error ->
                    item(key = "error") {
                        SectionCard(title = "Couldn't read the log", icon = Icons.Rounded.Lock, tint = MaterialTheme.colorScheme.error, subtitle = error)
                    }
                }
                val shown = state.entries.filter { filter == null || it.kind == filter }
                if (!state.loading && shown.isEmpty() && state.error == null) {
                    item(key = "empty") {
                        Text(
                            "Nothing logged this month. Log facts, decisions, requests, refusals and off-ticket time as they happen: they become your evidence report.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
                shown.groupBy { it.at.toLocalDate() }.forEach { (day, entries) ->
                    item(key = "day-$day") {
                        Text(
                            day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    items(entries, key = { "${it.at}|${it.sourceLine}" }) { entry ->
                        EntryRow(entry, onClick = if (editable) {
                            { editing = entry }
                        } else {
                            null
                        })
                    }
                }
                item(key = "settings") { LogSettingsCard(settings, viewModel, editable) }
            }
        }
    }

    if (adding || editing != null) {
        // The screen shared under an open sheet: what it shows of work was typed, or read, before.
        val hidden = remember(visibility.screenShareSafe, editing) { visibility.screenShareSafe && (editing != null || viewModel.hidesTyped()) }
        LogEntrySheet(
            initial = editing,
            hidden = hidden,
            roles = settings.roles,
            onSave = { entry ->
                viewModel.save(editing, entry, say)
                adding = false
                editing = null
            },
            unsaved = viewModel::unsaved,
            onTyped = viewModel::typed,
            onCancel = {
                if (editing == null) viewModel.cancelled()
                adding = false
                editing = null
            },
            onDelete = editing?.let { entry -> { viewModel.delete(entry); editing = null } },
            // A decision already in the log can become an ADR note, linked back from the entry.
            onCreateDecisionNote = editing?.takeIf { it.kind == LogKind.DECISION }?.let { entry ->
                { viewModel.createDecisionNote(entry, onOpenNote); editing = null }
            },
            onDismiss = {
                if (editing == null) viewModel.putAway()
                adding = false
                editing = null
            },
            templates = settings.templates,
            onUseTemplate = { template ->
                viewModel.logTemplate(template)
                viewModel.putAway()
                adding = false
            },
            onSaveTemplate = viewModel::saveTemplate,
            onRemoveTemplate = viewModel::removeTemplate
        )
    }
}

@Composable
private fun HiddenWork(workLabel: String, editable: Boolean, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(16.dp))
        Text("Hidden outside $workLabel mode", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(8.dp))
        Text(
            // A read-only device can't log at all (12.15, S2).
            if (editable) "You can still log something: it is saved without showing the rest." else readOnlyNotice(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KindFilters(state: LogMonthState, filter: LogKind?, onFilter: (LogKind?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LogKind.entries.forEach { kind ->
                val count = state.entries.count { it.kind == kind }
                FilterChip(
                    selected = filter == kind,
                    onClick = { onFilter(if (filter == kind) null else kind) },
                    label = { Text("${kind.label} $count") },
                    leadingIcon = { Icon(kind.icon(), contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }
        }
        if (state.offTicketMinutes > 0) {
            Text(
                "${durationLabel(state.offTicketMinutes)} off-ticket this month",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EntryRow(entry: LogEntry, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(entry.kind.icon(), contentDescription = entry.kind.label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.text, style = MaterialTheme.typography.bodyLarge)
            val meta = listOfNotNull(
                entry.at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                entry.kind.label,
                entry.role,
                entry.status,
                entry.minutes?.let(::durationLabel),
                entry.requester?.let { "asked by $it" },
                entry.decider?.let { "decided by $it" },
                entry.reference
            ) + entry.tags.map { "#$it" }
            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogSettingsCard(settings: MissionLogSettings, viewModel: MissionLogViewModel, editable: Boolean) {
    var editingFolder by remember { mutableStateOf(false) }
    var addingRole by remember { mutableStateOf(false) }
    SectionCard(
        title = "Where the log lives",
        subtitle = if (settings.encrypted) {
            "Encrypted in the private vault (${MissionLogSettings.ENCRYPTED_FOLDER}), one file per month. Not searchable, never sent to the AI."
        } else {
            "${settings.folder}, one markdown file per month. Put it in a work folder so Modes hides it."
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Encrypt the log", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = settings.encrypted, thumbContent = switchThumb(settings.encrypted), onCheckedChange = viewModel::setEncrypted, enabled = editable)
        }
        if (!settings.encrypted && editable) {
            TextButton(onClick = { editingFolder = true }, shapes = ButtonDefaults.shapes()) { Text("Change folder") }
        }
        Text("Earlier months stay where they were written.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Roles", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (editable) TextButton(onClick = { addingRole = true }, shapes = ButtonDefaults.shapes()) { Text("Add") }
        }
        settings.roles.forEach { role ->
            RemovableRow(title = role, subtitle = null, onRemove = if (editable) {
                { viewModel.removeRole(role) }
            } else {
                null
            })
        }
    }
    if (editingFolder) {
        TextPromptDialog(
            title = "Log folder",
            label = "Vault folder",
            initial = settings.folder,
            onConfirm = { folder -> viewModel.setFolder(folder); editingFolder = false },
            onDismiss = { editingFolder = false }
        )
    }
    if (addingRole) {
        TextPromptDialog(
            title = "Role",
            label = "A hat you wear, e.g. Lead",
            confirmLabel = "Add",
            onConfirm = { role -> viewModel.addRole(role); addingRole = false },
            onDismiss = { addingRole = false }
        )
    }
}

/**
 * Capture or edit one entry. Dictation stays on the device: this is work content. A new entry opens where it
 * was left ([unsaved]) and is kept at each change ([onTyped]) until it is saved, emptied or cancelled (15.1);
 * swiping the sheet away keeps it. [hidden]: the screen was shared meanwhile, the sheet shows nothing until it
 * isn't any more.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LogEntrySheet(
    initial: LogEntry?,
    roles: List<String>,
    onSave: (LogEntry) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    hidden: Boolean = false,
    unsaved: () -> LogDraft? = { null },
    onTyped: (LogDraft) -> Unit = {},
    onCancel: () -> Unit = onDismiss,
    onCreateDecisionNote: (() -> Unit)? = null,
    /** Frequent entries (E4): one tap logs one, a long-press removes it. */
    templates: List<cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate> = emptyList(),
    onUseTemplate: (cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) -> Unit = {},
    onSaveTemplate: ((cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) -> Unit)? = null,
    onRemoveTemplate: (cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate) -> Unit = {}
) {
    val context = LocalContext.current
    val left = remember { if (initial == null) unsaved() else null }
    val start = remember { initial?.let { LogDraft.of(it) } ?: left ?: LogDraft(at = LocalDateTime.now().withSecond(0).withNano(0)) }
    var kind by remember { mutableStateOf(start.kind) }
    var text by remember { mutableStateOf(start.text) }
    var role by remember { mutableStateOf(start.role) }
    var status by remember { mutableStateOf(start.status) }
    var minutes by remember { mutableStateOf(start.minutes) }
    var requester by remember { mutableStateOf(start.requester) }
    var decider by remember { mutableStateOf(start.decider) }
    var reference by remember { mutableStateOf(start.reference) }
    var tags by remember { mutableStateOf(start.tags) }
    var at by remember { mutableStateOf(start.at) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }

    fun draft() = LogDraft(at, kind, text, role, status, minutes, requester, decider, reference, tags)
    val typed = draft()
    if (initial == null && !hidden) LaunchedEffect(typed) { onTyped(typed) }

    val dictation = rememberOnDeviceDictation(
        allowNetworkFallback = false,
        onResult = { spoken -> text = if (text.isBlank()) spoken else "$text $spoken" },
        onMessage = { message -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    )
    DictationListeningDialog(dictation)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (initial == null) "Log" else "Edit entry", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (hidden) {
                Text(
                    "Hidden while your screen is shared. It's back, as you left it, once screen-share safe is off.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            // Given back with the time it was started at: said, so another entry isn't typed over it at that time.
            if (left != null) {
                Text(
                    remember { "Started ${startedLabel(left.at, LocalDate.now())}, not saved yet. Cancel forgets it." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Templates (E4): one tap logs the entry as it is, a long-press removes the template.
            if (initial == null && templates.isNotEmpty()) {
                Text("One tap logs it", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    templates.forEach { template ->
                        val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                        Surface(
                            shape = shape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(shape)
                                .combinedClickable(
                                    onClickLabel = "Log it now",
                                    onLongClickLabel = "Remove the template",
                                    onClick = { onUseTemplate(template) },
                                    onLongClick = { onRemoveTemplate(template) }
                                )
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Icon(template.logKind().icon(), contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(template.text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                            }
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogKind.entries.forEach { option ->
                    FilterChip(
                        selected = kind == option,
                        onClick = { kind = option },
                        label = { Text(option.label) },
                        leadingIcon = { Icon(option.icon(), contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("What happened") },
                minLines = 3,
                trailingIcon = {
                    IconButton(onClick = { dictation.start() }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Mic, contentDescription = "Dictate") }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (roles.isNotEmpty()) {
                Text("Role", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    roles.forEach { option ->
                        InputChip(selected = role == option, onClick = { role = if (role == option) null else option }, label = { Text(option) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(status, { status = it }, label = { Text("Status") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(
                    minutes,
                    { value -> minutes = value.filter(Char::isDigit).take(4) },
                    label = { Text("Minutes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(requester, { requester = it }, label = { Text("Asked by") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(decider, { decider = it }, label = { Text("Decided by") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(reference, { reference = it }, label = { Text("Reference (ticket, link)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tags, { tags = it }, label = { Text("Tags") }, supportingText = { Text("Separated by spaces") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { pickDate = true }, label = { Text(at.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) })
                AssistChip(onClick = { pickTime = true }, label = { Text(at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))) })
            }
            Text(
                "Roles, never names: who asked and who decided are written as roles, and the confidentiality guard holds the names you protect.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (onCreateDecisionNote != null) {
                OutlinedButton(onClick = onCreateDecisionNote, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Create decision note", modifier = Modifier.padding(start = 8.dp))
                }
                Text(
                    "A short ADR next to the log: context, options, decision and consequences, linked from this entry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) TextButton(onClick = onDelete, shapes = ButtonDefaults.shapes()) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                Box(Modifier.weight(1f))
                if (initial == null && onSaveTemplate != null) {
                    TextButton(
                        onClick = { onSaveTemplate(cloud.wafflecommons.pixelbrainreader.data.work.LogTemplate(text.trim(), kind.name, role)) }, shapes = ButtonDefaults.shapes(),
                        enabled = text.isNotBlank()
                    ) { Text("Save as template") }
                }
                TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
                Button(enabled = text.isNotBlank(), shapes = ButtonDefaults.shapes(), onClick = { onSave(draft().toEntry()) }) { Text("Save") }
            }
        }
    }

    if (pickDate) {
        PickDateDialog(
            initial = at.toLocalDate(),
            onConfirm = { date -> at = LocalDateTime.of(date, at.toLocalTime()); pickDate = false },
            onDismiss = { pickDate = false }
        )
    }
    if (pickTime) {
        PickTimeDialog(
            initial = at.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
            onConfirm = { hhmm -> at = LocalDateTime.of(at.toLocalDate(), LocalTime.parse(hhmm)); pickTime = false },
            onDismiss = { pickTime = false }
        )
    }
}
