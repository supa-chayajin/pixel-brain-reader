package cloud.wafflecommons.pixelbrainreader.wear.today

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.weight
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Stepper
import androidx.wear.compose.material3.StepperDefaults
import androidx.wear.compose.material3.StepperLevelIndicator
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.curvedText
import androidx.wear.compose.material3.rangeSemantics
import androidx.wear.compose.material3.timeTextCurvedText
import androidx.wear.compose.material3.timeTextSeparator
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.home.PageAway
import cloud.wafflecommons.pixelbrainreader.wear.home.PageDotsClearance
import cloud.wafflecommons.pixelbrainreader.wear.home.PageHeader
import cloud.wafflecommons.pixelbrainreader.wear.home.PageNote
import cloud.wafflecommons.pixelbrainreader.wear.home.PageSubHeader
import cloud.wafflecommons.pixelbrainreader.wear.home.PageText
import cloud.wafflecommons.pixelbrainreader.wear.home.WaitingMark
import cloud.wafflecommons.pixelbrainreader.wear.tile.ModeIconRes

/** What the Today page can do. */
class TodayActions(
    val cycleMode: (from: String) -> Unit,
    val tickTask: (String) -> Unit,
    val tickHabit: (String) -> Unit,
    val openNumber: (String) -> Unit
)

/**
 * The app's Today page (14.1, WO5; RFC-010 §3, W11): the mode button, today's tasks (open first) and
 * habits. A tap shows at once, marked with the small clock until the phone answers (Q48). A habit with
 * a number opens its number page; one the phone counts itself shows, never ticked here.
 */
@Composable
fun TodayPage(look: TodayLook, notKept: Boolean, actions: TodayActions) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item(key = "title") { PageHeader(TodayLook.TITLE) }
            look.mode?.let { mode -> item(key = "mode") { ModeButton(mode, actions.cycleMode) } }
            look.notice?.let { notice -> item(key = "notice") { PageNote(notice) } }
            if (look.tasks.isNotEmpty()) {
                item(key = "tasks") { PageSubHeader("Tasks", look.taskCount) }
                items(look.tasks, key = { "task:" + it.id }) { task -> TaskRow(task, actions.tickTask) }
            }
            if (look.habits.isNotEmpty()) {
                item(key = "habits") { PageSubHeader("Habits", look.habitCount) }
                items(look.habits, key = { "habit:" + it.id }) { habit -> HabitRow(habit, actions) }
            }
            if (look.notice == null && look.tasks.isEmpty() && look.habits.isEmpty()) {
                item(key = "empty") { PageNote(NOTHING_TODAY) }
            }
            if (notKept) item(key = "not_kept") { PageNote(PageText.NOT_KEPT) }
            look.away?.let { away -> item(key = "away") { PageAway(away) } }
            item(key = "dots") { PageDotsClearance() }
        }
    }
}

/** The mode's button: its icon and name, the next mode under it; a tap moves to it (the phone decides). */
@Composable
private fun ModeButton(mode: TodayLook.Mode, onCycle: (String) -> Unit) {
    val icon = ModeIconRes.of(mode.icon)
    FilledTonalButton(
        onClick = { onCycle(mode.key) },
        enabled = mode.next != null,
        modifier = Modifier.fillMaxWidth(),
        icon = icon?.let { res -> { Icon(painterResource(res), contentDescription = null) } },
        secondaryLabel = mode.next?.let { next -> { Text("Next: $next", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = {
            Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (mode.marked) {
                Spacer(Modifier.width(4.dp))
                WaitingMark()
            }
        }
    )
}

@Composable
private fun TaskRow(task: TodayLook.Task, onTick: (String) -> Unit) {
    CheckboxButton(
        checked = task.done,
        onCheckedChange = { onTick(task.id) },
        enabled = task.tappable,
        modifier = Modifier.fillMaxWidth(),
        icon = if (task.marked) ({ WaitingMark(ROW_MARK) }) else null,
        secondaryLabel = task.time?.let { time -> { Text(time) } },
        label = { Text(task.label, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    )
}

@Composable
private fun HabitRow(habit: TodayLook.Habit, actions: TodayActions) {
    val mark: (@Composable BoxScope.() -> Unit)? = if (habit.marked) ({ WaitingMark(ROW_MARK) }) else null
    val number = habit.number
    when {
        habit.automatic -> CheckboxButton(
            checked = habit.done,
            onCheckedChange = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth(),
            secondaryLabel = { Text(AUTOMATIC, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            label = { Text(habit.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
        number != null -> Button(
            onClick = { actions.openNumber(habit.id) },
            enabled = habit.tappable,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.filledTonalButtonColors(),
            icon = mark,
            secondaryLabel = { Text((if (habit.done) "✓ " else "") + number.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            label = { Text(habit.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
        else -> CheckboxButton(
            checked = habit.done,
            onCheckedChange = { actions.tickHabit(habit.id) },
            enabled = habit.tappable,
            modifier = Modifier.fillMaxWidth(),
            icon = mark,
            label = { Text(habit.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        )
    }
}

/**
 * A habit's number page, above the pager (14.1, WO5): a stepper stepping by the phone's step, the
 * habit's name beside the time on the top curve, its middle (a third of the screen) holding the number
 * and Save, which sends it (only when it changed); a swipe or Back leaves it unsaved.
 */
@Composable
fun HabitNumberPage(title: String, number: HabitNumber, onSave: (Double) -> Unit, onClose: () -> Unit) {
    var value by rememberSaveable { mutableDoubleStateOf(number.value) }
    val range = 0f..number.top.toFloat()
    val onChange = { shown: Float -> value = number.snap(shown.toDouble()) }
    BackHandler { onClose() }
    SwipeToDismissBox(onDismissed = onClose, contentKey = "habit_number") { isBackground ->
        if (!isBackground) {
            ScreenScaffold(
                timeText = {
                    TimeText { time ->
                        curvedText(title, CurvedModifier.weight(1f), overflow = TextOverflow.Ellipsis)
                        timeTextSeparator()
                        timeTextCurvedText(time)
                    }
                }
            ) {
                Box(Modifier.fillMaxSize()) {
                    Stepper(
                        value = value.toFloat(),
                        onValueChange = onChange,
                        steps = number.steps,
                        valueRange = range,
                        modifier = Modifier.rangeSemantics(value.toFloat(), true, onChange, range, number.steps),
                        decreaseIcon = { Icon(painterResource(R.drawable.ic_step_less), contentDescription = "Less", modifier = Modifier.size(StepperDefaults.IconSize)) },
                        increaseIcon = { Icon(painterResource(R.drawable.ic_step_more), contentDescription = "More", modifier = Modifier.size(StepperDefaults.IconSize)) }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                            Text(
                                number.text(value),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { contentDescription = "$title, ${number.spoken(value)}" }
                            )
                            CompactButton(onClick = { onSave(value) }, label = { Text(SAVE) })
                        }
                    }
                    StepperLevelIndicator(
                        value = { value.toFloat() },
                        valueRange = range,
                        modifier = Modifier.align(Alignment.CenterStart)
                    )
                }
            }
        }
    }
}

private const val NOTHING_TODAY = "Nothing planned today"
private const val AUTOMATIC = "Counted by the phone"
private const val SAVE = "Save"
private val ROW_MARK = 18.dp
