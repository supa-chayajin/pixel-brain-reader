@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.experiments.Experiments
import cloud.wafflecommons.pixelbrainreader.data.mood.Comparison
import cloud.wafflecommons.pixelbrainreader.data.mood.DayPart
import cloud.wafflecommons.pixelbrainreader.data.mood.MonthPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterPatternsResult
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.PartPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantTags
import cloud.wafflecommons.pixelbrainreader.data.mood.TagPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.TagPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.TagQuadrantPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.Verdict
import cloud.wafflecommons.pixelbrainreader.data.mood.WeekPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.WordCount
import cloud.wafflecommons.pixelbrainreader.data.mood.WordPatterns
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveBadge
import cloud.wafflecommons.pixelbrainreader.ui.components.Tone
import cloud.wafflecommons.pixelbrainreader.ui.components.badgeShapeFor
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.StatsCard
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.StatsTile
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.readableOn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * "What moves my mood" on the Mood tab (13.5, MD10–MD12): through the day, your tags, month by
 * month, this week. Each day counts once, by its average; a row reads clear only when its 95 %
 * interval leaves out zero (and its checks agree), and never says why (never "X makes you…").
 * v14 (MM6, the owner's Q11) adds the Mood Meter's four: energy through the day, tags by quadrant,
 * the quadrant mix by week and month, and the words named most, each after its sibling.
 */

/**
 * The patterns' items, in order: the heading with its window, then (once read) the four parts and
 * the footer. The day parts sit four in a row only where their card has room for it. Each Mood
 * Meter card follows its sibling (energy after the parts, tags by quadrant after the tags, the mix
 * and the words after the months); while the window holds nothing on the Mood Meter, one small card
 * takes the mix's place instead of the four.
 */
internal fun LazyListScope.moodPatternsItems(
    patterns: MoodPatternsState,
    book: MoodTagBook,
    today: LocalDate,
    onWindow: (Int) -> Unit,
    onTag: (String) -> Unit,
    onOpenMoodSettings: () -> Unit
) {
    item(key = "patterns") { MoodPatternsHeader(patterns, today, onWindow, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    val result = patterns.result ?: return
    val meter = result.meter
    val showsMeter = !MoodMeterPatternsLook.isEmpty(meter)
    item(key = "patterns:parts") { PartsCard(result.parts, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    if (showsMeter) {
        item(key = "patterns:energy") { EnergyPartsCard(meter.energyParts, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    }
    item(key = "patterns:tags") { TagsCard(result.tags, book, onTag, onOpenMoodSettings, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    if (showsMeter) {
        item(key = "patterns:tag-quadrants") { TagQuadrantsCard(meter.tags, book, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    }
    item(key = "patterns:months") { MonthsCard(result.months, today, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    if (showsMeter) {
        item(key = "patterns:meter-mix") { MeterMixCard(meter, today, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
        item(key = "patterns:words") { WordsCard(meter.words, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    } else {
        item(key = "patterns:meter-mix") { MeterNothingYetCard(Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    }
    item(key = "patterns:week") { WeekCard(result.week, result.streak, Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
    item(key = "patterns:footer") { PatternsFooter(Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
}

/** The heading, the 3 · 6 · 12 months switch (MD12, kept on the device) and the window's dates. */
@Composable
private fun MoodPatternsHeader(state: MoodPatternsState, today: LocalDate, onWindow: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "What moves my mood",
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.semantics { heading() }
        )
        ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
            MoodPatterns.WINDOWS.forEachIndexed { index, months ->
                ToggleButton(
                    checked = state.months == months,
                    onCheckedChange = { if (state.months != months) onWindow(months) },
                    shapes = connectedShapes(index, MoodPatterns.WINDOWS.size),
                    modifier = Modifier.weight(1f).connectedChoice(state.months == months)
                ) {
                    Text("$months months", maxLines = 1)
                }
            }
        }
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LoadingIndicator(modifier = Modifier.size(32.dp))
                Text("Reading your days…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.result?.let { result ->
            Text(
                "From ${MoodText.shortDate(result.from, today)} to ${MoodText.shortDate(result.to, today)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// --- Through the day ---

@Composable
private fun PartsCard(parts: List<PartPattern>, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    StatsCard(title = "Through the day", icon = Icons.Rounded.Schedule, accent = accent, modifier = modifier) {
        // Four in a row only where each tile keeps room for its figure and its words; two by two
        // elsewhere: a phone, and the tab's left pane on a wide window, which is about half of it.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= PARTS_FOUR_IN_A_ROW) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                parts.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { part -> PartTile(part, accent, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** The width from which the four day parts fit in one row (about 120 dp a tile). */
private val PARTS_FOUR_IN_A_ROW = 520.dp

@Composable
private fun PartTile(pattern: PartPattern, accent: Color, modifier: Modifier = Modifier) {
    val comparison = pattern.comparison
    val verdict = comparison.verdict
    val words = MoodPatterns.words(comparison)
    val clear = verdict != Verdict.NOT_ENOUGH && verdict != Verdict.CANT_TELL
    val difference = comparison.difference
    val value = when {
        verdict == Verdict.NOT_ENOUGH -> "—"
        clear && difference != null -> Experiments.amount(Experiments.Outcome.MOOD, difference)
        else -> "≈"
    }
    val note = if (verdict == Verdict.NOT_ENOUGH) "${comparison.n} of ${MoodPatterns.MIN_DAYS} days" else "$words · ${MoodText.days(comparison.n)}"
    val sentence = buildString {
        append(pattern.part.label).append(", ").append(words)
        if (clear) append(", ").append(value)
        append(", ").append(MoodText.days(comparison.n))
    }
    StatsTile(
        label = partLabel(pattern.part),
        value = value,
        icon = partIcon(pattern.part),
        accent = accent,
        note = note,
        modifier = modifier.clearAndSetSemantics { contentDescription = sentence }
    )
}

/** "Night · 00–06". */
private fun partLabel(part: DayPart): String =
    "${part.label} · ${String.format(Locale.ROOT, "%02d", part.fromHour)}–${String.format(Locale.ROOT, "%02d", part.toHour)}"

private fun partIcon(part: DayPart): ImageVector = when (part) {
    DayPart.NIGHT -> Icons.Rounded.Bedtime
    DayPart.MORNING -> Icons.Rounded.WbTwilight
    DayPart.AFTERNOON -> Icons.Rounded.WbSunny
    DayPart.EVENING -> Icons.Rounded.LightMode
}

// --- Energy through the day (v14, MM6) ---

/**
 * The Mood Meter's energy through the day (the owner's Q11): each part against the rest of the same
 * day, as "Through the day" reads the mood, in energy steps (low 1, medium 2, high 3). A check-in
 * without an energy counts on neither side.
 */
@Composable
private fun EnergyPartsCard(parts: List<PartPattern>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.secondary
    StatsCard(title = "Energy through the day", icon = Icons.Rounded.Bolt, accent = accent, modifier = modifier) {
        Text(
            "Each part of the day against the rest of the same day, in energy steps: low 1, medium 2, high 3.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        // PartsCard's grid: four in a row only where each tile keeps room for its figure and its words.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= PARTS_FOUR_IN_A_ROW) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                parts.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { part -> EnergyPartTile(part, accent, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** A part's energy as PartTile draws the mood's: its label and icon, the figure, the words; one TalkBack sentence. */
@Composable
private fun EnergyPartTile(pattern: PartPattern, accent: Color, modifier: Modifier = Modifier) {
    val tile = MoodMeterPatternsLook.energyTile(pattern)
    StatsTile(
        label = partLabel(pattern.part),
        value = tile.value,
        icon = partIcon(pattern.part),
        accent = accent,
        note = tile.note,
        modifier = modifier.clearAndSetSemantics { contentDescription = tile.description }
    )
}

// --- Your tags ---

@Composable
private fun TagsCard(tags: TagPatterns, book: MoodTagBook, onTag: (String) -> Unit, onOpenMoodSettings: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    StatsCard(title = "Your tags", icon = Icons.Rounded.Sell, accent = scheme.tertiary, modifier = modifier) {
        Text(
            "Activities and places: the days with each against the days without.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        if (tags.compared.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tags.compared.forEachIndexed { index, pattern ->
                    TagRow(pattern, book, index, tags.compared.size, onTag)
                }
            }
        }
        val minimum = MoodPatterns.MIN_DAYS
        if (tags.fewWith.isNotEmpty()) {
            Text(
                "Not enough days yet: " + tags.fewWith.joinToString(", ") { "${it.tag} ${it.comparison.n}" } +
                    " (days with each, of $minimum)",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        if (tags.fewWithout.isNotEmpty()) {
            Text(
                "On almost every day: " + tags.fewWithout.joinToString(", ") { "${it.tag} ${it.comparison.nOther ?: 0}" } +
                    " (days without each, of $minimum)",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        if (tags.notCompared.isNotEmpty()) {
            val count = tags.notCompared.size
            val names = if (count == 1) "1 tag name isn't compared yet" else "$count tag names aren't compared yet"
            Text(
                "$names: give them a category or map them in Settings › Life OS › Moods",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            TextButton(onClick = onOpenMoodSettings, shapes = ButtonDefaults.shapes()) { Text("Open Moods settings") }
        }
        if (tags.compared.isEmpty() && tags.fewWith.isEmpty() && tags.fewWithout.isEmpty() && tags.notCompared.isEmpty()) {
            Text(
                "No activity or place tags in these months yet.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        Text(
            "People tags show on your check-ins but are never compared.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

/** A compared tag: its badge, its days and difference, the interval, and the words. A tap shows its days. */
@Composable
private fun TagRow(pattern: TagPattern, book: MoodTagBook, index: Int, count: Int, onTag: (String) -> Unit) {
    val comparison = pattern.comparison
    val scheme = MaterialTheme.colorScheme
    val colors = MoodTagCategories.colors(pattern.category, scheme)
    val icon = book.tagFor(pattern.tag)?.let { MoodTagIcons.resolve(it) } ?: MoodTagIcons.GENERIC
    val difference = comparison.difference?.let { Experiments.amount(Experiments.Outcome.MOOD, it) }
    val low = comparison.low
    val high = comparison.high
    val interval = if (low != null && high != null) {
        "between ${Experiments.amount(Experiments.Outcome.MOOD, low)} and ${Experiments.amount(Experiments.Outcome.MOOD, high)}"
    } else {
        "no interval yet"
    }
    val shape = segmentShape(index, count)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "Show its days on the calendar") { onTag(pattern.tag) },
        shape = shape,
        color = scheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveBadge(
                icon = icon.image,
                key = pattern.tag,
                size = 36.dp,
                tone = Tone(colors.container, colors.strong),
                polygon = badgeShapeFor(pattern.category.key)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(pattern.tag, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull("on ${MoodText.days(comparison.n)}", difference).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                IntervalStrip(comparison, interval)
                Text(MoodPatterns.words(comparison), style = MaterialTheme.typography.labelMedium, color = verdictColor(comparison.verdict))
            }
        }
    }
}

/** The verdict's colour: primary for a clear higher one, tertiary for a clear lower one, outline for can't tell. */
@Composable
private fun verdictColor(verdict: Verdict): Color {
    val scheme = MaterialTheme.colorScheme
    val accent = when (verdict) {
        Verdict.HIGHER, Verdict.A_LITTLE_HIGHER -> scheme.primary
        Verdict.LOWER, Verdict.A_LITTLE_LOWER -> scheme.tertiary
        Verdict.CANT_TELL, Verdict.NOT_ENOUGH -> scheme.outline
    }
    return readableOn(accent, scheme.surfaceContainerHigh)
}

/**
 * The interval (§4.8): an axis of ± max(0.5, |low|, |high|) with a tick at zero, the interval a bar
 * and the mean a dot, in the verdict's colour. TalkBack reads "between <low> and <high>".
 */
@Composable
private fun IntervalStrip(comparison: Comparison, description: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val color = verdictColor(comparison.verdict)
    val track = scheme.surfaceContainerHighest
    val tick = scheme.outline
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .semantics { contentDescription = description }
    ) {
        val mean = comparison.difference ?: return@Canvas
        val low = comparison.low
        val high = comparison.high
        val span = max(0.5, max(abs(low ?: 0.0), max(abs(high ?: 0.0), abs(mean))))
        val radius = size.height / 2
        val middle = size.width / 2
        fun x(value: Double): Float = middle + (value / span).toFloat().coerceIn(-1f, 1f) * (middle - radius)
        val y = size.height / 2
        val bar = 6.dp.toPx()
        drawRoundRect(track, topLeft = Offset(0f, y - bar / 2), size = Size(size.width, bar), cornerRadius = CornerRadius(bar / 2))
        drawLine(tick, Offset(middle, 1f), Offset(middle, size.height - 1f), strokeWidth = 1.5.dp.toPx())
        if (low != null && high != null) {
            val left = x(min(low, high))
            val right = x(max(low, high))
            drawLine(color.copy(alpha = 0.55f), Offset(left, y), Offset(right, y), strokeWidth = bar, cap = StrokeCap.Round)
        }
        drawCircle(color, radius = radius * 0.8f, center = Offset(x(mean), y))
    }
}

// --- Tags by quadrant (v14, MM6) ---

/**
 * Tags by quadrant (the owner's Q11): for each quadrant, in the Meter's order and on its tone, the
 * activities and places whose check-ins show it clearly more often than the window's other check-ins
 * do, over the check-ins with a quadrant only (14.1, Q89; People never, MD11). Under 14 check-ins a
 * side, one line instead.
 */
@Composable
private fun TagQuadrantsCard(tags: TagQuadrantPatterns, book: MoodTagBook, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    StatsCard(title = "Tags by quadrant", icon = Icons.Rounded.Style, accent = scheme.primary, modifier = modifier) {
        Text(
            "On your check-ins with a quadrant: the activities and places that show one quadrant more often than your other check-ins.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        if (tags.compared == 0) {
            Text(MoodMeterPatternsLook.noTagsLine(tags.waiting), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        } else {
            val rows = MoodMeterPatternsLook.quadrantRows(tags)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEachIndexed { index, row -> QuadrantTagsRow(row, book, index, rows.size) }
            }
            Text(
                MoodMeterPatternsLook.tagCounts(tags.compared, tags.waiting),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/**
 * A quadrant's segmented row on its tone (the owner's Q10 and Q15), its text in the tone's content
 * colour as on the Mood tab's check-in rows: the quadrant's name, then each leaning tag with its
 * icon and "72% of its check-ins with a quadrant · 40% of the others", or why none shows. One TalkBack item.
 */
@Composable
private fun QuadrantTagsRow(row: QuadrantTags, book: MoodTagBook, index: Int, count: Int) {
    val tone = MoodQuadrantTones.of(row.quadrant, MaterialTheme.colorScheme)
    val description = MoodMeterPatternsLook.quadrantDescription(row)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = segmentShape(index, count),
        color = tone.container,
        contentColor = tone.content
    ) {
        Column(
            modifier = Modifier
                .clearAndSetSemantics { contentDescription = description }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(MoodFeelings.label(row.quadrant), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (row.leans.isEmpty()) {
                Text(MoodMeterPatternsLook.quadrantEmptyLine(row), style = MaterialTheme.typography.bodyMedium)
            } else {
                row.leans.forEach { lean ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MoodTagLine(names = listOf(lean.tag), book = book)
                        Text(MoodMeterPatternsLook.shares(lean), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// --- Month by month ---

@Composable
private fun MonthsCard(months: MonthPattern, today: LocalDate, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.secondary
    val locale = LocalLocale.current.platformLocale
    StatsCard(title = "Month by month", icon = Icons.Rounded.CalendarMonth, accent = accent, modifier = modifier) {
        val qualifying = months.months.filter { it.days >= MoodPatterns.MONTH_MIN_DAYS && !it.average.isNaN() }
        if (qualifying.isEmpty()) {
            Text(
                "Not enough days yet: a month counts from ${MoodPatterns.MONTH_MIN_DAYS} days with a check-in.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
        } else {
            val axis = MoodCalendarMath.axisFor(qualifying.map { it.average })
            val line = readableOn(accent, scheme.surfaceContainer)
            val description = buildString {
                append("Your mood month by month")
                months.highest?.let { append(", highest ").append(monthName(it.month, today)).append(" at ").append(MoodText.average(it.average)) }
                months.lowest?.let { append(", lowest ").append(monthName(it.month, today)).append(" at ").append(MoodText.average(it.average)) }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .semantics { contentDescription = description }
            ) {
                val count = months.months.size
                val slot = size.width / count
                val radius = 4.dp.toPx()
                val range = (axis.endInclusive - axis.start).takeIf { it > 0 } ?: 1.0
                fun y(value: Double): Float = radius + (size.height - 2 * radius) * (1f - ((value - axis.start) / range).toFloat().coerceIn(0f, 1f))
                var previous: Offset? = null
                months.months.forEachIndexed { index, month ->
                    // A month under MONTH_MIN_DAYS is a gap: the line breaks there and it is never ranked.
                    if (month.days < MoodPatterns.MONTH_MIN_DAYS || month.average.isNaN()) {
                        previous = null
                        return@forEachIndexed
                    }
                    val point = Offset(slot * index + slot / 2, y(month.average))
                    previous?.let { drawLine(line, it, point, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round) }
                    drawCircle(line, radius = radius, center = point)
                    previous = point
                }
            }
            Row(modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }) {
                months.months.forEach { month ->
                    Text(
                        month.month.month.getDisplayName(TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        months.highest?.let {
            Text("Highest: ${monthName(it.month, today)} · ${MoodText.average(it.average)}", style = MaterialTheme.typography.bodyMedium)
        }
        months.lowest?.let {
            Text("Lowest: ${monthName(it.month, today)} · ${MoodText.average(it.average)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** "November", with its year when it isn't [today]'s. */
private fun monthName(month: YearMonth, today: LocalDate): String {
    val name = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    return if (month.year != today.year) "$name ${month.year}" else name
}

// --- On the Mood Meter: the quadrant mix (v14, MM6) ---

/**
 * The quadrant mix (the owner's Q11): the last 8 weeks (the one under way last) or every month the
 * window touches, one bar a period. Each check-in counts, by its own quadrant (14.1, Q89: 14.0
 * counted each day once); its segment takes the quadrant's tone (Q15), the check-ins without one a
 * thin line. The Weeks · Months choice lives on the screen only.
 */
@Composable
private fun MeterMixCard(meter: MoodMeterPatternsResult, today: LocalDate, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val locale = LocalLocale.current.platformLocale
    var period by rememberSaveable { mutableStateOf(MoodMeterPatternsLook.Period.DEFAULT) }
    val bars = remember(meter.weeks, meter.months, period, today, locale) {
        when (period) {
            MoodMeterPatternsLook.Period.WEEKS -> MoodMeterPatternsLook.weekBars(meter.weeks, today, locale)
            MoodMeterPatternsLook.Period.MONTHS -> MoodMeterPatternsLook.monthBars(meter.months, today, locale)
        }
    }
    StatsCard(title = "On the Mood Meter", icon = Icons.Rounded.GridView, accent = scheme.tertiary, modifier = modifier) {
        Text(
            "Each check-in by its own quadrant.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        val choices = MoodMeterPatternsLook.Period.entries
        ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
            choices.forEachIndexed { index, choice ->
                ToggleButton(
                    checked = period == choice,
                    onCheckedChange = { period = choice },
                    shapes = connectedShapes(index, choices.size),
                    modifier = Modifier.weight(1f).connectedChoice(period == choice)
                ) {
                    Text(choice.label, maxLines = 1)
                }
            }
        }
        MixBars(bars)
        QuadrantLegend(withUnplaced = MoodMeterPatternsLook.hasUnplaced(bars))
    }
}

/**
 * The bars one under another. The labels and the counts sit in columns as wide as their widest
 * text, measured, so every bar starts and ends at the same place whatever the font size; where that
 * leaves a bar too short to read, each bar goes under its label and count instead.
 */
@Composable
private fun MixBars(bars: List<MoodMeterPatternsLook.Bar>) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (labelWidth, lineWidth) = remember(bars, labelStyle, measurer, density) {
        val widest = { texts: List<String> ->
            with(density) { (texts.maxOfOrNull { measurer.measure(it, labelStyle, maxLines = 1).size.width } ?: 0).toDp() } + MIX_TEXT_SLACK
        }
        widest(bars.map { it.label }) to widest(bars.filter { it.segments.isNotEmpty() }.map { it.line })
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth - labelWidth - lineWidth - MIX_GAP * 2 < MIX_BAR_MIN_WIDTH
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            bars.forEach { bar -> MixBarRow(bar, labelWidth, lineWidth, stacked) }
        }
    }
}

/** One period, one TalkBack item ("Week of 7 December: Calm 3 days, …"): its label, its bar, "5 of 7 days". */
@Composable
private fun MixBarRow(bar: MoodMeterPatternsLook.Bar, labelWidth: Dp, lineWidth: Dp, stacked: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelMedium
    val described = Modifier
        .fillMaxWidth()
        .clearAndSetSemantics { contentDescription = bar.description }
    if (stacked) {
        Column(modifier = described, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MIX_GAP)) {
                Text(bar.label, style = labelStyle, modifier = Modifier.weight(1f))
                Text(bar.line, style = labelStyle, color = muted)
            }
            if (bar.segments.isNotEmpty()) SegmentedBar(bar.segments, Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = described, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MIX_GAP)) {
            Text(bar.label, style = labelStyle, maxLines = 1, softWrap = false, modifier = Modifier.width(labelWidth))
            if (bar.segments.isEmpty()) {
                // A period without a check-in says so where its bar would be.
                Text(bar.line, style = labelStyle, color = muted, maxLines = 1, modifier = Modifier.weight(1f))
            } else {
                SegmentedBar(bar.segments, Modifier.weight(1f))
                Text(
                    bar.line,
                    style = labelStyle,
                    color = muted,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(lineWidth)
                )
            }
        }
    }
}

/**
 * A period's check-ins as a thin bar, Wrapped's Mood Meter bar: each quadrant as wide as its check-ins
 * in its tone's container, in the Meter's order, the check-ins without a quadrant a thin line, 2 dp apart.
 * Decorative: its row says it in words.
 */
@Composable
private fun SegmentedBar(segments: List<MoodMeterPatternsLook.Segment>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(MIX_BAR_HEIGHT)
            .clip(CircleShape),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        segments.filter { it.checkIns > 0 }.forEach { segment ->
            val quadrant = segment.quadrant
            if (quadrant == null) {
                // The check-ins without a quadrant: a thin line along the bar, never a fill a quadrant's tone could match.
                Box(Modifier.weight(segment.checkIns.toFloat()).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(UNPLACED_LINE)
                            .background(scheme.outline, CircleShape)
                    )
                }
            } else {
                Box(
                    Modifier
                        .weight(segment.checkIns.toFloat())
                        .fillMaxHeight()
                        .background(MoodQuadrantTones.of(quadrant, scheme).container)
                )
            }
        }
    }
}

/** The four quadrants' keys in the Meter's order, and the line's when a bar shows check-ins without one. Decorative for TalkBack. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuadrantLegend(withUnplaced: Boolean) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        MoodQuadrant.entries.forEach { quadrant ->
            LegendKey(MoodQuadrantTones.of(quadrant, scheme).container, MoodFeelings.label(quadrant))
        }
        if (withUnplaced) LegendKey(scheme.outline, MoodMeterPatternsLook.UNPLACED, line = true)
    }
}

/** A swatch (a dot, or a short line for the days without a quadrant) and its name, in a text colour. */
@Composable
private fun LegendKey(color: Color, name: String, line: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(width = 10.dp, height = if (line) UNPLACED_LINE else 10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The bars' thickness, as Wrapped's Mood Meter bar. */
private val MIX_BAR_HEIGHT = 12.dp

/** The line that stands for the days without a quadrant, in a bar and in the legend. */
private val UNPLACED_LINE = 2.dp

/** The space between a bar, its label and its count. */
private val MIX_GAP = 12.dp

/** A bar shorter than this is hard to read: the label and the count then go above it. */
private val MIX_BAR_MIN_WIDTH = 96.dp

/** Room past a measured text, so a label never wraps on a rounding. */
private val MIX_TEXT_SLACK = 2.dp

// --- Words you named (v14, MM6) ---

/** The words named most (the owner's Q11), most days first, each on its quadrant's tone with its days. Nothing to tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordsCard(words: WordPatterns, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    StatsCard(title = "Words you named", icon = Icons.Rounded.FormatQuote, accent = scheme.secondary, modifier = modifier) {
        if (words.words.isEmpty()) {
            Text("No words named in these months yet.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                words.words.forEach { word -> WordPill(word) }
            }
            Text(MoodMeterPatternsLook.wordCheckIns(words.checkIns), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

/** "Grateful · 12 days" on the word's quadrant tone (a neutral one for a word this version doesn't know); one TalkBack item. */
@Composable
private fun WordPill(word: WordCount) {
    val scheme = MaterialTheme.colorScheme
    val vocabulary = LocalMeterWords.current
    val tone = MoodMeterPatternsLook.wordQuadrant(word, vocabulary)?.let { MoodQuadrantTones.of(it, scheme) }
    val description = MoodMeterPatternsLook.wordDescription(word, vocabulary)
    Surface(
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        shape = CircleShape,
        color = tone?.container ?: scheme.surfaceContainerHighest,
        contentColor = tone?.content ?: scheme.onSurface
    ) {
        Text(
            MoodMeterPatternsLook.wordLabel(word, vocabulary),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/**
 * The window holds nothing on the Mood Meter yet ([MoodMeterPatternsLook.isEmpty]): this one small
 * card stands in the mix's place instead of the four, so 14.0's first days show no wall of empty cards.
 */
@Composable
private fun MeterNothingYetCard(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    StatsCard(title = "On the Mood Meter", icon = Icons.Rounded.GridView, accent = scheme.tertiary, modifier = modifier) {
        Text(
            "Nothing in these months is on the Mood Meter yet. Check-ins that land in a quadrant or name a word " +
                "fill these patterns, as do energies given at two times of one day; today's join them tomorrow.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
    }
}

// --- This week ---

@Composable
private fun WeekCard(week: WeekPattern, streak: Int, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    val locale = LocalLocale.current.platformLocale
    StatsCard(title = "This week", icon = Icons.Rounded.DateRange, accent = accent, modifier = modifier) {
        Text(MoodText.weekHeadline(week), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val lastDay = week.lastDay
        if (lastDay != null && (week.thisWeek != null || week.lastWeek != null)) {
            val sides = listOfNotNull(
                week.thisWeek?.let { "${MoodText.average(it)} this week" },
                week.lastWeek?.let { "${MoodText.average(it)} last week" }
            )
            val monday = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, locale)
            val span = if (lastDay.dayOfWeek == DayOfWeek.MONDAY) "on $monday" else "$monday to ${lastDay.dayOfWeek.getDisplayName(TextStyle.FULL, locale)}"
            Text("${sides.joinToString(" · ")}, $span", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        week.usualMove?.let { move ->
            Text(
                if (move < 0.05) "Your weeks barely move" else "Your weeks usually move by ${MoodText.average(move)}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        val days = when (streak) {
            0 -> "No streak yet"
            1 -> "1 day in a row"
            else -> "$streak days in a row"
        }
        StatsTile(label = "Check-in streak", value = days, icon = Icons.Rounded.Whatshot, accent = accent, modifier = Modifier.fillMaxWidth())
    }
}

/** MD12: what the figures are, and what they never say. */
@Composable
private fun PatternsFooter(modifier: Modifier = Modifier) {
    Text(
        "Your mood counts each day once, by its average; the Mood Meter counts each check-in. " +
            "These go with your mood; they don't say why. " +
            "With many tags, about one row in twenty can look clear by chance.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp)
    )
}
