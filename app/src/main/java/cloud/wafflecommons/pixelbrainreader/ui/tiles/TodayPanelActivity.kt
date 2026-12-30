@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.os.Bundle
import android.util.Log
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.calendar.CalendarWords
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklist
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklistSource
import cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.domain.lifeos.HabitValues
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest

/** A row of the Today panel. [count]: a habit counted by hand, with its − and +. */
data class TodayRow(val id: String, val title: String, val time: String?, val done: Boolean, val count: Count? = null) {
    data class Count(val value: Double, val target: Double, val unit: String)
}

data class TodayRows(val day: LocalDate, val habits: List<TodayRow>, val tasks: List<TodayRow>) {

    companion object {
        /**
         * What was left when the panel opened ([first]) comes first, what was done already after it: a tick
         * dims its row where it stands, so a slip is one tap away. [counts]: numbers just pressed, not read back yet.
         */
        fun of(now: DayChecklist, first: DayChecklist, counts: Map<String, Double>): TodayRows {
            val doneHabits = first.toTick.filter { it.done }.map { it.id }.toSet()
            val doneTasks = first.tasks.filter { it.isDone }.map { it.id }.toSet()
            return TodayRows(
                day = now.day,
                habits = now.toTick.sortedBy { it.id in doneHabits }.map { habit ->
                    val target = habit.target
                    val value = counts[habit.id] ?: habit.value
                    TodayRow(
                        id = habit.id,
                        title = habit.title,
                        time = null,
                        done = if (target != null && habit.id in counts) value >= target else habit.done,
                        count = target?.let { TodayRow.Count(value, it, habit.unit) }
                    )
                },
                tasks = now.tasks.sortedBy { it.id in doneTasks }.map { TodayRow(it.id, it.label, it.scheduledTime, it.isDone) }
            )
        }
    }
}

/**
 * The Today panel's list and its ticks (15.1's QT), through [DayToggles], as the widgets and the watch tick:
 * XP is earned once, and the home screen follows. The ticks run in the app's scope, one after the other: the
 * panel may close right after a tap.
 */
@HiltViewModel
class TodayPanelViewModel @Inject constructor(
    source: DayChecklistSource,
    clock: AppClock,
    private val toggles: DayToggles,
    @param:ApplicationScope private val appScope: CoroutineScope
) : ViewModel() {

    private val counts = MutableStateFlow<Map<String, Double>>(emptyMap())
    private val writes = Mutex()

    /** A counted habit's number before its row was tapped whole: a second tap gives it back, not zero. */
    private val before = mutableMapOf<String, Double>()

    init {
        clock.refreshToday()
    }

    /** Null while the day is being read. A panel left open past midnight turns to the new day. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val rows: StateFlow<TodayRows?> =
        clock.today.flatMapLatest { day ->
            var first: DayChecklist? = null
            counts.value = emptyMap()
            before.clear()
            combine(source.of(day), counts) { now, pressed -> TodayRows.of(now, first ?: now.also { first = it }, pressed) }
        }
            .catch { e -> Log.w(TAG, "The day couldn't be read: ${e.javaClass.simpleName}") }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun tickHabit(row: TodayRow, done: Boolean) {
        val day = rows.value?.day ?: return
        val count = row.count
        val back = before.remove(row.id)
        if (count != null && back != null && (back >= count.target) == done) {
            counts.update { it + (row.id to back) }
            write { toggles.setHabitValue(day, row.id, back) }
            return
        }
        if (count != null) before[row.id] = count.value
        // Ticked whole or taken back: the number follows what is written.
        counts.update { it - row.id }
        write { toggles.toggleHabit(day, row.id, done, knownOnly = true) }
    }

    /** One press of − or +, from the number shown: a quick second press counts from the first. */
    fun count(row: TodayRow, up: Boolean) {
        val day = rows.value?.day ?: return
        val count = row.count ?: return
        before.remove(row.id)
        val step = HabitValues.stepOf(count.unit)
        val next = ((counts.value[row.id] ?: count.value) + if (up) step else -step).coerceAtLeast(0.0)
        counts.update { it + (row.id to next) }
        write { toggles.setHabitValue(day, row.id, next) }
    }

    fun tickTask(row: TodayRow, done: Boolean) {
        val day = rows.value?.day ?: return
        write { toggles.toggleTask(day, row.id, done, knownOnly = true) }
    }

    private fun write(action: suspend () -> Unit) {
        if (VaultWriteGate.refuses()) return
        // Undispatched: each reaches the lock, which is fair, in the order of the taps.
        appScope.launch(start = CoroutineStart.UNDISPATCHED) { writes.withLock { action() } }
    }

    private companion object {
        const val TAG = "TodayPanel"
    }
}

/**
 * The Today tile's panel (15.1's QT; the owner's answer of 2026-12-30): the day's habits and tasks, to tick
 * over whatever is on screen. Health Connect's habits aren't there: they tick themselves.
 */
@AndroidEntryPoint
class TodayPanelActivity : TilePanelActivity() {

    private val viewModel: TodayPanelViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The tile is greyed out there: a tap from before this device changed its role.
        if (VaultWriteGate.readOnly) finish()
    }

    @Composable
    override fun Content() {
        val rows by viewModel.rows.collectAsStateWithLifecycle()
        PanelTitle("Today", CalendarWords.date(rows?.day ?: LocalDate.now()), Icons.Rounded.WbSunny, "Open Daily") {
            leaveFor(WidgetNav.openIntent(this, WidgetNav.SCREEN_DAILY), "Daily couldn't be opened")
        }
        val shown = rows ?: return
        if (shown.habits.isEmpty() && shown.tasks.isEmpty()) PanelNote("Nothing to tick today")
        if (shown.habits.isNotEmpty()) {
            PanelHeading("Habits", null, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
            Rows(shown.habits, onTick = viewModel::tickHabit, onCount = viewModel::count)
        }
        if (shown.tasks.isNotEmpty()) {
            PanelHeading("Tasks", null, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
            Rows(shown.tasks, onTick = viewModel::tickTask, onCount = null)
        }
    }
}

@Composable
private fun Rows(rows: List<TodayRow>, onTick: (TodayRow, Boolean) -> Unit, onCount: ((TodayRow, Boolean) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { index, row -> TickRow(row, segmentShape(index, rows.size), onTick, onCount) }
    }
}

@Composable
private fun TickRow(row: TodayRow, shape: Shape, onTick: (TodayRow, Boolean) -> Unit, onCount: ((TodayRow, Boolean) -> Unit)?) {
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Surface(shape = shape, color = scheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .toggleable(value = row.done, role = Role.Checkbox) { done ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTick(row, done)
                    }
                    .heightIn(min = 56.dp)
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // The whole row ticks it.
                Checkbox(checked = row.done, onCheckedChange = null)
                Column {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (row.done) scheme.onSurfaceVariant else scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val line = row.count?.let { "${it.value.toInt()} / ${it.target.toInt()} ${it.unit}".trim() } ?: row.time
                    if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            if (row.count != null && onCount != null) {
                Press(Icons.Rounded.Remove, "Less, ${row.title}", enabled = row.count.value > 0) { onCount(row, false) }
                Press(Icons.Rounded.Add, "More, ${row.title}") { onCount(row, true) }
            }
        }
    }
}

@Composable
private fun Press(icon: androidx.compose.ui.graphics.vector.ImageVector, says: String, enabled: Boolean = true, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    FilledTonalIconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        shapes = IconButtonDefaults.shapes()
    ) { Icon(icon, contentDescription = says) }
}
