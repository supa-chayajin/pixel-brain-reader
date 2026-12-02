@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.mood.DayBand
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes
import kotlinx.coroutines.flow.drop
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** What the calendar asks of its page (MoodTabViewModel's actions). */
@Immutable
class MoodCalendarActions(
    val onSelect: (LocalDate) -> Unit,
    val onWeekPage: (Int) -> Unit,
    val onMode: (MoodCalendarMode) -> Unit,
    val onStepMonth: (Int) -> Unit,
    val onStepYear: (Int) -> Unit,
    val onShowMonth: (YearMonth) -> Unit,
    val onToday: () -> Unit
)

/**
 * The calendar (MD8, defaults 13 and 14): the week strip (a fresh tab opens here), which opens in
 * place into the month and the year. Days wear their band against the usual day (MD6), a dot marks
 * a check-in of 1 or 2, the chosen day shows its face, and a highlighted tag rings its days.
 */
@Composable
fun MoodCalendar(state: MoodTabState, actions: MoodCalendarActions, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (state.mode) {
                MoodCalendarMode.WEEK -> WeekStrip(state, actions)
                MoodCalendarMode.MONTH -> MonthView(state, actions)
                MoodCalendarMode.YEAR -> YearView(state, actions)
            }
        }
    }
}

// --- WEEK ---

@Composable
private fun WeekStrip(state: MoodTabState, actions: MoodCalendarActions) {
    val start = MoodCalendarMath.start(state.firstDay, state.today)
    val selectedPage = MoodCalendarMath.pageOf(state.selected, state.firstDay, state.today)
    // Page 0 is the week of the calendar's first day: a new first day starts the strip again.
    val pager = key(start) { rememberPagerState(initialPage = selectedPage) { state.weekCount } }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = MoodCalendarMath.weekLabel(MoodCalendarMath.weekStart(state.selected), state.today),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp)
                .semantics { heading() }
        )
        if (state.selected != state.today) {
            TextButton(onClick = actions.onToday, shapes = ButtonDefaults.shapes()) { Text("Today") }
        }
        CortexIconButton(onClick = { actions.onMode(MoodCalendarMode.MONTH) }) {
            Icon(Icons.Rounded.ExpandMore, contentDescription = "Show the month")
        }
    }

    // The pager follows the chosen day; a far jump (the rows' first read) doesn't scroll through every week.
    LaunchedEffect(pager, selectedPage) {
        if (pager.currentPage != selectedPage) {
            if (abs(pager.currentPage - selectedPage) > 2) pager.scrollToPage(selectedPage) else pager.animateScrollToPage(selectedPage)
        }
    }
    // A swipe moves the chosen day: the same weekday in the week it settles on. The first value
    // is never a swipe: it is the page the pager starts on, which a recreated process restores
    // from its saved state before the effect above can move it to the chosen day.
    val current by rememberUpdatedState(state)
    val onWeekPage by rememberUpdatedState(actions.onWeekPage)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            val shown = current
            if (page != MoodCalendarMath.pageOf(shown.selected, shown.firstDay, shown.today)) onWeekPage(page)
        }
    }

    HorizontalPager(
        state = pager,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                customActions = buildList {
                    if (selectedPage > 0) add(CustomAccessibilityAction("Previous week") { onWeekPage(selectedPage - 1); true })
                    if (selectedPage < state.weekCount - 1) add(CustomAccessibilityAction("Next week") { onWeekPage(selectedPage + 1); true })
                }
            }
    ) { page ->
        val monday = MoodCalendarMath.mondayOf(page, state.firstDay, state.today)
        Row(Modifier.fillMaxWidth()) {
            for (offset in 0L..6L) {
                DayCell(
                    date = monday.plusDays(offset),
                    state = state,
                    size = CellSize.WEEK,
                    onSelect = actions.onSelect,
                    showWeekday = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** A cell's sizes: the chosen day's face, a logged day's circle, an unlogged day's mark, the cell. */
private enum class CellSize(val face: Dp, val logged: Dp, val empty: Dp, val box: Dp) {
    WEEK(44.dp, 36.dp, 32.dp, 48.dp),
    MONTH(36.dp, 30.dp, 26.dp, 40.dp)
}

@Composable
private fun DayCell(
    date: LocalDate,
    state: MoodTabState,
    size: CellSize,
    onSelect: (LocalDate) -> Unit,
    showWeekday: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val view = state.days[date]
    val chosen = date == state.selected
    val pickable = MoodCalendarMath.canPick(date, state.firstDay, state.today)
    val future = date.isAfter(state.today)
    val highlighted = date in state.highlightDays
    val dimmed = state.highlightTag != null && !highlighted
    val description = cellDescription(date, view, state.today, pickable)
    Column(
        modifier = modifier
            .alpha(if (dimmed) 0.38f else 1f)
            .selectable(selected = chosen, enabled = pickable, role = Role.Tab, onClick = { onSelect(date) })
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showWeekday) {
            Text(
                text = date.dayOfWeek.getDisplayName(TextStyle.NARROW, LocalLocale.current.platformLocale),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
        Box(modifier = Modifier.size(size.box).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            val number = date.dayOfMonth.toString()
            when {
                chosen -> ChosenFace(view, state.emojiSet, size.face, date)
                future -> Text(number, style = MaterialTheme.typography.labelLarge, color = scheme.onSurface.copy(alpha = 0.38f))
                view != null -> {
                    val tone = moodBandTone(view.band)
                    Box(
                        modifier = Modifier.size(size.logged).clip(CircleShape).background(tone.container),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(number, style = MaterialTheme.typography.labelLarge, color = tone.content)
                    }
                }
                else -> Box(contentAlignment = Alignment.Center) {
                    NoCheckInMark(size.empty, contentDescription = null)
                    Text(number, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                }
            }
            if (highlighted) {
                Box(Modifier.size(size.box).border(2.dp, scheme.primary, CircleShape))
            }
        }
        // MD6's dot: a check-in of 1 or 2 that day.
        Box(
            Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (view?.hadLow == true) scheme.onSurfaceVariant else Color.Transparent)
        )
    }
}

/** The chosen day: its face on its band's tone (or the no-check-in mark with its number), springing in. */
@Composable
private fun ChosenFace(view: MoodDayView?, set: MoodEmojiSet, size: Dp, date: LocalDate) {
    val scale = remember { Animatable(0.6f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(date) {
        scale.snapTo(0.6f)
        scale.animateTo(1f, spec)
    }
    Box(
        modifier = Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        contentAlignment = Alignment.Center
    ) {
        MoodDayFace(view?.average, view?.band ?: DayBand.UNKNOWN, set, size)
        if (view == null) {
            Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** "<weekday> <day> <month>, <band words>, <average> on average, <n> check-ins" (", a check-in of 1 or 2"). */
private fun cellDescription(date: LocalDate, view: MoodDayView?, today: LocalDate, pickable: Boolean): String {
    val locale = Locale.getDefault()
    val name = "${date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, locale)}"
    if (view == null) return if (pickable) "$name, no check-in" else name
    return buildString {
        append(name)
        MoodText.bandWords(view.band, date == today)?.let { append(", ").append(it) }
        append(", ").append(MoodText.average(view.average)).append(" on average")
        append(", ").append(MoodText.checkIns(view.count))
        if (view.hadLow) append(", a check-in of 1 or 2")
    }
}

// --- MONTH ---

@Composable
private fun MonthView(state: MoodTabState, actions: MoodCalendarActions) {
    val locale = LocalLocale.current.platformLocale
    val month = state.month
    val earliest = YearMonth.from(MoodCalendarMath.start(state.firstDay, state.today))
    val latest = YearMonth.from(state.today)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        CortexIconButton(onClick = { actions.onStepMonth(-1) }, enabled = month.isAfter(earliest)) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous month")
        }
        Text(
            text = "${month.month.getDisplayName(TextStyle.FULL, locale)} ${month.year}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        CortexIconButton(onClick = { actions.onStepMonth(1) }, enabled = month.isBefore(latest)) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next month")
        }
        CortexIconButton(onClick = { actions.onMode(MoodCalendarMode.WEEK) }) {
            Icon(Icons.Rounded.ExpandLess, contentDescription = "Show the week")
        }
    }
    ModeSwitch(state.mode, actions.onMode)
    // The weekday initials, Monday first (default 13).
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        DayOfWeek.entries.forEach { weekday ->
            Text(
                text = weekday.getDisplayName(TextStyle.NARROW, locale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
    MoodCalendarMath.monthCells(month).chunked(7).forEach { week ->
        if (week.all { it == null }) return@forEach
        Row(Modifier.fillMaxWidth()) {
            week.forEach { date ->
                if (date == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    DayCell(
                        date = date,
                        state = state,
                        size = CellSize.MONTH,
                        onSelect = actions.onSelect,
                        showWeekday = false,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Month | Year, a connected group: one choice, read as radio buttons. */
@Composable
private fun ModeSwitch(mode: MoodCalendarMode, onMode: (MoodCalendarMode) -> Unit) {
    val choices = listOf(MoodCalendarMode.MONTH to "Month", MoodCalendarMode.YEAR to "Year")
    ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        choices.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = mode == value,
                onCheckedChange = { if (mode != value) onMode(value) },
                shapes = connectedShapes(index, choices.size),
                modifier = Modifier.weight(1f).connectedChoice(mode == value)
            ) {
                Text(label)
            }
        }
    }
}

// --- YEAR ---

@Composable
private fun YearView(state: MoodTabState, actions: MoodCalendarActions) {
    val year = state.year
    val firstYear = MoodCalendarMath.start(state.firstDay, state.today).year
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        CortexIconButton(onClick = { actions.onStepYear(-1) }, enabled = year > firstYear) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous year")
        }
        Text(
            text = year.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        CortexIconButton(onClick = { actions.onStepYear(1) }, enabled = year < state.today.year) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next year")
        }
        CortexIconButton(onClick = { actions.onMode(MoodCalendarMode.WEEK) }) {
            Icon(Icons.Rounded.ExpandLess, contentDescription = "Show the week")
        }
    }
    ModeSwitch(state.mode, actions.onMode)
    MoodCalendarMath.yearRows(year).forEachIndexed { index, days ->
        YearRow(YearMonth.of(year, index + 1), days, state, actions)
    }
}

/** One month of the year: its label (opens the month) and its days as squares; one node for TalkBack. */
@Composable
private fun YearRow(month: YearMonth, days: List<LocalDate>, state: MoodTabState, actions: MoodCalendarActions) {
    val locale = LocalLocale.current.platformLocale
    val name = month.month.getDisplayName(TextStyle.FULL, locale)
    val logged = days.mapNotNull { state.days[it] }
    val better = logged.count { it.band == DayBand.BETTER }
    val lower = logged.count { it.band == DayBand.LOWER }
    val withCheckIn = if (logged.size == 1) "1 day with a check-in" else "${logged.size} days with a check-in"
    val description = "$name: $withCheckIn, $better better, $lower lower"
    val start = MoodCalendarMath.start(state.firstDay, state.today)
    val opens = !month.isAfter(YearMonth.from(state.today)) && !month.isBefore(YearMonth.from(start))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = description
                if (opens) onClick(label = "Open $name") { actions.onShowMonth(month); true }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = { actions.onShowMonth(month) },
            enabled = opens,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.width(60.dp)
        ) {
            Text(month.month.getDisplayName(TextStyle.SHORT, locale), maxLines = 1)
        }
        YearDays(
            days = days,
            state = state,
            start = start,
            onSelect = actions.onSelect,
            modifier = Modifier
                .weight(1f)
                .height(18.dp)
        )
    }
}

/** A month's days as squares in band tones: a future day an outline, a day before the calendar's first day empty. */
@Composable
private fun YearDays(days: List<LocalDate>, state: MoodTabState, start: LocalDate, onSelect: (LocalDate) -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val better = moodBandTone(DayBand.BETTER).container
    val usual = moodBandTone(DayBand.USUAL).container
    val lower = moodBandTone(DayBand.LOWER).container
    val unknown = moodBandTone(DayBand.UNKNOWN).container
    val outline = scheme.outline
    val dot = scheme.onSurfaceVariant
    val ring = scheme.onSurface
    val highlightRing = scheme.primary
    val today = state.today
    val firstDay = state.firstDay
    Canvas(
        modifier = modifier.pointerInput(days, firstDay, today) {
            detectTapGestures { offset ->
                val slot = size.width / SLOTS.toFloat()
                val date = days.getOrNull((offset.x / slot).toInt()) ?: return@detectTapGestures
                if (MoodCalendarMath.canPick(date, firstDay, today)) onSelect(date)
            }
        }
    ) {
        val slot = size.width / SLOTS
        val gap = 1.5.dp.toPx()
        val side = min(slot - gap, size.height)
        val top = (size.height - side) / 2
        val corner = CornerRadius(side / 4)
        days.forEachIndexed { index, date ->
            if (date.isBefore(start)) return@forEachIndexed
            val topLeft = Offset(index * slot + gap / 2, top)
            val square = Size(side, side)
            val view = state.days[date]
            when {
                date.isAfter(today) -> drawRoundRect(outline.copy(alpha = 0.38f), topLeft, square, corner, style = Stroke(1.dp.toPx()))
                view == null -> drawRoundRect(outline, topLeft, square, corner, style = Stroke(1.dp.toPx()))
                else -> drawRoundRect(
                    when (view.band) {
                        DayBand.BETTER -> better
                        DayBand.USUAL -> usual
                        DayBand.LOWER -> lower
                        DayBand.UNKNOWN -> unknown
                    },
                    topLeft,
                    square,
                    corner
                )
            }
            val center = Offset(topLeft.x + side / 2, top + side / 2)
            if (view?.hadLow == true) drawCircle(dot, radius = 1.dp.toPx(), center = center)
            if (date in state.highlightDays) drawRoundRect(highlightRing, topLeft, square, corner, style = Stroke(1.5.dp.toPx()))
            if (date == state.selected) drawRoundRect(ring, topLeft, square, corner, style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** A year row's day slots: the longest month, so the months line up. */
private const val SLOTS = 31
