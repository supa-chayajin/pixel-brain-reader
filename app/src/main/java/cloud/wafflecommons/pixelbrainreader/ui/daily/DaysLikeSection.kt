package cloud.wafflecommons.pixelbrainreader.ui.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.days.DayLine
import cloud.wafflecommons.pixelbrainreader.data.days.DaysLikeRepository
import cloud.wafflecommons.pixelbrainreader.data.days.SimilarDay
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.components.DailyBlockHeader
import cloud.wafflecommons.pixelbrainreader.ui.components.SegmentedGroup
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodFace
import cloud.wafflecommons.pixelbrainreader.ui.mood.NoCheckInMark
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** One past day in Days like this: its note, its mood (null: none, or hidden), its line. */
data class DaysLikeRow(val day: LocalDate, val path: String, val moodAverage: Double?, val line: String)

/** The block's content for [today]; [moodHidden] under screen-share safe. */
data class DaysLike(val today: LocalDate, val rows: List<DaysLikeRow>, val moodHidden: Boolean)

/**
 * Days like this (13.6, SB4): the past days most like today. Read again when the day or the mode
 * changes, each time the app comes back and each time Daily shows ([reload]); reads only. Nothing on a
 * read-only device (the AI is off there).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DaysLikeViewModel @Inject constructor(
    private val repository: DaysLikeRepository,
    modesRepository: ModesRepository,
    appClock: AppClock
) : ViewModel() {

    private val reads = MutableStateFlow(0)

    val days: StateFlow<DaysLike?> =
        combine(appClock.today, modesRepository.visibility, reads) { today, visibility, _ -> today to visibility }
            .mapLatest { (today, visibility) -> load(today, visibility) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { appClock.foregroundEvents.collect { reads.update { it + 1 } } }
    }

    /** Read again: today's writing or mood may have changed since. */
    fun reload() = reads.update { it + 1 }

    private suspend fun load(today: LocalDate, visibility: Visibility): DaysLike {
        if (VaultWriteGate.readOnly) return DaysLike(today, emptyList(), visibility.hideHealth)
        val similar = try {
            repository.likeToday(today, visibility)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList() // the model can't start, a read failed: the block hides
        }
        return DaysLike(today, similar.map { rowOf(it, visibility.hideHealth) }, visibility.hideHealth)
    }

    companion object {
        /** A similar day as the block shows it: no mood under screen-share safe. */
        fun rowOf(day: SimilarDay, hideHealth: Boolean) = DaysLikeRow(
            day = day.day,
            path = day.facts.path,
            moodAverage = if (hideHealth) null else day.facts.moodAverage,
            line = DayLine.of(day.facts, hideHealth)
        )
    }
}

private val DAY_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

/** A row per similar day: its mood, its date and its line; a tap opens the day's note. */
@Composable
fun DaysLikeSection(
    days: DaysLike,
    emojiSet: MoodEmojiSet,
    words: MoodScoreWords,
    onOpenDay: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DailyBlockHeader(icon = Icons.Rounded.EventRepeat, title = "Days like this", modifier = Modifier.padding(horizontal = 4.dp))
        SegmentedGroup {
            days.rows.forEach { row ->
                DayRow(row = row, moodHidden = days.moodHidden, emojiSet = emojiSet, words = words, onClick = { onOpenDay(row.path) })
            }
        }
    }
}

@Composable
private fun DayRow(row: DaysLikeRow, moodHidden: Boolean, emojiSet: MoodEmojiSet, words: MoodScoreWords, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(FACE_SIZE), contentAlignment = Alignment.Center) {
                val average = row.moodAverage
                when {
                    moodHidden -> Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = "Mood hidden by screen-share safe",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    average != null -> {
                        val score = DayLine.moodScore(average)
                        MoodFace(score = score, set = emojiSet, size = FACE_SIZE, contentDescription = "Mood: ${words.of(score)}")
                    }
                    else -> NoCheckInMark(size = FACE_SIZE)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.day.format(DAY_TITLE),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = row.line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val FACE_SIZE = 36.dp
