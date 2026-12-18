package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdit
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordSave
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodQuadrantTones

/**
 * The Mood Meter's words on the Moods page (15.0's MW, the owner's answers of 18 December 2026): a
 * note, then each quadrant's six words under its name; a tap opens [MeterWordDialog]. A device that
 * doesn't write the phone's files shows them only.
 */
@Composable
internal fun MeterWordsSection(words: MeterWords, readOnly: Boolean, onOpen: (slot: Int) -> Unit) {
    // The anchor goes on the section's modifier (SettingsPageSection has no anchor): a search hit lights it whole.
    SettingsPageSection("Mood Meter words", modifier = Modifier.settingsAnchor(SettingsAnchors.METER_WORDS)) {
        row {
            SettingsNote(
                if (readOnly) {
                    "The words your phone offers once a check-in's quadrant is known. Change them on your phone."
                } else {
                    "The words a check-in offers once its quadrant is known, six for each quadrant; your watch offers " +
                        "the same. Tap one to rename it, replace it or put the built-in one back. Changes sync to your vault."
                }
            )
        }
    }
    MoodQuadrant.entries.forEach { quadrant ->
        key(quadrant.key) {
            Column(modifier = Modifier.fillMaxWidth()) {
                QuadrantHeader(quadrant)
                Spacer(Modifier.height(8.dp))
                SettingsGroup {
                    words.slots.withIndex().filter { it.value.quadrant == quadrant }.forEach { (slot, word) ->
                        row {
                            SettingsRow(
                                title = word.label,
                                description = if (words.isBuiltIn(slot)) null else "Built in: ${MoodFeelings.ALL[slot].label}",
                                onClick = if (readOnly) null else { { onOpen(slot) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A quadrant's name over its words, beside a dot of its tone (the check-in sheet's). */
@Composable
private fun QuadrantHeader(quadrant: MoodQuadrant) {
    val tone = MoodQuadrantTones.of(quadrant, MaterialTheme.colorScheme)
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(tone.container))
        Text(MoodFeelings.label(quadrant), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

/**
 * One slot's word (15.0's MW; the owner's answer: each change asks). Rename keeps its key: past
 * check-ins show the new word and the patterns count both as one. Replace gives the new word its own
 * count: past check-ins keep theirs. Put back brings the built-in word back.
 */
@Composable
internal fun MeterWordDialog(
    words: MeterWords,
    slot: Int,
    onRename: (String) -> Unit,
    onReplace: (String) -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    val current = words.slots[slot]
    val builtIn = MoodFeelings.ALL[slot]
    var text by rememberSaveable(slot) { mutableStateOf(current.label) }
    // Rename and Replace refuse the same words (blank, too long, another slot's), and both need a change.
    val check = MeterWordEdits.rename(words, builtIn.key, text)
    val problem = (check as? MeterWordEdit.NoChange)?.outcome?.takeIf { it != MeterWordSave.UNCHANGED }
    val canChange = check is MeterWordEdit.Done
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
        title = { Text("Change “${current.label}”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Word") },
                    singleLine = true,
                    isError = problem != null,
                    supportingText = { Text(problem?.let(::meterWordProblem) ?: "Up to ${MeterWords.MAX_LENGTH} characters") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Rename: your past check-ins show the new word, and the patterns count them together.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Replace: your past check-ins keep “${current.label}”, and the new word starts its own count.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!words.isBuiltIn(slot)) {
                    OutlinedButton(onClick = onRestore, shapes = ButtonDefaults.shapes()) { Text("Put back “${builtIn.label}”") }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onReplace(text) }, enabled = canChange, shapes = ButtonDefaults.shapes()) { Text("Replace") }
                TextButton(onClick = { onRename(text) }, enabled = canChange, shapes = ButtonDefaults.shapes()) { Text("Rename") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

/** What a typed word lacks, in words (the dialog's error line). */
internal fun meterWordProblem(outcome: MeterWordSave): String = when (outcome) {
    MeterWordSave.BLANK -> "Type a word"
    MeterWordSave.TOO_LONG -> "At most ${MeterWords.MAX_LENGTH} characters"
    MeterWordSave.TAKEN -> "Another of the words is already this one"
    MeterWordSave.SAVED, MeterWordSave.UNCHANGED, MeterWordSave.REFUSED -> "This word can't be used"
}
