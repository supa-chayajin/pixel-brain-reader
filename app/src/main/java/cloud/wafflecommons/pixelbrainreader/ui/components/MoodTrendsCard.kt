package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMarks
import cloud.wafflecommons.pixelbrainreader.ui.daily.DailyMoodPoint
import cloud.wafflecommons.pixelbrainreader.ui.theme.ChartPalette
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/**
 * The days' mood line (Daily's vitals, Life Stats), with the heart rate dashed over it. 13.5
 * (MD15): a day without a check-in is a gap in the line, never a dive to the worst face; a run of
 * one day is a dot; a lone point sits in the middle; TalkBack reads the days in one sentence.
 */
@Composable
fun MoodTrendsCard(
    moodTrend: List<DailyMoodPoint>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(8.dp)) {
        Spacer(modifier = Modifier.height(24.dp))
        if (moodTrend.isEmpty()) {
            Text("No mood data yet.", style = MaterialTheme.typography.bodyMedium)
        } else {
            MoodSparklineContent(moodTrend)
        }
    }
}

/** Runs of consecutive points with a check-in (score >= 1): one path each; a run of one is a dot. */
internal fun moodTrendSegments(points: List<DailyMoodPoint>): List<IntRange> = runsOf(points) { it.score >= 1f }

/** One sentence for TalkBack: "Mood over 7 days: <weekday> <average>, <weekday> no check-in, …". */
internal fun moodTrendSummary(points: List<DailyMoodPoint>, locale: Locale = Locale.getDefault()): String {
    val days = points.joinToString(", ") { point ->
        val weekday = point.date.dayOfWeek.getDisplayName(DateTextStyle.FULL, locale)
        if (point.score >= 1f) "$weekday ${String.format(Locale.ENGLISH, "%.1f", point.score)}" else "$weekday no check-in"
    }
    val span = if (points.size == 1) "1 day" else "${points.size} days"
    return "Mood over $span: $days"
}

/** Point [index]'s x among [size] points across [width]: a lone point in the middle. */
internal fun moodTrendX(index: Int, size: Int, width: Float): Float =
    if (size <= 1) width / 2f else index * width / (size - 1)

/** The runs of consecutive indices of [points] that [present] keeps, in order. */
private fun runsOf(points: List<DailyMoodPoint>, present: (DailyMoodPoint) -> Boolean): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    var start = -1
    points.forEachIndexed { index, point ->
        if (present(point)) {
            if (start < 0) start = index
        } else if (start >= 0) {
            runs += start until index
            start = -1
        }
    }
    if (start >= 0) runs += start..points.lastIndex
    return runs
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoodSparklineContent(trend: List<DailyMoodPoint>) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val revealProgress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "moodTrendReveal"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val dateStyle = MaterialTheme.typography.labelSmall.copy(
        color = onSurfaceVariant,
        fontSize = 10.sp
    )
    val textMeasurer = rememberTextMeasurer()
    val segments = remember(trend) { moodTrendSegments(trend) }
    val heartRuns = remember(trend) { runsOf(trend) { it.avgBpm > 0 } }
    val summary = remember(trend) { moodTrendSummary(trend) }

    // Graph Area
    Box(modifier = Modifier
        .fillMaxWidth()
        .height(140.dp)
        .semantics { contentDescription = summary }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (trend.isEmpty()) return@Canvas

            val width = size.width
            val height = size.height
            val topPadding = 20.dp.toPx()
            val graphHeight = height - topPadding - 25.dp.toPx()

            fun xOf(index: Int): Float = moodTrendX(index, trend.size, width)

            fun getY(score: Float): Float {
                 val normalized = (score - 1f) / 4f
                 val clamped = normalized.coerceIn(0f, 1f)
                 return (topPadding + graphHeight) - (clamped * graphHeight * revealProgress)
            }

            // One path and one fill per run of days with a check-in: a day without one breaks the line.
            segments.filter { it.first < it.last }.forEach { run ->
                val path = Path()
                run.forEach { index ->
                    val y = getY(trend[index].score)
                    if (index == run.first) path.moveTo(xOf(index), y) else path.lineTo(xOf(index), y)
                }

                val fillPath = Path()
                fillPath.addPath(path)
                fillPath.lineTo(xOf(run.last), height)
                fillPath.lineTo(xOf(run.first), height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(primaryColor.copy(alpha = 0.2f), Color.Transparent),
                        startY = 0f,
                        endY = height
                    )
                )

                drawPath(
                    path = path,
                    color = primaryColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // --- HR Overlay: broken the same way, at a day without a reading ---
            fun getHrY(bpm: Int): Float {
                 val minBpm = 50f
                 val maxBpm = 130f
                 val normalized = (bpm.toFloat() - minBpm) / (maxBpm - minBpm)
                 val clamped = normalized.coerceIn(0f, 1f)
                 return (topPadding + graphHeight) - (clamped * graphHeight * revealProgress)
            }

            heartRuns.filter { it.first < it.last }.forEach { run ->
                val hrPath = Path()
                run.forEach { index ->
                    val y = getHrY(trend[index].avgBpm)
                    if (index == run.first) hrPath.moveTo(xOf(index), y) else hrPath.lineTo(xOf(index), y)
                }
                drawPath(
                    path = hrPath,
                    color = ChartPalette.HeartRate.copy(alpha = 0.7f),
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    )
                )
            }
            val dateFormatter = java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.getDefault())

            // Points & Overlay text
            trend.forEachIndexed { index, point ->
                val x = xOf(index)

                // Draw Date Label (X-Axis)
                val dateStr = point.date.format(dateFormatter)
                val dateLayout = textMeasurer.measure(text = dateStr, style = dateStyle)
                val dateX = x - (dateLayout.size.width / 2f)
                val dateY = height - dateLayout.size.height // Very bottom

                drawText(
                    textLayoutResult = dateLayout,
                    topLeft = Offset(dateX, dateY)
                )

                // Draw HR Label
                if (point.avgBpm > 0) {
                    val yHr = getHrY(point.avgBpm)
                    val hrText = "${point.avgBpm}"
                    val hrStyle = TextStyle(color = ChartPalette.HeartRate, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    val hrLayout = textMeasurer.measure(text = hrText, style = hrStyle)

                    drawText(
                        textLayoutResult = hrLayout,
                        topLeft = Offset(x - (hrLayout.size.width / 2f), yHr - hrLayout.size.height - 4.dp.toPx())
                    )
                }

                // Draw Mood Point and Label: every day with a check-in, a lone one included (a dot).
                if (point.score >= 1f) {
                    val y = getY(point.score)
                    drawCircle(color = surfaceColor, radius = 6.dp.toPx(), center = Offset(x, y))
                    drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = Offset(x, y))

                    val emojiStr = if (point.emoji == MoodMarks.NO_CHECK_IN) "•" else point.emoji
                    val emojiStyle = TextStyle(fontSize = 14.sp)
                    val emojiLayout = textMeasurer.measure(text = emojiStr, style = emojiStyle)

                    val scoreStr = String.format(java.util.Locale.US, "%.1f", point.score)
                    val scoreStyle = TextStyle(color = primaryColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    val scoreLayout = textMeasurer.measure(text = scoreStr, style = scoreStyle)

                    val emojiX = x - (emojiLayout.size.width / 2f)
                    // Push emoji high enough to fit score below it and above the circle dot
                    val emojiY = y - emojiLayout.size.height - scoreLayout.size.height - 8.dp.toPx()

                    val scoreX = x - (scoreLayout.size.width / 2f)
                    val scoreY = emojiY + emojiLayout.size.height + 2.dp.toPx()

                    drawText(
                        textLayoutResult = emojiLayout,
                        topLeft = Offset(emojiX, emojiY)
                    )

                    drawText(
                        textLayoutResult = scoreLayout,
                        topLeft = Offset(scoreX, scoreY)
                    )
                }
            }
    }
}
}
