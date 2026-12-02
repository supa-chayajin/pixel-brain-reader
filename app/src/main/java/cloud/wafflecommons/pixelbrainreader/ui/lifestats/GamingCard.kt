package cloud.wafflecommons.pixelbrainreader.ui.lifestats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.games.GameTimeline
import cloud.wafflecommons.pixelbrainreader.data.games.GamingCard as GamingFigures
import cloud.wafflecommons.pixelbrainreader.data.games.GamingInsights
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStats
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStatsRepository
import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Life Stats' gaming (13.6, GV3): the Gaming card's figures and the gaming-day rows of Honest
 * insights, re-read each day and after each games write. A failed read hides the card and gives no
 * rows. Reads the vault's files only: a read-only device shows what was synced.
 */
@HiltViewModel
class GamingStatsViewModel @Inject constructor(
    private val repository: GamingStatsRepository,
    appClock: AppClock
) : ViewModel() {

    sealed interface CardState {
        data object Loading : CardState

        /** No game page, or nothing read: the card isn't drawn. */
        data object Hidden : CardState

        data class Shown(val card: GamingFigures) : CardState
    }

    private val _card = MutableStateFlow<CardState>(CardState.Loading)
    val card: StateFlow<CardState> = _card.asStateFlow()

    private val _insights = MutableStateFlow<List<GamingInsights.Result>>(emptyList())

    /** Sleep and mood on gaming days; empty: no rows. */
    val insights: StateFlow<List<GamingInsights.Result>> = _insights.asStateFlow()

    init {
        viewModelScope.launch {
            combine(appClock.today, repository.changes) { day, _ -> day }.collectLatest { day ->
                _card.value = try {
                    repository.card(day)?.let { CardState.Shown(it) } ?: CardState.Hidden
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    CardState.Hidden
                }
                _insights.value = try {
                    repository.insights(day)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }
    }
}

/**
 * The Gaming card (13.6, GV3), last in Life Stats: this week's and this month's play, twelve weeks
 * of play as bars (this week last), the three games played most over them, and the trophies and
 * achievements earned. Not drawn without a game page.
 */
@Composable
fun GamingCard(viewModel: GamingStatsViewModel = hiltViewModel()) {
    val state by viewModel.card.collectAsStateWithLifecycle()
    val current = state
    if (current is GamingStatsViewModel.CardState.Hidden) return
    val accent = MaterialTheme.colorScheme.secondary
    StatsCard(
        title = "Gaming",
        icon = Icons.Rounded.SportsEsports,
        accent = accent,
        trailing = "${GamingStats.WEEKS} weeks"
    ) {
        when (current) {
            GamingStatsViewModel.CardState.Loading ->
                Text("Reading your play…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is GamingStatsViewModel.CardState.Shown -> GamingFiguresBody(current.card, accent)
            GamingStatsViewModel.CardState.Hidden -> Unit
        }
    }
}

@Composable
private fun GamingFiguresBody(card: GamingFigures, accent: Color) {
    if (card.isEmpty) {
        Text(
            "No play recorded in the last ${GamingStats.WEEKS} weeks.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        StatsTile("This week", GameTimeline.duration(card.weekMinutes), Icons.Rounded.DateRange, accent, Modifier.weight(1f))
        StatsTile("This month", GameTimeline.duration(card.monthMinutes), Icons.Rounded.CalendarMonth, accent, Modifier.weight(1f))
    }
    WeekBars(card, accent)
    if (card.top.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Top games", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            card.top.forEach { game ->
                Text(
                    "${game.title} · ${GameTimeline.duration(game.minutes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    val awards = listOfNotNull(
        awardLine("Trophies", card.trophiesWeek, card.trophiesMonth),
        awardLine("Achievements", card.achievementsWeek, card.achievementsMonth)
    )
    if (awards.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            awards.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "Trophies: N this week · M this month"; null when both are 0. */
private fun awardLine(kind: String, week: Int, month: Int): String? =
    if (week == 0 && month == 0) null else "$kind: $week this week · $month this month"

/** Twelve weeks of play, oldest first, each bar against the largest week; this week in the accent. */
@Composable
private fun WeekBars(card: GamingFigures, accent: Color) {
    val readable = readableOn(accent, MaterialTheme.colorScheme.surfaceContainer)
    val earlier = readable.copy(alpha = 0.4f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val largest = card.weeks.maxOfOrNull { it.minutes }?.takeIf { it > 0 } ?: 1
    val description = "Play per week over ${card.weeks.size} weeks: " +
        card.weeks.joinToString(", ") { GameTimeline.duration(it.minutes) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics { contentDescription = description }
        ) {
            val count = card.weeks.size.coerceAtLeast(1)
            val gap = 4.dp.toPx()
            val bar = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
            val radius = CornerRadius(4.dp.toPx())
            card.weeks.forEachIndexed { index, week ->
                val x = index * (bar + gap)
                drawRoundRect(track, topLeft = Offset(x, 0f), size = Size(bar, size.height), cornerRadius = radius)
                if (week.minutes > 0) {
                    val height = (size.height * week.minutes / largest).coerceAtLeast(2.dp.toPx())
                    drawRoundRect(
                        if (index == card.weeks.lastIndex) readable else earlier,
                        topLeft = Offset(x, size.height - height),
                        size = Size(bar, height),
                        cornerRadius = radius
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "${GamingStats.WEEKS} weeks ago",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text("This week", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * One gaming-day row of Honest insights (13.6, GV3), built like its other rows: play → that
 * night's sleep or the same day's mood, N, where ρ sits, the words, and both kinds of day's
 * averages once each kind has enough days.
 */
@Composable
internal fun GamingInsightRow(result: GamingInsights.Result) {
    val to = if (result.outcome == GamingInsights.Outcome.SLEEP) Icons.Rounded.Bedtime else Icons.Rounded.Mood
    val rho = result.rho?.takeIf { result.enoughDays }
    val positive = MaterialTheme.colorScheme.primary
    val negative = MaterialTheme.colorScheme.tertiary
    val caption = when {
        result.n < HealthInsights.MIN_DAYS -> "Not enough days yet: ${result.n} of ${HealthInsights.MIN_DAYS}"
        result.gamingDays < GamingInsights.MIN_EACH_SIDE || result.otherDays < GamingInsights.MIN_EACH_SIDE ->
            "Not enough of each kind yet: ${result.gamingDays} gaming, ${result.otherDays} other (${GamingInsights.MIN_EACH_SIDE} each)"
        rho == null -> "No variation to compare"
        else -> GamingInsights.words(rho) + " · ρ " + String.format(Locale.ROOT, "%.2f", rho)
    }
    val means = if (result.enoughDays) meansLine(result) else null
    val iconTint = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SportsEsports, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(14.dp))
            Icon(to, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(result.outcome.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            LabelChip("N ${result.n}")
        }
        StrengthBar(rho = rho, positive = positive, negative = negative, description = "${result.outcome.label}: $caption")
        Text(
            caption,
            style = MaterialTheme.typography.bodySmall,
            color = when {
                rho == null -> MaterialTheme.colorScheme.onSurfaceVariant
                rho >= 0 -> readableOn(positive, MaterialTheme.colorScheme.surfaceContainer)
                else -> readableOn(negative, MaterialTheme.colorScheme.surfaceContainer)
            }
        )
        means?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Both kinds of day's averages: sleep as a duration, mood on its 1–5 scale. */
private fun meansLine(result: GamingInsights.Result): String? {
    val gaming = result.gamingMean ?: return null
    val other = result.otherMean ?: return null
    return when (result.outcome) {
        GamingInsights.Outcome.SLEEP ->
            "Gaming days ${GameTimeline.duration(gaming.roundToInt())} · other days ${GameTimeline.duration(other.roundToInt())}"
        GamingInsights.Outcome.MOOD ->
            "Gaming days " + String.format(Locale.ROOT, "%.1f", gaming) + " · other days " + String.format(Locale.ROOT, "%.1f", other)
    }
}
