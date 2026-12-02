@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagAliases
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagNameProblem
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveBadge
import cloud.wafflecommons.pixelbrainreader.ui.components.Tone
import cloud.wafflecommons.pixelbrainreader.ui.components.badgeShapeFor
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodFace
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagIcons

/*
 * The Moods page's dialogs (13.5, MD13 and MD14): a tag opened, its rename and its merge, the tag
 * list an old name is mapped to, the bring back of an old name, and the five score words. Each
 * dialog only says what was picked: the page calls the ViewModel, which refuses every vault change
 * on a read-only device (the score words are the device's own).
 */

/** A tag's badge (MD14, the Mood tab's look): its icon in its category's strong colour, on its category's container and shape. */
@Composable
internal fun MoodTagBadge(tag: MoodTag, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val category = MoodTagCategories.of(tag)
    val colors = MoodTagCategories.colors(category, MaterialTheme.colorScheme)
    ExpressiveBadge(
        icon = MoodTagIcons.resolve(tag).image,
        key = tag.name,
        modifier = modifier,
        size = size,
        tone = Tone(colors.container, colors.strong),
        polygon = badgeShapeFor(category.key)
    )
}

/** An old name no tag answers to: the generic icon, neutral. */
@Composable
internal fun OldNameBadge(name: String, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    ExpressiveBadge(
        icon = MoodTagIcons.GENERIC.image,
        key = name,
        modifier = modifier,
        size = size,
        tone = Tone(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
    )
}

/** A tag's category: Activities, People or Places, as a connected group: one choice, read as radio buttons. */
@Composable
internal fun CategoryChoice(selected: MoodTagCategory, onSelect: (MoodTagCategory) -> Unit) {
    val categories = MoodTagCategories.ORDER
    ConnectedButtonRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        categories.forEachIndexed { index, category ->
            ToggleButton(
                checked = category == selected,
                onCheckedChange = { if (category != selected) onSelect(category) },
                shapes = connectedShapes(index, categories.size),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).connectedChoice(category == selected)
            ) {
                Text(MoodTagCategories.title(category), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A tag opened: its category, its icon, Rename, Merge into… (when the list holds another tag) and
 * Remove. A category or an icon applies at once.
 */
@Composable
internal fun TagDialog(
    tag: MoodTag,
    canMerge: Boolean,
    onPickIcon: () -> Unit,
    onCategory: (MoodTagCategory) -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val icon = MoodTagIcons.resolve(tag)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon.image, contentDescription = null) },
        title = { Text(tag.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Category", style = MaterialTheme.typography.labelLarge)
                CategoryChoice(selected = MoodTagCategories.of(tag), onSelect = onCategory)
                DialogAction(icon.image, "Change the icon", onPickIcon)
                DialogAction(Icons.Rounded.DriveFileRenameOutline, "Rename", onRename)
                if (canMerge) DialogAction(Icons.Rounded.Merge, "Merge into…", onMerge)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Done") } },
        dismissButton = {
            TextButton(
                onClick = onRemove,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Remove") }
        }
    )
}

@Composable
private fun DialogAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shapes = ButtonDefaults.shapes()) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/**
 * Rename (MD13): the new name, checked as it is typed (blank, too long, another tag's name). The
 * tag keeps its place, the icon and the category it shows; past check-ins keep their names and read
 * as the new one through the mapping.
 */
@Composable
internal fun RenameTagDialog(tag: MoodTag, book: MoodTagBook, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(tag.name) { mutableStateOf(tag.name) }
    val problem = MoodTagAliases.nameProblem(book, name, except = tag.name)
    val canRename = problem == null && name.trim() != tag.name
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
        title = { Text("Rename ${tag.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New name") },
                    singleLine = true,
                    isError = problem != null,
                    supportingText = if (problem != null) {
                        { Text(nameProblemText(problem)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canRename) onRename(name.trim()) }),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Past check-ins keep their names and show as the new one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.trim()) }, enabled = canRename, shapes = ButtonDefaults.shapes()) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

/** What a typed tag name lacks, in words (the Rename dialog's error line). */
internal fun nameProblemText(problem: MoodTagNameProblem): String = when (problem) {
    MoodTagNameProblem.BLANK -> "Type a name"
    MoodTagNameProblem.TOO_LONG -> "At most ${MoodTagAliases.MAX_NAME} characters"
    MoodTagNameProblem.TAKEN -> "A tag already has this name"
}

/**
 * Merge (MD13): the other tags by category, then, once one is picked, the question. [tag]'s
 * check-ins then read as the one picked, and its icon and category go.
 */
@Composable
internal fun MergeTagDialog(tag: MoodTag, tags: List<MoodTag>, onMerge: (String) -> Unit, onDismiss: () -> Unit) {
    var into by rememberSaveable(tag.name) { mutableStateOf<String?>(null) }
    val others = tags.filter { it.name != tag.name }
    val target = into?.let { name -> others.firstOrNull { it.name == name } }
    if (target == null) {
        TagPickerDialog(
            title = "Merge ${tag.name} into…",
            tags = others,
            onPick = { picked -> into = picked.name },
            onDismiss = onDismiss
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Rounded.Merge, contentDescription = null) },
            title = { Text("Merge ${tag.name} into ${target.name}?") },
            text = { Text("Its check-ins show as ${target.name}, and its icon and category go.") },
            confirmButton = { TextButton(onClick = { onMerge(target.name) }, shapes = ButtonDefaults.shapes()) { Text("Merge") } },
            dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
        )
    }
}

/** The list's tags by category, each with its badge (MD14): a tap picks one. Merge and an old name's mapping use it. */
@Composable
internal fun TagPickerDialog(title: String, tags: List<MoodTag>, onPick: (MoodTag) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (tags.isEmpty()) {
                    Text(
                        "No tags in your list yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                MoodTagCategories.grouped(tags).filter { (_, inCategory) -> inCategory.isNotEmpty() }.forEach { (category, inCategory) ->
                    Text(
                        MoodTagCategories.title(category),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MoodTagCategories.colors(category, MaterialTheme.colorScheme).strong,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() }
                    )
                    inCategory.forEach { tag ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(role = Role.Button) { onPick(tag) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            MoodTagBadge(tag, size = 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(tag.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

/** Bring back (MD13): [name] joins the end of the list, in the category picked (preselected from its icon). */
@Composable
internal fun BringBackDialog(name: String, onBringBack: (MoodTagCategory) -> Unit, onDismiss: () -> Unit) {
    var picked by rememberSaveable(name) { mutableStateOf(MoodTagCategories.guess(MoodTagIcons.defaultKeyFor(name)).key) }
    val category = MoodTagCategory.of(picked) ?: MoodTagCategory.ACTIVITIES
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
        title = { Text("Bring back $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "It joins the end of your list, in the category you pick.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Category", style = MaterialTheme.typography.labelLarge)
                CategoryChoice(selected = category, onSelect = { picked = it.key })
            }
        },
        confirmButton = { TextButton(onClick = { onBringBack(category) }, shapes = ButtonDefaults.shapes()) { Text("Bring back") } },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

/**
 * The five score words (MD14, default 15): one field per face, score 1 to 5, each at most
 * [MoodScoreWords.MAX_LENGTH] characters. Save cleans them (a blank one takes its default word);
 * Reset to defaults brings back the default words at once. This device's own setting: usable on a
 * read-only device.
 */
@Composable
internal fun ScoreWordsDialog(
    words: MoodScoreWords,
    set: MoodEmojiSet,
    onSave: (List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    // Local, synchronous text state (never through a StateFlow), kept through a rotation.
    val typed = rememberSaveable(saver = WORDS_SAVER) { words.words.toMutableStateList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.TextFields, contentDescription = null) },
        title = { Text("Score words") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "The word each face stands for, shown with it on the Mood tab and in the check-in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (score in 1..MoodEmojiSet.SCORES) {
                    val index = score - 1
                    OutlinedTextField(
                        value = typed.getOrElse(index) { "" },
                        onValueChange = { value ->
                            if (index in typed.indices && value.length <= MoodScoreWords.MAX_LENGTH) typed[index] = value
                        },
                        label = { Text("Score $score") },
                        leadingIcon = { MoodFace(score, set, 32.dp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                TextButton(onClick = onReset, shapes = ButtonDefaults.shapes()) { Text("Reset to defaults") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(typed.toList()) }, shapes = ButtonDefaults.shapes()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

private val WORDS_SAVER = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableStateList() }
)
