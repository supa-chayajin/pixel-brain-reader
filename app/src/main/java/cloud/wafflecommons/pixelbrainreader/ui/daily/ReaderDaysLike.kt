package cloud.wafflecommons.pixelbrainreader.ui.daily

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import cloud.wafflecommons.pixelbrainreader.data.days.DaysLikeRepository
import cloud.wafflecommons.pixelbrainreader.data.days.DaysLikeResult
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.components.SegmentedGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import javax.inject.Inject

/**
 * The reader's Days like this (13.6, SB4, the owner's answer of 2026-12-02): the days most like the
 * daily note being read. A past day is compared through its stored vector (the model never loads),
 * today through what Daily's block reads. Reads only, off the main thread (the repository's IO).
 */
@HiltViewModel
class ReaderDaysLikeViewModel @Inject constructor(
    private val repository: DaysLikeRepository,
    private val modesRepository: ModesRepository,
    private val appClock: AppClock
) : ViewModel() {

    /** The days like [day] now; a failure reads as "no similar day yet". */
    suspend fun similarTo(day: LocalDate): DaysLikeResult = try {
        repository.likeDay(day, appClock.today.value, modesRepository.visibility.value)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DaysLikeResult.Found(emptyList())
    }
}

/**
 * A card after a daily note's text in the reader: up to five similar days with Daily's rows (date,
 * mood face, one line); a tap opens that day's note, so the owner hops from day to day. It computes
 * only once it is about to show (its top within a screen of the visible part) and stops if it leaves
 * first, like Daily's block in its fold. [hideHealth] (screen-share safe) hides the faces, tags, mood
 * notes and health at once. Nothing on a read-only device.
 */
@Composable
fun ReaderDaysLikeCard(
    day: LocalDate,
    hideHealth: Boolean,
    emojiSet: MoodEmojiSet,
    words: MoodScoreWords,
    onOpenDay: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderDaysLikeViewModel = hiltViewModel()
) {
    if (!ReadOnlyIndexing.indexes) return
    // A new day starts afresh: never the previous note's days under this one.
    key(day) {
        var near by remember { mutableStateOf(false) }
        val windowHeight = LocalWindowInfo.current.containerSize.height
        // Once per note: scrolling away and back again never reads it twice (today's would load the model).
        val result by produceState<DaysLikeResult?>(initialValue = null, near) {
            if (near && value == null) value = viewModel.similarTo(day)
        }
        SectionCard(
            title = "Days like this",
            icon = Icons.Rounded.EventRepeat,
            modifier = modifier.onGloballyPositioned { coordinates ->
                val close = coordinates.positionInWindow().y < windowHeight * NEAR_SCREENS
                if (close != near) near = close
            }
        ) {
            when (val found = result) {
                null -> QuietLine("Looking for the days like this one…")
                DaysLikeResult.NotIndexed -> QuietLine("Similar days appear once the days are indexed.")
                DaysLikeResult.NothingWritten -> QuietLine("Nothing was recorded that day, so there's nothing to compare it with.")
                is DaysLikeResult.Found -> if (found.days.isEmpty()) {
                    QuietLine("No similar day yet.")
                } else {
                    val rows = remember(found, hideHealth) { found.days.map { DaysLikeViewModel.rowOf(it, hideHealth) } }
                    SegmentedGroup {
                        rows.forEach { row ->
                            DayRow(
                                row = row,
                                moodHidden = hideHealth,
                                emojiSet = emojiSet,
                                words = words,
                                onClick = { onOpenDay(row.path) },
                                // On the card's own container, a step up so each row stands out.
                                color = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuietLine(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The card counts as about to show while its top is within this many window heights. */
private const val NEAR_SCREENS = 2f
