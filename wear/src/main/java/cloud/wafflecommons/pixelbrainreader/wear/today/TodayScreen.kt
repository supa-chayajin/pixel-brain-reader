package cloud.wafflecommons.pixelbrainreader.wear.today

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.weight
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.CompactButton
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

/** What the Today page can do. */
class TodayActions(
    val tickTask: (String) -> Unit,
    val tickHabit: (String) -> Unit,
    val openNumber: (String) -> Unit,
    val openMood: () -> Unit
)

/**
 * The app's Today page (14.1, WO5; 15.0, the owner's look of 2026-12-26): the day's date, then Daily's
 * blocks in the phone's order, each under its emblem. Tasks and habits are ticked here: a tap shows at
 * once, marked with the small clock until the phone answers (Q48). A habit with a number opens its
 * number page; one the phone counts itself shows, never ticked here. The last mood opens the Mood page.
 */
@Composable
fun TodayPage(look: TodayLook, notKept: Boolean, actions: TodayActions) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item(key = "title") { PageHeader(TodayLook.TITLE, look.date) }
            look.notice?.let { notice -> item(key = "notice") { PageNote(notice) } }
            look.blocks.forEach { block(it, actions) }
            if (look.notice == null && look.blocks.isEmpty()) item(key = "empty") { PageNote(NOTHING_TODAY) }
            if (notKept) item(key = "not_kept") { PageNote(PageText.NOT_KEPT) }
            look.away?.let { away -> item(key = "away") { PageAway(away) } }
            item(key = "dots") { PageDotsClearance() }
        }
    }
}

/** One of Daily's blocks: its heading, then what it holds. */
private fun TransformingLazyColumnScope.block(block: TodayLook.Block, actions: TodayActions) {
    when (block) {
        is TodayLook.Weather -> item(key = "weather") { WeatherCard(block) }
        is TodayLook.Vitals -> {
            item(key = "vitals") { PageSubHeader("Mood & health") { Emblem(R.drawable.shape_mood, R.drawable.ic_complication_mood) } }
            block.mood?.let { mood -> item(key = "mood") { MoodCard(mood, actions.openMood) } }
            if (block.figures.isNotEmpty()) item(key = "figures") { FiguresCard(block.figures) }
            block.recovery?.let { recovery -> item(key = "recovery") { RecoveryPill(recovery) } }
        }
        is TodayLook.Tasks -> {
            item(key = "tasks") { PageSubHeader("Tasks", block.count) { Emblem(R.drawable.shape_tasks, R.drawable.ic_complication_tasks) } }
            items(block.items, key = { "task:" + it.id }) { task -> TaskRow(task, actions.tickTask) }
            more("tasks", block.more)
        }
        is TodayLook.Habits -> {
            item(key = "habits") { PageSubHeader("Habits", block.count) { Emblem(R.drawable.shape_habits, R.drawable.ic_complication_habits) } }
            items(block.items, key = { "habit:" + it.id }) { habit -> HabitRow(habit, actions) }
            more("habits", block.more)
        }
        is TodayLook.Timeline -> {
            item(key = "timeline") { PageSubHeader("Timeline") { Emblem(R.drawable.shape_timeline, R.drawable.ic_complication_session) } }
            if (block.earlier > 0) item(key = "timeline_earlier") { PageNote("${block.earlier} earlier on the phone") }
            // A long day in several cards, so the list keeps short items to scroll by.
            block.entries.chunked(ENTRIES_A_CARD).forEachIndexed { index, entries -> item(key = "timeline:$index") { TimelineCard(entries) } }
        }
        is TodayLook.Due -> {
            item(key = "due") { PageSubHeader("Due today") { Emblem(R.drawable.shape_due, R.drawable.ic_complication_meeting) } }
            block.items.forEachIndexed { index, row -> item(key = "due:$index") { DueCard(row) } }
            more("due", block.more)
        }
        is TodayLook.Gratitude -> {
            item(key = "gratitude") { PageSubHeader("Gratitude") { Emblem(R.drawable.shape_gratitude, R.drawable.ic_today_gratitude) } }
            item(key = "gratitude_lines") {
                StaticCard { block.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) } }
            }
        }
        is TodayLook.Mantra -> item(key = "mantra") {
            Text(
                block.text,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                textAlign = TextAlign.Center,
                fontStyle = FontStyle.Italic,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

/** "+ 5 more on the phone", under a list the phone cut. */
private fun TransformingLazyColumnScope.more(block: String, count: Int) {
    if (count > 0) item(key = "$block:more") { PageNote("+ $count more on the phone") }
}

/** A block's [icon] on one of Material's shapes, in the accent's container (Daily's headings, in small). */
@Composable
private fun Emblem(@DrawableRes shape: Int, @DrawableRes icon: Int) {
    OnShape(shape, EMBLEM, MaterialTheme.colorScheme.tertiaryContainer) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(EMBLEM_ICON), tint = MaterialTheme.colorScheme.onTertiaryContainer)
    }
}

/** [content] in the middle of a [shape] filled with [color]. */
@Composable
private fun OnShape(@DrawableRes shape: Int, size: Dp, color: Color, content: @Composable () -> Unit) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(painterResource(shape), contentDescription = null, modifier = Modifier.fillMaxSize(), tint = color)
        content()
    }
}

/** An emoji [size] high whatever the font size: its shape is fixed. */
@Composable
private fun Emoji(text: String, size: Dp) {
    Text(text, fontSize = with(LocalDensity.current) { size.toSp() }, maxLines = 1)
}

/** A card that only shows: the watch's cards are buttons, which this isn't. */
@Composable
private fun StaticCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        content = content
    )
}

/** The day's forecast: its picture on its shape, its high and its sky. */
@Composable
private fun WeatherCard(weather: TodayLook.Weather) {
    val spoken = listOf(weather.sky, "high of ${weather.temperature}").filter { it.isNotBlank() }.joinToString(", ")
    StaticCard(Modifier.clearAndSetSemantics { contentDescription = "Today's weather: $spoken" }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            OnShape(R.drawable.shape_weather, 50.dp, MaterialTheme.colorScheme.primaryContainer) { Emoji(weather.emoji, 25.dp) }
            Column {
                Text(weather.temperature, style = MaterialTheme.typography.displaySmall, maxLines = 1)
                if (weather.sky.isNotBlank()) {
                    Text(weather.sky, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Today's last check-in on its shape; a tap opens the Mood page. */
@Composable
private fun MoodCard(mood: TodayLook.Mood, onOpen: () -> Unit) {
    val content: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OnShape(R.drawable.shape_mood, 44.dp, MaterialTheme.colorScheme.secondaryContainer) {
                if (mood.face != null) {
                    Emoji(mood.face, 22.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_step_more), contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Spacer(Modifier.width(11.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(mood.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (mood.marked) {
                        Spacer(Modifier.width(4.dp))
                        WaitingMark()
                    }
                }
                Text(mood.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (!mood.tappable) {
        StaticCard(Modifier.semantics(mergeDescendants = true) {}, content)
        return
    }
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        content = content
    )
}

/** The day's health figures, two a row. */
@Composable
private fun FiguresCard(figures: List<TodayLook.Figure>) {
    StaticCard {
        figures.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                row.forEach { figure ->
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = figure.spoken },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(figure.value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(figure.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryPill(recovery: String) {
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(recovery, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer, textAlign = TextAlign.Center)
    }
}

/** A few entries of the timeline, the ones gone by quieter. */
@Composable
private fun TimelineCard(entries: List<TodayLook.Entry>) {
    StaticCard {
        entries.forEach { entry ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).semantics(mergeDescendants = true) {}) {
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    entry.time,
                    // Digits of one width, so every entry's words start at the same place.
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (entry.past) quiet else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline()
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    entry.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.past) quiet else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).alignByBaseline()
                )
            }
        }
    }
}

/** Something due: its words, then what it belongs to and since when, late in the error colour. */
@Composable
private fun DueCard(row: TodayLook.DueRow) {
    StaticCard(Modifier.semantics(mergeDescendants = true) {}) {
        Text(row.title, style = MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val late = MaterialTheme.colorScheme.error
        Text(
            buildAnnotatedString {
                if (row.context.isNotBlank()) append("${row.context} · ")
                if (row.late) withStyle(SpanStyle(color = late)) { append(row.whenDue) } else append(row.whenDue)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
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
private const val ENTRIES_A_CARD = 6
private val ROW_MARK = 18.dp
private val EMBLEM = 26.dp
private val EMBLEM_ICON = 14.dp
