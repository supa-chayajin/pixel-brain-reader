@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes

/**
 * New game (13.7, NG, the owner's A10): the title (one line, required), the kind (every template,
 * Other by default) and Backlog / Next / Playing as one connected choice. Create writes the page
 * from the kind's template in a folder of its own, as the console syncs do; a title a page already
 * has, or a place already taken, says so here and offers what is there instead, and a title that
 * looks like a page's asks first (the owner's A15: Create anyway). The dialog stays while a Create
 * runs. Shown only on a writing device (the tab offers no button otherwise).
 */
@Composable
internal fun NewGameDialog(
    state: NewGameUiState,
    onCreate: (title: String, kind: GameTemplate, gameState: GameState, anyway: Boolean) -> Unit,
    onTitleChange: () -> Unit,
    onOpenPage: (String) -> Unit,
    onOpenNote: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(GameTemplate.OTHER) }
    var gameState by rememberSaveable { mutableStateOf(NewGameLines.STATES.first()) }
    val canCreate = remember(title) { NewGameLines.canCreate(title) } && !state.creating
    // "Looks like…" asked: Create becomes Create anyway, until the title changes.
    val asking = state.refusal?.anyway == true
    val create = { if (canCreate) onCreate(title, kind, gameState, asking) }

    AlertDialog(
        onDismissRequest = { if (!state.creating) onDismiss() },
        title = { Text("New game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { typed ->
                        // One line: a pasted line break would only become a space in the page's title.
                        title = typed.replace('\n', ' ').replace('\r', ' ')
                        onTitleChange()
                    },
                    label = { Text("Title") },
                    singleLine = true,
                    enabled = !state.creating,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { create() }),
                    modifier = Modifier.fillMaxWidth()
                )
                KindMenu(selected = kind, enabled = !state.creating, onSelect = { kind = it })
                Text(
                    "State",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { heading() }
                )
                StateChoice(selected = gameState, enabled = !state.creating, onSelect = { gameState = it })
                state.refusal?.let { refusal ->
                    RefusalLines(refusal, onOpenPage = onOpenPage, onOpenNote = onOpenNote)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = create, enabled = canCreate, shapes = ButtonDefaults.shapes()) {
                Text(
                    when {
                        state.creating -> "Creating…"
                        asking -> "Create anyway"
                        else -> "Create"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.creating, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
        }
    )
}

/** The kind: every template by its label, in the templates' order (Other last). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindMenu(selected: GameTemplate, enabled: Boolean, onSelect: (GameTemplate) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded && enabled, onExpandedChange = { expanded = it && enabled }) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            enabled = enabled,
            label = { Text("Kind") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            GameTemplate.entries.forEach { template ->
                DropdownMenuItem(
                    text = { Text(template.label) },
                    onClick = {
                        onSelect(template)
                        expanded = false
                    }
                )
            }
        }
    }
}

/** Backlog / Next / Playing: one choice, a connected group TalkBack reads as radio buttons. */
@Composable
private fun StateChoice(selected: GameState, enabled: Boolean, onSelect: (GameState) -> Unit) {
    val states = NewGameLines.STATES
    ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        states.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { if (option != selected) onSelect(option) },
                enabled = enabled,
                shapes = connectedShapes(index, states.size),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).connectedChoice(option == selected)
            ) {
                Text(option.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Why nothing was written, and the page (or the note) that is there instead, one tap away. */
@Composable
private fun RefusalLines(refusal: NewGameRefusal, onOpenPage: (String) -> Unit, onOpenNote: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            refusal.message,
            style = MaterialTheme.typography.bodyMedium,
            // A question (Create anyway) isn't an error.
            color = if (refusal.anyway) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
        )
        val pagePath = refusal.pagePath
        val notePath = refusal.notePath
        when {
            pagePath != null -> TextButton(onClick = { onOpenPage(pagePath) }, shapes = ButtonDefaults.shapes()) {
                Text("Open ${refusal.pageTitle ?: "the page"}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            notePath != null -> TextButton(onClick = { onOpenNote(notePath) }, shapes = ButtonDefaults.shapes()) {
                Text("Open the note")
            }
        }
    }
}
