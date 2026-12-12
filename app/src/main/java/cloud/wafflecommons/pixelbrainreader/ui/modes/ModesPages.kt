@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package cloud.wafflecommons.pixelbrainreader.ui.modes

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyException
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyPreset
import cloud.wafflecommons.pixelbrainreader.data.modes.KeyDate
import cloud.wafflecommons.pixelbrainreader.data.modes.LeavePeriod
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.PickDateDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.PickDateRangeDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.PickTimeDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.TextPromptDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsCheckRow
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsChoiceRow
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsGroup
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsNote
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPage
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPageScaffold
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPageSection
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRow
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsSwitchRow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/*
 * The Modes hub's short pages (13.4, S2), each on the shared ModesViewModel. The modes live in the
 * vault: on a read-only device every page shows ReadOnlyNotice and its controls are off or gone
 * (settled decision #18); the ViewModel refuses the writes too.
 */

/** Names & icons: what the three modes and the tools hub are called. */
@Composable
fun ModesNamesScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val appearance = config.appearance()
    val editable = !VaultWriteGate.readOnly
    var editMode by remember { mutableStateOf<ContextMode?>(null) }
    var editToolkit by remember { mutableStateOf(false) }

    SettingsPageScaffold(page = SettingsPage.MODES_NAMES, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsGroup {
            row { SettingsNote("What the modes and the tools hub are called on the Daily screen, the mode sheet and the Quick Settings tile.") }
            ContextMode.entries.forEach { mode ->
                row {
                    SettingsRow(
                        title = appearance.label(mode),
                        description = "${ModeAppearance.defaultLabel(mode)} mode",
                        icon = ModeIcons.of(appearance, mode),
                        iconKey = ModeAppearance.defaultLabel(mode),
                        onClick = { editMode = mode },
                        enabled = editable
                    )
                }
            }
            row {
                SettingsRow(
                    title = appearance.toolkitName,
                    description = "Tools hub: mission log, boards, meetings, objectives…",
                    icon = Icons.Rounded.Apps,
                    iconKey = ModeAppearance.DEFAULT_TOOLKIT,
                    onClick = { editToolkit = true },
                    enabled = editable
                )
            }
        }
    }

    editMode?.let { mode ->
        ModeStyleDialog(
            mode = mode,
            appearance = appearance,
            onConfirm = { style -> viewModel.setModeStyle(mode, style); editMode = null },
            onDismiss = { editMode = null }
        )
    }
    if (editToolkit) {
        TextPromptDialog(
            title = "Name the tools hub",
            label = "Name",
            initial = appearance.toolkitName,
            onConfirm = { name -> viewModel.setToolkitName(name); editToolkit = false },
            onDismiss = { editToolkit = false }
        )
    }
}

/** What counts as work: the folders hidden outside the Work mode. */
@Composable
fun WorkFoldersScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadFolders() }
    val appearance = config.appearance()
    val editable = !VaultWriteGate.readOnly

    SettingsPageScaffold(page = SettingsPage.MODES_WORK, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsGroup {
            row {
                SettingsNote(
                    "Hidden outside ${appearance.label(ContextMode.WORK)} mode: lists, search, AI answers, resurfaced notes, " +
                        "widgets and notifications."
                )
            }
            if (folders.isEmpty()) row { SettingsNote("No folders yet — sync the vault first.") }
            folders.forEach { folder ->
                row {
                    SettingsCheckRow(
                        title = folder,
                        checked = folder in config.workFolders,
                        onCheckedChange = { viewModel.toggleWorkFolder(folder) },
                        enabled = editable
                    )
                }
            }
        }
    }
}

/** The Personal mode's projects: the ones it shows on the project screens (none ticked: all of them). */
@Composable
fun PersonalProjectsScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadProjects() }
    val appearance = config.appearance()
    val personalLabel = appearance.label(ContextMode.PERSONAL)
    val editable = !VaultWriteGate.readOnly
    // A project inside a work folder is a work one: the Personal mode never shows it.
    val personal = projects.filterNot { project -> config.workFolders.any { project.root == it || project.root.startsWith("$it/") } }

    SettingsPageScaffold(page = SettingsPage.MODES_PROJECTS, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsGroup {
            row {
                SettingsNote(
                    "What $personalLabel mode shows on the Projects tab, Daily, the widget and Due today; nothing ticked " +
                        "shows every personal project. ${appearance.label(ContextMode.OFF)} mode shows none."
                )
            }
            if (personal.isEmpty()) row { SettingsNote("No personal project yet — sync the vault first.") }
            personal.forEach { project ->
                row {
                    SettingsCheckRow(
                        title = project.name,
                        checked = project.root in config.personalProjects,
                        onCheckedChange = { viewModel.togglePersonalProject(project.root) },
                        enabled = editable
                    )
                }
            }
        }
    }
}

/** Schedule: the Work mode during work hours, another mode the rest of the time. */
@Composable
fun ScheduleScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val appearance = config.appearance()
    val workLabel = appearance.label(ContextMode.WORK)
    val editable = !VaultWriteGate.readOnly
    var timePicker by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }

    SettingsPageScaffold(page = SettingsPage.MODES_SCHEDULE, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsGroup {
            row {
                SettingsSwitchRow(
                    title = "Schedule",
                    checked = config.scheduleEnabled,
                    onCheckedChange = viewModel::setScheduleEnabled,
                    description = "$workLabel mode during work hours; another mode the rest of the time.",
                    icon = Icons.Rounded.Schedule,
                    enabled = editable
                )
            }
            if (config.scheduleEnabled) {
                row {
                    SettingsRow(
                        title = "Work days",
                        description = ModesSummary.days(config.workDays),
                        enabled = editable,
                        below = {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DayOfWeek.entries.forEach { day ->
                                    FilterChip(
                                        selected = day.value in config.workDays,
                                        onClick = { viewModel.toggleWorkDay(day.value) },
                                        enabled = editable,
                                        label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) }
                                    )
                                }
                            }
                        }
                    )
                }
                row {
                    SettingsRow(
                        title = "Starts",
                        onClick = { timePicker = config.workStart to { time -> viewModel.setWorkHours(time, config.workEnd) } },
                        enabled = editable,
                        trailing = { TimeText(config.workStart) }
                    )
                }
                row {
                    SettingsRow(
                        title = "Ends",
                        onClick = { timePicker = config.workEnd to { time -> viewModel.setWorkHours(config.workStart, time) } },
                        enabled = editable,
                        trailing = { TimeText(config.workEnd) }
                    )
                }
                // With the custody calendar on, the hours off follow who is home (any child, 13.7).
                if (config.custody.isActive) {
                    row { OutsideHoursChoice("With ${config.custody.label}", config.withChildMode, appearance, editable, viewModel::setWithChildMode) }
                    row { OutsideHoursChoice("Without ${config.custody.withoutLabel}", config.outsideHoursMode, appearance, editable, viewModel::setOutsideHoursMode) }
                } else {
                    row { OutsideHoursChoice("Outside work hours", config.outsideHoursMode, appearance, editable, viewModel::setOutsideHoursMode) }
                }
            }
        }
    }

    timePicker?.let { (initial, onConfirm) ->
        PickTimeDialog(initial = initial, onConfirm = { onConfirm(it); timePicker = null }, onDismiss = { timePicker = null })
    }
}

/**
 * Shared custody (13.7, A11 and A12): the switch, then a card per child — its name, its rhythm (a
 * preset, the nights of the cycle ticked when the child sleeps at home, the cycle's first day), its
 * handover time and the days that leave its rhythm — and Add a child. Every other week keeps
 * today's "This week, … arrives / leaves" shortcut.
 */
@Composable
fun CustodyScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val appearance = config.appearance()
    val custody = config.custody
    val editable = !VaultWriteGate.readOnly
    val today = LocalDate.now()
    var dialog by remember { mutableStateOf<CustodyDialog?>(null) }

    SettingsPageScaffold(page = SettingsPage.MODES_CUSTODY, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsGroup {
            row {
                SettingsSwitchRow(
                    title = "Shared custody",
                    checked = custody.enabled,
                    onCheckedChange = viewModel::setCustodyEnabled,
                    description = "Each child's rhythm: the nights they sleep at home. Outside work hours and on leave the mode " +
                        "follows who is home, and habits can follow it too.",
                    icon = Icons.Rounded.FamilyRestroom,
                    enabled = editable
                )
            }
        }
        if (custody.enabled) {
            custody.children.forEachIndexed { index, child ->
                key(child.id) {
                    ChildCard(
                        child = child,
                        title = child.name.trim().ifEmpty { "Child ${index + 1}" },
                        workEnd = config.workEnd,
                        today = today,
                        editable = editable,
                        canRemove = custody.children.size > 1,
                        viewModel = viewModel,
                        onDialog = { dialog = it }
                    )
                }
            }
            if (editable) {
                SettingsGroup {
                    row {
                        SettingsRow(
                            title = "Add a child",
                            description = "Each child has a rhythm of their own",
                            icon = Icons.Rounded.PersonAdd,
                            iconKey = "custody_add_child",
                            onClick = { dialog = CustodyDialog.AddChild }
                        )
                    }
                }
            }
        }
    }

    when (val open = dialog) {
        null -> Unit
        CustodyDialog.AddChild -> TextPromptDialog(
            title = "A child's name",
            label = "Name",
            confirmLabel = "Add",
            onConfirm = { name -> viewModel.addChild(name); dialog = null },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.Rename -> TextPromptDialog(
            title = "Your child's name",
            label = "Name",
            initial = open.child.name,
            onConfirm = { name -> viewModel.setChildName(open.child.id, name); dialog = null },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.Start -> PickDateDialog(
            initial = open.child.startDate() ?: today,
            onConfirm = { date -> viewModel.setChildStart(open.child.id, date); dialog = null },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.HandoverTime -> PickTimeDialog(
            initial = open.child.handover.ifBlank { config.workEnd },
            onConfirm = { time -> viewModel.setChildHandoverTime(open.child.id, time); dialog = null },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.ExceptionDays -> PickDateRangeDialog(
            onConfirm = { start, end -> dialog = CustodyDialog.ExceptionSide(open.child, start, end) },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.ExceptionSide -> CustodyExceptionDialog(
            childLabel = open.child.label,
            onConfirm = { withChild, label ->
                viewModel.addCustodyException(open.child.id, CustodyException(open.start.toString(), open.end.toString(), withChild, label.trim()))
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is CustodyDialog.Remove -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Remove ${open.child.label}?") },
            text = { Text("Their rhythm and exceptions go. A habit kept to ${open.child.label} then counts every day.") },
            confirmButton = {
                TextButton(onClick = { viewModel.removeChild(open.child.id); dialog = null }, shapes = ButtonDefaults.shapes()) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
}

/** The custody page's dialogs, one at a time, each for the child it was opened from. */
private sealed interface CustodyDialog {
    data object AddChild : CustodyDialog
    data class Rename(val child: CustodyChild) : CustodyDialog
    data class Start(val child: CustodyChild) : CustodyDialog
    data class HandoverTime(val child: CustodyChild) : CustodyDialog
    data class ExceptionDays(val child: CustodyChild) : CustodyDialog
    data class ExceptionSide(val child: CustodyChild, val start: LocalDate, val end: LocalDate) : CustodyDialog
    data class Remove(val child: CustodyChild) : CustodyDialog
}

/** One child's card: name, rhythm, nights, the cycle's first day, handover time, exceptions, Remove. */
@Composable
private fun ChildCard(
    child: CustodyChild,
    title: String,
    workEnd: String,
    today: LocalDate,
    editable: Boolean,
    canRemove: Boolean,
    viewModel: ModesViewModel,
    onDialog: (CustodyDialog) -> Unit
) {
    SettingsPageSection(title) {
        row {
            SettingsRow(
                title = child.name.ifBlank { "Name" },
                description = "Shown as \"With ${child.label}\"",
                icon = Icons.Rounded.Badge,
                iconKey = "custody_name",
                onClick = { onDialog(CustodyDialog.Rename(child)) },
                enabled = editable
            )
        }
        row { RhythmRow(child, editable, onPreset = { viewModel.setChildPreset(child.id, it) }) }
        // Every other week (and a rhythm not set yet): the handover day and this week, as before 13.7.
        if (!child.isSet || child.isEveryOtherWeek) {
            row { HandoverDayRow(child, editable, onDay = { viewModel.setChildHandoverDay(child.id, it) }) }
            row { ThisWeekRow(child, today, editable, onArrives = { viewModel.setChildThisWeek(child.id, it) }) }
        }
        if (child.isSet) {
            row {
                NightsRow(
                    child = child,
                    today = today,
                    editable = editable,
                    onNight = { index, home -> viewModel.setChildNight(child.id, index, home) },
                    onCycleDays = { viewModel.setChildCycleDays(child.id, it) }
                )
            }
            row {
                SettingsRow(
                    title = "Cycle starts",
                    description = "Day 1 of the rhythm; it repeats from there",
                    icon = Icons.Rounded.EditCalendar,
                    iconKey = "custody_start",
                    onClick = { onDialog(CustodyDialog.Start(child)) },
                    enabled = editable,
                    trailing = { child.startDate()?.let { DateText(it) } }
                )
            }
        }
        row {
            HandoverTimeRow(
                child = child,
                workEnd = workEnd,
                editable = editable,
                onWorkdayEnd = { viewModel.setChildHandoverTime(child.id, "") },
                onPickTime = { onDialog(CustodyDialog.HandoverTime(child)) }
            )
        }
        if (child.exceptions.isEmpty()) row { SettingsNote("Exceptions: school holidays or a swapped weekend leave the rhythm. Add them here.") }
        child.exceptions.forEach { exception ->
            val who = (if (exception.withChild) "With " else "Without ") + child.label
            row {
                SettingsRow(
                    title = exception.label.ifBlank { who },
                    description = "${exception.start} → ${exception.end}" + if (exception.label.isNotBlank()) " · $who" else "",
                    trailing = if (editable) {
                        { RemoveButton { viewModel.removeCustodyException(child.id, exception) } }
                    } else {
                        null
                    }
                )
            }
        }
        if (editable) {
            row { SettingsRow(title = "Add exception", icon = Icons.Rounded.Add, onClick = { onDialog(CustodyDialog.ExceptionDays(child)) }) }
            if (canRemove) {
                row {
                    SettingsRow(
                        title = "Remove ${child.label}",
                        icon = Icons.Rounded.PersonRemove,
                        iconKey = "custody_remove_child",
                        onClick = { onDialog(CustodyDialog.Remove(child)) }
                    )
                }
            }
        }
    }
}

/** The rhythm: what it is now, and the presets in a menu (each from this week, that week "on"). */
@Composable
private fun RhythmRow(child: CustodyChild, editable: Boolean, onPreset: (CustodyPreset) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val current = child.preset.takeIf { child.isSet }
    Box {
        SettingsRow(
            title = "Rhythm",
            description = when {
                !child.isSet -> "Not set yet: pick one, or say how this week goes"
                current != null -> current.label
                else -> ModesSummary.rhythmOf(child.cycleDays) + " of your own"
            },
            icon = Icons.Rounded.EventRepeat,
            iconKey = "custody_rhythm",
            onClick = { menu = true },
            enabled = editable,
            trailing = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) }
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            CustodyPreset.entries.forEach { preset ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(preset.label, style = MaterialTheme.typography.bodyLarge)
                            Text(presetLine(preset), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    trailingIcon = if (preset == current) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Current rhythm") }
                    } else {
                        null
                    },
                    onClick = {
                        menu = false
                        onPreset(preset)
                    }
                )
            }
        }
    }
}

/** What a preset's 14 nights are, in a line; it starts this week, that week "on". */
private fun presetLine(preset: CustodyPreset): String = when (preset) {
    CustodyPreset.EVERY_OTHER_WEEK -> "A week home, a week away, from the handover day"
    CustodyPreset.TWO_TWO_THREE -> "Mon, Tue and Fri–Sun home, then Wed, Thu the next week"
    CustodyPreset.TWO_TWO_FIVE_FIVE -> "Mon, Tue home every week, and every other weekend"
    CustodyPreset.EVERY_OTHER_WEEKEND -> "Friday and Saturday nights, every other week"
}

/** Every other week: the handover day, one chip a day. */
@Composable
private fun HandoverDayRow(child: CustodyChild, editable: Boolean, onDay: (DayOfWeek) -> Unit) {
    SettingsRow(
        title = "Handover day",
        description = child.handoverDayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
        enabled = editable,
        below = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day == child.handoverDayOfWeek,
                        onClick = { onDay(day) },
                        enabled = editable,
                        label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) }
                    )
                }
            }
        }
    )
}

/** Every other week: this week the child arrives on the handover day, or leaves on it (one choice of two). */
@Composable
private fun ThisWeekRow(child: CustodyChild, today: LocalDate, editable: Boolean, onArrives: (Boolean) -> Unit) {
    val dayName = child.handoverDayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val arrives = child.arrivesInWeekOf(today)
    SettingsRow(
        title = "This week, ${child.label}…",
        description = if (arrives == null) "Say how this week goes to start the rhythm." else null,
        icon = Icons.Rounded.Today,
        enabled = editable,
        below = {
            ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                ToggleButton(
                    checked = arrives == true,
                    onCheckedChange = { onArrives(true) },
                    enabled = editable,
                    shapes = connectedShapes(0, 2),
                    modifier = Modifier.weight(1f).connectedChoice(arrives == true)
                ) { Text("arrives on $dayName") }
                ToggleButton(
                    checked = arrives == false,
                    onCheckedChange = { onArrives(false) },
                    enabled = editable,
                    shapes = connectedShapes(1, 2),
                    modifier = Modifier.weight(1f).connectedChoice(arrives == false)
                ) { Text("leaves on $dayName") }
            }
        }
    )
}

/** The cycle's nights, ticked when the child sleeps at home, with today's day and the cycle's length. */
@Composable
private fun NightsRow(child: CustodyChild, today: LocalDate, editable: Boolean, onNight: (Int, Boolean) -> Unit, onCycleDays: (Int) -> Unit) {
    val day = child.cycleDayOf(today) ?: return
    val tonight = child.exceptionOn(today)?.withChild ?: child.sleepsHome(today)
    SettingsRow(
        title = "Nights at home",
        description = "Today is day ${day + 1} of ${child.cycleDays} · " +
            if (tonight) "${child.label} sleeps at home tonight" else "${child.label} is away tonight",
        icon = Icons.Rounded.Bedtime,
        iconKey = "custody_nights",
        enabled = editable,
        below = {
            NightsGrid(child, today, editable, onNight)
            CycleLengthStepper(child.cycleDays, editable, onCycleDays)
        }
    )
}

/**
 * The nights of the cycle [today] falls in, a week a row from that cycle's first day: a tick is a
 * night at home, today's is ringed. Each row of seven starts on the same weekday, so the initials
 * head the columns.
 */
@Composable
private fun NightsGrid(child: CustodyChild, today: LocalDate, editable: Boolean, onNight: (Int, Boolean) -> Unit) {
    val cycleStart = child.cycleStartFor(today) ?: return
    val todayIndex = child.cycleDayOf(today) ?: return
    val days = child.cycleDays
    Column(modifier = Modifier.widthIn(max = NIGHTS_GRID_MAX_WIDTH), verticalArrangement = Arrangement.spacedBy(NIGHT_GAP)) {
        Row(horizontalArrangement = Arrangement.spacedBy(NIGHT_GAP)) {
            (0 until DAYS_IN_WEEK).forEach { column ->
                Text(
                    cycleStart.plusDays(column.toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clearAndSetSemantics {}
                )
            }
        }
        (0 until days step DAYS_IN_WEEK).forEach { rowStart ->
            Row(horizontalArrangement = Arrangement.spacedBy(NIGHT_GAP)) {
                (rowStart until rowStart + DAYS_IN_WEEK).forEach { index ->
                    if (index < days) {
                        NightCell(
                            date = cycleStart.plusDays(index.toLong()),
                            home = child.nightHome(index),
                            isToday = index == todayIndex,
                            editable = editable,
                            onToggle = { home -> onNight(index, home) },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** One night: round and filled when the child sleeps at home, a softer square away; tonight ringed. */
@Composable
private fun NightCell(date: LocalDate, home: Boolean, isToday: Boolean, editable: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val corner by animateIntAsState(if (home) 50 else 28, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(), label = "night")
    val shape = RoundedCornerShape(percent = corner)
    val spoken = date.format(NIGHT_DATE) + if (isToday) ", tonight" else ""
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(if (home) colors.primary else colors.surfaceContainerHighest)
            .then(if (isToday) Modifier.border(2.dp, colors.tertiary, shape) else Modifier)
            .toggleable(value = home, enabled = editable, role = Role.Checkbox, onValueChange = onToggle)
            .semantics {
                contentDescription = spoken
                stateDescription = if (home) "Night at home" else "Night away"
            }
    ) {
        Text(
            "${date.dayOfMonth}",
            style = if (isToday) MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.labelLarge,
            color = if (home) colors.onPrimary else colors.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

/** The cycle's length, 7 to 28 days: nights added at its end are away. */
@Composable
private fun CycleLengthStepper(days: Int, editable: Boolean, onCycleDays: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "A cycle of $days days",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        FilledTonalIconButton(
            onClick = { onCycleDays(days - 1) },
            enabled = editable && days > CustodyChild.MIN_CYCLE_DAYS,
            shapes = IconButtonDefaults.shapes()
        ) { Icon(Icons.Rounded.Remove, contentDescription = "One day fewer") }
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(
            onClick = { onCycleDays(days + 1) },
            enabled = editable && days < CustodyChild.MAX_CYCLE_DAYS,
            shapes = IconButtonDefaults.shapes()
        ) { Icon(Icons.Rounded.Add, contentDescription = "One day more") }
    }
}

/** When a handover happens: at the workday's end, or at a time of the child's own (one choice of two). */
@Composable
private fun HandoverTimeRow(child: CustodyChild, workEnd: String, editable: Boolean, onWorkdayEnd: () -> Unit, onPickTime: () -> Unit) {
    val ownTime = child.handover.isNotBlank()
    SettingsRow(
        title = "Handover time",
        description = if (ownTime) "At ${child.handover}" else "At the workday's end ($workEnd)",
        icon = Icons.Rounded.Schedule,
        iconKey = "custody_handover_time",
        enabled = editable,
        below = {
            ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                ToggleButton(
                    checked = !ownTime,
                    onCheckedChange = { if (ownTime) onWorkdayEnd() },
                    enabled = editable,
                    shapes = connectedShapes(0, 2),
                    modifier = Modifier.weight(1f).connectedChoice(!ownTime)
                ) { Text("Workday's end") }
                // A tap opens the time picker, the time already set too: that is how it changes.
                ToggleButton(
                    checked = ownTime,
                    onCheckedChange = { onPickTime() },
                    enabled = editable,
                    shapes = connectedShapes(1, 2),
                    modifier = Modifier.weight(1f).connectedChoice(ownTime)
                ) { Text(if (ownTime) "At ${child.handover}" else "A set time") }
            }
        }
    )
}

/** A date a row holds, at its end: "Fri 6 Nov 2026". */
@Composable
private fun DateText(date: LocalDate) {
    Text(date.format(START_DATE), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

private const val DAYS_IN_WEEK = 7
private val NIGHT_GAP = 4.dp
/** Seven nights of 48 dp at most, so a wide window doesn't blow them up. */
private val NIGHTS_GRID_MAX_WIDTH = 48.dp * DAYS_IN_WEEK + NIGHT_GAP * (DAYS_IN_WEEK - 1)
private val NIGHT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val START_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

/** Leave & key dates: the periods with no Work mode, and the countdowns on the Daily screen. */
@Composable
fun LeaveDatesScreen(onBack: () -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val appearance = config.appearance()
    val workLabel = appearance.label(ContextMode.WORK)
    val editable = !VaultWriteGate.readOnly
    var pickLeave by remember { mutableStateOf(false) }
    var pendingLeave by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var pickKeyDate by remember { mutableStateOf(false) }
    var pendingKeyDate by remember { mutableStateOf<LocalDate?>(null) }
    var pendingKeyDateWork by remember { mutableStateOf(true) }

    SettingsPageScaffold(page = SettingsPage.MODES_DATES, onBack = onBack, appearance = appearance) {
        if (!editable) ReadOnlyNotice()
        SettingsPageSection("Leave") {
            row {
                SettingsNote(
                    if (config.custody.isActive) {
                        "No $workLabel for the whole period (${appearance.label(config.withChildMode)} with ${config.custody.label}, " +
                            "${appearance.label(config.outsideHoursMode)} without); a summary of what happened waits for you on the first day back."
                    } else {
                        "${appearance.label(ContextMode.OFF)} for the whole period; a summary of what happened waits for you on the first day back."
                    }
                )
            }
            if (config.leavePeriods.isEmpty()) row { SettingsNote("No leave planned.") }
            config.leavePeriods.forEach { leave ->
                row {
                    SettingsRow(
                        title = leave.label.ifBlank { "Leave" },
                        // A leave the calendar made follows its event (E3): change it in the calendar.
                        description = "${leave.start} → ${leave.end}" + if (leave.fromCalendar) " · from your calendar" else "",
                        icon = if (leave.fromCalendar) Icons.Rounded.CalendarMonth else null,
                        trailing = if (editable && !leave.fromCalendar) {
                            { RemoveButton { viewModel.removeLeave(leave) } }
                        } else {
                            null
                        }
                    )
                }
            }
            if (editable) row { SettingsRow(title = "Add leave", icon = Icons.Rounded.Add, onClick = { pickLeave = true }) }
        }
        SettingsPageSection("Key dates") {
            row { SettingsNote("Countdowns on the Daily screen. Work dates hide outside $workLabel mode.") }
            if (config.keyDates.isEmpty()) row { SettingsNote("No key dates.") }
            config.keyDates.forEach { key ->
                row {
                    SettingsRow(
                        title = key.label,
                        description = key.date + if (key.work) " · work" else "",
                        trailing = if (editable) {
                            { RemoveButton { viewModel.removeKeyDate(key) } }
                        } else {
                            null
                        }
                    )
                }
            }
            if (editable) {
                row {
                    SettingsSwitchRow(
                        title = "Next date is a work date",
                        checked = pendingKeyDateWork,
                        onCheckedChange = { pendingKeyDateWork = it },
                        description = "A work date shows only in $workLabel mode"
                    )
                }
                row { SettingsRow(title = "Add key date", icon = Icons.Rounded.Add, onClick = { pickKeyDate = true }) }
            }
        }
    }

    if (pickLeave) {
        PickDateRangeDialog(
            onConfirm = { start, end -> pendingLeave = start to end; pickLeave = false },
            onDismiss = { pickLeave = false }
        )
    }
    pendingLeave?.let { (start, end) ->
        TextPromptDialog(
            title = "Name this leave",
            label = "Label",
            initial = "Leave",
            onConfirm = { label ->
                viewModel.addLeave(LeavePeriod(start.toString(), end.toString(), label))
                pendingLeave = null
            },
            onDismiss = { pendingLeave = null }
        )
    }
    if (pickKeyDate) {
        PickDateDialog(
            initial = LocalDate.now(),
            onConfirm = { date -> pendingKeyDate = date; pickKeyDate = false },
            onDismiss = { pickKeyDate = false }
        )
    }
    pendingKeyDate?.let { date ->
        TextPromptDialog(
            title = "What happens on $date?",
            label = "Label",
            onConfirm = { label ->
                viewModel.addKeyDate(KeyDate(date.toString(), label, pendingKeyDateWork))
                pendingKeyDate = null
            },
            onDismiss = { pendingKeyDate = null }
        )
    }
}

/** The mode for some hours off, Personal or Off, as a connected pair named after the owner's modes. */
@Composable
private fun OutsideHoursChoice(
    title: String,
    selected: ContextMode,
    appearance: ModeAppearance,
    editable: Boolean,
    onSelect: (ContextMode) -> Unit
) {
    val choices = listOf(ContextMode.PERSONAL, ContextMode.OFF)
    SettingsChoiceRow(
        title = title,
        choices = choices.map { appearance.label(it) },
        selected = choices.indexOf(selected),
        onSelect = { onSelect(choices[it]) },
        enabled = editable
    )
}

/** A time a row holds, at its end. */
@Composable
private fun TimeText(time: String) {
    Text(time, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** A row's Remove, at its end. */
@Composable
private fun RemoveButton(onRemove: () -> Unit) {
    TextButton(onClick = onRemove, shapes = ButtonDefaults.shapes()) { Text("Remove") }
}

/** An exception's side (with or without this child) and an optional label. */
@Composable
private fun CustodyExceptionDialog(childLabel: String, onConfirm: (Boolean, String) -> Unit, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Who is home those days?") },
        text = {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(ModeAppearance.MAX_LABEL * 2) },
                label = { Text("Label (optional)") },
                singleLine = true
            )
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onConfirm(false, label) }, shapes = ButtonDefaults.shapes()) { Text("Without $childLabel") }
                TextButton(onClick = { onConfirm(true, label) }, shapes = ButtonDefaults.shapes()) { Text("With $childLabel") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}
