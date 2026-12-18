@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveHalo
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The chosen day (MD3, MD7): its face on its band's tone, its average and band, its tags (any tag,
 * people included, shows its days on the calendar: MD11), then today's five faces or, on a past
 * day, "Add a check-in to <day>". A read-only device offers neither (default 16).
 */
@Composable
internal fun MoodDayCard(
    state: MoodTabState,
    onOpenNew: (LocalDate, Int?) -> Unit,
    onTagClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        if (state.loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 44.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
        } else {
            DayCardContent(state, onOpenNew, onTagClick)
        }
    }
}

@Composable
private fun DayCardContent(state: MoodTabState, onOpenNew: (LocalDate, Int?) -> Unit, onTagClick: (String) -> Unit) {
    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val day = state.day
        val isToday = state.selected == state.today
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (day != null) {
                    ExpressiveHalo(color = moodBandTone(day.band).container, size = 72.dp, shape = MaterialShapes.Cookie9Sided) {
                        Text(state.emojiSet.forAverage(day.average), fontSize = 32.sp, modifier = Modifier.clearAndSetSemantics { })
                    }
                } else {
                    NoCheckInMark(40.dp, contentDescription = null)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = MoodText.dayTitle(state.selected, state.today),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.semantics { heading() }
                )
                if (day != null) {
                    Text(
                        "${MoodText.average(day.average)} on average · ${MoodText.checkIns(day.count)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MoodText.bandWords(day.band, isToday)?.let { words ->
                        Text(words, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (state.dayTags.isNotEmpty()) {
            MoodTagLine(
                names = state.dayTags.map { it.first },
                book = state.book,
                counts = state.dayTags.toMap(),
                onTagClick = onTagClick
            )
        }
        if (!state.readOnly) {
            if (isToday) {
                Text("How are you right now?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FacesRow(state.emojiSet, state.words) { score -> onOpenNew(state.today, score) }
            } else {
                FilledTonalButton(onClick = { onOpenNew(state.selected, null) }, shapes = ButtonDefaults.shapes()) {
                    Text(MoodText.addTo(state.selected, state.today))
                }
            }
        }
    }
}

/** Today's five faces (MD3): a tap opens the sheet with that face picked. */
@Composable
private fun FacesRow(set: MoodEmojiSet, words: MoodScoreWords, onPick: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        (1..MoodEmojiSet.SCORES).forEach { score ->
            MoodFace(
                score = score,
                set = set,
                size = 48.dp,
                contentDescription = words.of(score),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Check in") { onPick(score) }
            )
        }
    }
}

/**
 * One check-in (MD7): the time, the face on its mood colour and the score's word; its quadrant and
 * energy, then its words (v14, MM5); what · who · where; the note. A check-in with a quadrant draws
 * its row on that quadrant's tone, everything on it in the tone's content colour (the owner's Q10);
 * one without keeps the plain row. On a writing device a tap fixes it and a sideways swipe deletes
 * it (MD4), with Delete as TalkBack's action (a swipe is no TalkBack gesture).
 */
@Composable
internal fun CheckInRow(
    entry: MoodEntry,
    index: Int,
    count: Int,
    set: MoodEmojiSet,
    words: MoodScoreWords,
    book: MoodTagBook,
    readOnly: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = segmentShape(index, count)
    val tags = MoodTagLook.byCategory(entry.activities, book)
    val meterLine = MoodMeterLook.line(entry)
    val vocabulary = LocalMeterWords.current
    val feelings = MoodMeterLook.words(entry, vocabulary)
    val description = MoodMeterLook.rowDescription(entry, words.of(entry.score), tags, vocabulary)
    // The quadrant's tone (Q10): its container under the row, its content colour for all written on it.
    // A plain row keeps surfaceContainerHigh and onSurface (Surface's own pick for it). A fix that moves
    // the quadrant fades the row to its new tone, as the sheet's wash does.
    val scheme = MaterialTheme.colorScheme
    val tone = MoodMeter.quadrantOf(entry)?.let { MoodQuadrantTones.of(it, scheme) }
    val container by animateColorAsState(tone?.container ?: scheme.surfaceContainerHigh, label = "checkInTone")
    // A Tense row is on errorContainer, the swipe's own colour: its swipe takes the stronger error colour.
    val strongSwipe = MoodMeter.quadrantOf(entry) == MoodQuadrant.TENSE
    DeleteSwipe(enabled = !readOnly, shape = shape, onDelete = onDelete, modifier = modifier, strong = strongSwipe) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(if (!readOnly) Modifier.clickable(onClickLabel = "Fix this check-in", role = Role.Button, onClick = onEdit) else Modifier)
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                    if (!readOnly) customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true })
                },
            shape = shape,
            color = container,
            contentColor = tone?.content ?: scheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .clearAndSetSemantics { }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(entry.time, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    MoodFace(entry.score, set, 32.dp)
                    Text(words.of(entry.score), style = MaterialTheme.typography.titleSmall)
                }
                if (meterLine != null || feelings.isNotEmpty()) {
                    // The Mood Meter's part (MM5): "Calm · Low energy", then the words, close together.
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        meterLine?.let { Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
                        if (feelings.isNotEmpty()) Text(feelings.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (tags.isNotEmpty()) MoodTagLine(names = tags, book = book)
                entry.note?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = tone?.content ?: scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** The swipe to delete (MD4), InboxScreen's TriageSwipe pattern: the row springs back while the list catches up. */
@Composable
private fun DeleteSwipe(
    enabled: Boolean,
    shape: Shape,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    /** error / onError instead of errorContainer, for a row already drawn on errorContainer (Tense). */
    strong: Boolean = false,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val currentOnDelete by rememberUpdatedState(onDelete)
    // One stable callback: SwipeToDismissBox restarts its effect when the lambda changes, which would delete twice.
    val onDismiss = remember(state) {
        { direction: SwipeToDismissBoxValue ->
            if (direction != SwipeToDismissBoxValue.Settled) currentOnDelete()
            scope.launch { state.snapTo(SwipeToDismissBoxValue.Settled) }
            Unit
        }
    }
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = enabled,
        enableDismissFromEndToStart = enabled,
        gesturesEnabled = enabled,
        onDismiss = onDismiss,
        backgroundContent = {
            val direction = state.dismissDirection
            if (direction != SwipeToDismissBoxValue.Settled) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(if (strong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 24.dp),
                    contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val onSwipe = if (strong) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onErrorContainer
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = onSwipe)
                        Text("Delete", style = MaterialTheme.typography.labelLarge, color = onSwipe)
                    }
                }
            }
        }
    ) { content() }
}
