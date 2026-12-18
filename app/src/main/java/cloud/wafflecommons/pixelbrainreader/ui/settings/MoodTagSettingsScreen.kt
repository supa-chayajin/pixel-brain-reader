@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagUsage
import cloud.wafflecommons.pixelbrainreader.data.mood.TagUse
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.ReorderHandle
import cloud.wafflecommons.pixelbrainreader.ui.components.ReorderMath
import cloud.wafflecommons.pixelbrainreader.ui.components.ReorderState
import cloud.wafflecommons.pixelbrainreader.ui.components.rememberReorderState
import cloud.wafflecommons.pixelbrainreader.ui.components.reorderActions
import cloud.wafflecommons.pixelbrainreader.ui.components.reorderable
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodFace
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagIcons
import cloud.wafflecommons.pixelbrainreader.ui.mood.TagIconPickerSheet
import cloud.wafflecommons.pixelbrainreader.ui.utils.HapticHelper.performHapticClick
import cloud.wafflecommons.pixelbrainreader.ui.utils.HapticHelper.performHapticSuccess
import cloud.wafflecommons.pixelbrainreader.ui.utils.HapticHelper.performHapticTick
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Settings › Moods (13.4, S10; route `mood_tags`, the 12.x Mood Tags page): the faces of this
 * device's moods, and the mood tags. 13.5 (MD13, MD14) adds the score words, each tag's uses, its
 * rename and merge, and the old tag names of the check-ins.
 *
 * - **Faces**: the set every mood on this device wears, its five faces on their mood colours with
 *   the owner's words for the scores. This device's own: usable on a read-only device.
 * - **Tags**: the list the check-in sheet offers, in three categories (Activities, People, Places;
 *   the owner's M1), each tag with its uses and days. It lives in the vault
 *   ([cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository]): editing it only
 *   changes what the check-in *offers* from now on, past moods keep their own tags. A tag's ≡ drags
 *   it within its category (S5), a tap opens it (its icon, its category, Rename, Merge into…, Remove).
 * - **Old tag names**: the check-ins' names no tag answers to, unmapped ones first, then the mapped
 *   ones; each is mapped to a tag or brought back. The day files stay as written: every read goes
 *   through the mapping (`mood_tags.json`'s `aliases`).
 *
 * A read-only device shows the tags and the old names without the controls.
 */
@Composable
fun MoodTagSettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: MoodTagSettingsViewModel = hiltViewModel()
) {
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val book by viewModel.book.collectAsStateWithLifecycle()
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val oldNames by viewModel.oldNames.collectAsStateWithLifecycle()
    val moodEmojiSet by viewModel.moodEmojiSet.collectAsStateWithLifecycle()
    val scoreWords by viewModel.scoreWords.collectAsStateWithLifecycle()
    val readOnly = VaultWriteGate.readOnly
    var newTag by rememberSaveable { mutableStateOf("") }
    // The icon picked for the tag being typed; null = its default.
    var newTagIcon by rememberSaveable { mutableStateOf<String?>(null) }
    // The category picked for the tag being typed; null = the guess from its icon (M3).
    var newTagCategory by rememberSaveable { mutableStateOf<String?>(null) }
    // Whose icon the picker is choosing: an existing tag's name, or the tag being typed.
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingForNewTag by rememberSaveable { mutableStateOf(false) }
    // The tag whose dialog is open, the one being renamed, the one being merged.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var merging by rememberSaveable { mutableStateOf<String?>(null) }
    // The old name being mapped to a tag, the one being brought back.
    var mapping by rememberSaveable { mutableStateOf<String?>(null) }
    var bringingBack by rememberSaveable { mutableStateOf<String?>(null) }
    var wordsOpen by rememberSaveable { mutableStateOf(false) }
    // The Mood Meter word being changed, by its slot (15.0's MW).
    var meterSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    val meterWords by viewModel.meterWords.collectAsStateWithLifecycle()
    val view = LocalView.current

    val newIcon = MoodTagIcons.forKey(newTagIcon) ?: MoodTagIcons.resolve(MoodTag(newTag.trim()))
    val newCategory = MoodTagCategory.of(newTagCategory) ?: MoodTagCategories.guess(newIcon.key)

    fun commitNewTag() {
        val trimmed = newTag.trim()
        if (trimmed.isNotBlank()) {
            view.performHapticSuccess()
            viewModel.addTag(trimmed, newTagIcon, newCategory.key)
            newTag = ""
            newTagIcon = null
            newTagCategory = null
        }
    }

    val pickedTag = pickingFor?.let { name -> tags.firstOrNull { it.name == name } }
    val editedTag = editing?.let { name -> tags.firstOrNull { it.name == name } }
    val renamedTag = renaming?.let { name -> tags.firstOrNull { it.name == name } }
    val mergedTag = merging?.let { name -> tags.firstOrNull { it.name == name } }
    // A tag removed while its picker or one of its dialogs is open (here or by a sync) closes them.
    LaunchedEffect(pickingFor, pickedTag) {
        if (pickingFor != null && pickedTag == null) pickingFor = null
    }
    LaunchedEffect(editing, editedTag) {
        if (editing != null && editedTag == null) editing = null
    }
    LaunchedEffect(renaming, renamedTag) {
        if (renaming != null && renamedTag == null) renaming = null
    }
    LaunchedEffect(merging, mergedTag) {
        if (merging != null && mergedTag == null) merging = null
    }
    if (pickedTag != null) {
        val name = pickedTag.name
        TagIconPickerSheet(
            title = "Icon for “$name”",
            selectedKey = pickedTag.icon?.takeIf { MoodTagIcons.forKey(it) != null },
            defaultKey = MoodTagIcons.defaultKeyFor(name),
            onPick = { key ->
                view.performHapticTick()
                viewModel.setIcon(name, key)
                pickingFor = null
            },
            onUseDefault = {
                view.performHapticTick()
                viewModel.setIcon(name, null)
                pickingFor = null
            },
            onDismiss = { pickingFor = null }
        )
    }
    if (pickingForNewTag) {
        TagIconPickerSheet(
            title = newTag.trim().takeIf { it.isNotEmpty() }?.let { "Icon for “$it”" } ?: "Icon for the new tag",
            selectedKey = newTagIcon,
            defaultKey = MoodTagIcons.defaultKeyFor(newTag.trim()),
            onPick = { key ->
                view.performHapticTick()
                newTagIcon = key
                pickingForNewTag = false
            },
            onUseDefault = {
                view.performHapticTick()
                newTagIcon = null
                pickingForNewTag = false
            },
            onDismiss = { pickingForNewTag = false }
        )
    }
    if (editedTag != null && !readOnly) {
        TagDialog(
            tag = editedTag,
            canMerge = tags.any { it.name != editedTag.name },
            onPickIcon = {
                view.performHapticClick()
                editing = null
                pickingFor = editedTag.name
            },
            onCategory = { picked ->
                view.performHapticTick()
                viewModel.setCategory(editedTag.name, picked)
            },
            onRename = {
                view.performHapticClick()
                editing = null
                renaming = editedTag.name
            },
            onMerge = {
                view.performHapticClick()
                editing = null
                merging = editedTag.name
            },
            onRemove = {
                view.performHapticClick()
                editing = null
                viewModel.removeTag(editedTag.name)
            },
            onDismiss = { editing = null }
        )
    }
    if (renamedTag != null && !readOnly) {
        RenameTagDialog(
            tag = renamedTag,
            book = book,
            onRename = { newName ->
                view.performHapticSuccess()
                renaming = null
                viewModel.rename(renamedTag, newName)
            },
            onDismiss = { renaming = null }
        )
    }
    if (mergedTag != null && !readOnly) {
        MergeTagDialog(
            tag = mergedTag,
            tags = tags,
            onMerge = { into ->
                view.performHapticSuccess()
                merging = null
                viewModel.merge(mergedTag.name, into)
            },
            onDismiss = { merging = null }
        )
    }
    val mapped = mapping
    if (mapped != null && !readOnly) {
        TagPickerDialog(
            title = "Map $mapped to a tag",
            tags = tags,
            onPick = { tag ->
                view.performHapticSuccess()
                mapping = null
                viewModel.mapOldName(mapped, tag.name)
            },
            onDismiss = { mapping = null }
        )
    }
    val broughtBack = bringingBack
    if (broughtBack != null && !readOnly) {
        BringBackDialog(
            name = broughtBack,
            onBringBack = { category ->
                view.performHapticSuccess()
                bringingBack = null
                viewModel.bringBack(broughtBack, category)
            },
            onDismiss = { bringingBack = null }
        )
    }
    // The score words are this device's own: a read-only device edits them too (default 15).
    if (wordsOpen) {
        ScoreWordsDialog(
            words = scoreWords,
            set = moodEmojiSet,
            onSave = { typed ->
                view.performHapticSuccess()
                wordsOpen = false
                viewModel.setScoreWords(typed)
            },
            onReset = {
                view.performHapticTick()
                wordsOpen = false
                viewModel.resetScoreWords()
            },
            onDismiss = { wordsOpen = false }
        )
    }

    meterSlot?.let { slot ->
        MeterWordDialog(
            words = meterWords,
            slot = slot,
            onRename = { text ->
                view.performHapticClick()
                viewModel.renameMeterWord(slot, text)
                meterSlot = null
            },
            onReplace = { text ->
                view.performHapticClick()
                viewModel.replaceMeterWord(slot, text)
                meterSlot = null
            },
            onRestore = {
                view.performHapticClick()
                viewModel.restoreMeterWord(slot)
                meterSlot = null
            },
            onDismiss = { meterSlot = null }
        )
    }

    SettingsPageScaffold(page = SettingsPage.MOODS, onBack = onNavigateBack) {
        // Faces: this device's own setting.
        SettingsPageSection("Faces") {
            row {
                SettingsRow(
                    title = "Mood faces",
                    description = "The faces of your moods on this device: the check-in, the history, the stats and the " +
                        "widgets. Moods you already logged change face too.",
                    icon = Icons.Rounded.Mood,
                    anchor = SettingsAnchors.FACES,
                    below = {
                        MoodEmojiSetDropdown(
                            selected = moodEmojiSet,
                            onSelect = { set ->
                                view.performHapticTick()
                                viewModel.selectMoodEmojiSet(set.id)
                            }
                        )
                        FacesPreview(moodEmojiSet, scoreWords)
                    }
                )
            }
            row {
                // The words are the description, not the trailing slot: five words of up to 20 characters
                // would crowd the title out.
                SettingsRow(
                    title = "Score words",
                    description = scoreWords.words.joinToString(" · "),
                    icon = Icons.Rounded.TextFields,
                    anchor = SettingsAnchors.SCORE_WORDS,
                    onClick = { wordsOpen = true }
                )
            }
        }

        // The tags live in the vault: read only here on a read-only device.
        if (readOnly) ReadOnlyNotice()
        SettingsPageSection("Tags") {
            row {
                SettingsNote(
                    text = if (readOnly) {
                        "These are the tags your phone offers when you log a mood. Change them, their icons and their " +
                            "categories on your phone."
                    } else {
                        "Tags offered when you log a mood, in three categories. Tap a tag to rename it, merge it, or change " +
                            "its icon or its category; long-press its ≡ to move it within its category. Changes sync to " +
                            "your vault. Existing mood entries keep the tags they were saved with."
                    },
                    modifier = Modifier.settingsAnchor(SettingsAnchors.TAGS)
                )
            }
            if (!readOnly) {
                row {
                    AddTagRow(
                        name = newTag,
                        onNameChange = { newTag = it },
                        icon = newIcon.image,
                        category = newCategory,
                        onPickIcon = {
                            view.performHapticClick()
                            pickingForNewTag = true
                        },
                        onCategory = { category ->
                            view.performHapticTick()
                            newTagCategory = category.key
                        },
                        onAdd = ::commitNewTag
                    )
                }
            }
        }

        if (tags.isEmpty()) {
            SettingsGroup { row { SettingsNote(if (readOnly) "No tags yet." else "No tags yet. Add one above.") } }
        } else {
            MoodTagCategories.grouped(tags).forEach { (category, inCategory) ->
                key(category.key) {
                    CategoryGroup(
                        category = category,
                        inCategory = inCategory,
                        usage = usage,
                        readOnly = readOnly,
                        onOpen = { name ->
                            view.performHapticClick()
                            editing = name
                        },
                        onDrop = { name, target -> viewModel.moveWithinCategoryTo(name, target) },
                        onStep = { name, up ->
                            view.performHapticTick()
                            viewModel.moveWithinCategory(name, up)
                        }
                    )
                }
            }
        }

        // The anchor goes on the section's modifier (SettingsPageSection has no anchor): a search hit lights it whole.
        SettingsPageSection("Old tag names", modifier = Modifier.settingsAnchor(SettingsAnchors.OLD_NAMES)) {
            row {
                SettingsNote(
                    "Names in your check-ins that aren't in your list. Map each one to a tag, or bring it back. " +
                        "Your day files stay as written."
                )
            }
            val names = oldNames
            when {
                names == null -> row { ReadingCheckIns() }
                names.isEmpty() -> row { SettingsNote("Every name in your check-ins is in your list.") }
                else -> names.forEach { old ->
                    row {
                        OldNameRow(
                            old = old,
                            mappedTag = if (old.mappedTo != null) book.tagFor(old.name) else null,
                            readOnly = readOnly,
                            onMap = {
                                view.performHapticClick()
                                mapping = old.name
                            },
                            onBringBack = {
                                view.performHapticClick()
                                bringingBack = old.name
                            }
                        )
                    }
                }
            }
        }

        MeterWordsSection(
            words = meterWords,
            readOnly = readOnly,
            onOpen = { slot ->
                view.performHapticClick()
                meterSlot = slot
            }
        )
    }
}

/** The five faces of [set] on their mood colours, score 1 (worst) to 5 (best), each with its word under it (MD14). */
@Composable
private fun FacesPreview(set: MoodEmojiSet, words: MoodScoreWords) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (score in 1..MoodEmojiSet.SCORES) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                MoodFace(score, set, 44.dp)
                Spacer(Modifier.height(4.dp))
                // A word can be 20 characters: one line, as wide as its face's column.
                Text(
                    words.of(score),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * A category's tags as a segmented group, under its title: a drag within the group saves the tag
 * at its new place at the drop ([onDrop]); a screen reader's "Move up" / "Move down" steps it past
 * its neighbour ([onStep]). [usage]: null until the check-ins are read.
 */
@Composable
private fun CategoryGroup(
    category: MoodTagCategory,
    inCategory: List<MoodTag>,
    usage: MoodTagUsage?,
    readOnly: Boolean,
    onOpen: (String) -> Unit,
    onDrop: (String, Int) -> Unit,
    onStep: (String, Boolean) -> Unit
) {
    var working by remember(inCategory) { mutableStateOf(inCategory) }
    // The tag this drag moves: the one at the first move's start.
    var moving by remember { mutableStateOf<String?>(null) }
    val reorder = rememberReorderState(
        onMove = { from, to ->
            if (moving == null) moving = working.getOrNull(from)?.name
            working = ReorderMath.moved(working, from, to)
        },
        onDrop = {
            moving?.let { name -> working.indexOfFirst { it.name == name }.takeIf { it >= 0 }?.let { onDrop(name, it) } }
            moving = null
        },
        scrollBy = rememberSettingsScrollBy()
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        CategoryHeader(category, inCategory.size)
        Spacer(Modifier.height(8.dp))
        SettingsGroup {
            if (working.isEmpty()) row { SettingsNote("No tags here yet.") }
            working.forEachIndexed { index, tag ->
                row {
                    TagLine(
                        tag = tag,
                        uses = usage?.let { usesOf(it.byTag[tag.name]) },
                        index = index,
                        count = working.size,
                        reorder = reorder,
                        readOnly = readOnly,
                        onOpen = { onOpen(tag.name) },
                        onStep = { up -> onStep(tag.name, up) }
                    )
                }
            }
        }
    }
}

/** A category's title over its tags, in the category's own color, with how many it holds. */
@Composable
private fun CategoryHeader(category: MoodTagCategory, count: Int) {
    val color = MoodTagCategories.colors(category, MaterialTheme.colorScheme).strong
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(MoodTagCategories.icon(category), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(
            "${MoodTagCategories.title(category)} · $count",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

/**
 * A tag: its ≡ handle (a writing device only), its badge in its category's colours and shape, its
 * name and its uses ([uses], null while the check-ins are read); a tap opens it.
 */
@Composable
private fun TagLine(
    tag: MoodTag,
    uses: String?,
    index: Int,
    count: Int,
    reorder: ReorderState,
    readOnly: Boolean,
    onOpen: () -> Unit,
    onStep: (up: Boolean) -> Unit
) {
    val dragged = reorder.draggedKey == tag.name
    Surface(
        shape = LocalSegmentPosition.current.shape,
        color = if (dragged) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = if (dragged) 4.dp else 0.dp,
        // reorderable lifts the dragged tag above its neighbours (and while it settles back).
        modifier = Modifier
            .fillMaxWidth()
            .let { if (readOnly) it else it.reorderable(reorder, tag.name, index) }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !readOnly, onClickLabel = "Edit ${tag.name}", role = Role.Button, onClick = onOpen)
                .reorderActions(index, count, onMove = { from, to -> onStep(to < from) }, onDrop = {}, enabled = !readOnly)
                .padding(start = if (readOnly) 20.dp else 4.dp, end = 20.dp, top = 6.dp, bottom = 6.dp)
        ) {
            if (!readOnly) ReorderHandle(state = reorder, key = tag.name, index = index)
            MoodTagBadge(tag)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    tag.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (uses != null) {
                    Text(
                        uses,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * An old name (MD13): its badge (its tag's once mapped, else the neutral one), the name ("old →
 * tag" once mapped) with its own uses, and on a writing device a menu: map it (again) or bring it
 * back.
 */
@Composable
private fun OldNameRow(
    old: OldName,
    mappedTag: MoodTag?,
    readOnly: Boolean,
    onMap: () -> Unit,
    onBringBack: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Surface(
        shape = LocalSegmentPosition.current.shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = if (readOnly) 20.dp else 8.dp, top = 10.dp, bottom = 10.dp)
        ) {
            if (mappedTag != null) MoodTagBadge(mappedTag) else OldNameBadge(old.name)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                val target = old.mappedTo
                Text(
                    if (target != null) "${old.name} → $target" else old.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = if (target != null) Modifier.semantics { contentDescription = "${old.name}, shown as $target" } else Modifier
                )
                Text(
                    oldNameUses(old.use),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!readOnly) {
                Box {
                    IconButton(onClick = { menu = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Options for ${old.name}")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (old.mappedTo == null) "Map to a tag…" else "Map to another tag…") },
                            leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                            onClick = {
                                menu = false
                                onMap()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Bring back…") },
                            leadingIcon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
                            onClick = {
                                menu = false
                                onBringBack()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** While the check-ins are read (the first start after the v34 rebuild): never "no old names" before it's known. */
@Composable
private fun ReadingCheckIns() {
    Surface(
        shape = LocalSegmentPosition.current.shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(SettingsRowPadding)
        ) {
            LoadingIndicator(modifier = Modifier.size(32.dp))
            Text(
                "Reading your check-ins…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A tag's uses line (MD14): "<n> uses · <n> days", or "Not used yet". */
private fun usesOf(use: TagUse?): String =
    if (use == null || use.uses == 0) "Not used yet" else "${counted(use.uses, "use")} · ${counted(use.days, "day")}"

/** An old name's line: its uses and days, then the last day it was used on. */
private fun oldNameUses(use: TagUse): String {
    val last = use.lastDay?.let { " · last on ${it.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))}" }.orEmpty()
    return "${counted(use.uses, "use")} · ${counted(use.days, "day")}$last"
}

private fun counted(count: Int, word: String): String = if (count == 1) "1 $word" else "$count ${word}s"

/** The add row: the new tag's icon, its name, the add button; its category below, preselected from the icon. */
@Composable
private fun AddTagRow(
    name: String,
    onNameChange: (String) -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    category: MoodTagCategory,
    onPickIcon: () -> Unit,
    onCategory: (MoodTagCategory) -> Unit,
    onAdd: () -> Unit
) {
    Surface(
        shape = LocalSegmentPosition.current.shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(SettingsRowPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onClick = onPickIcon, shapes = IconButtonDefaults.shapes()) {
                    Icon(icon, contentDescription = "Choose the new tag's icon")
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("New tag") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAdd() }),
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(onClick = onAdd, enabled = name.isNotBlank(), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add tag")
                }
            }
            CategoryChoice(selected = category, onSelect = onCategory)
        }
    }
}

/** Picks the device's mood emoji set; each entry shows its five faces. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoodEmojiSetDropdown(selected: MoodEmojiSet, onSelect: (MoodEmojiSet) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected.name,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Emoji set") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MoodEmojiSets.ALL.forEach { set ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(set.name, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(16.dp))
                            Text(set.faces.joinToString(" "), fontSize = 20.sp)
                        }
                    },
                    leadingIcon = {
                        // Keeps every name aligned; only the current set shows the check.
                        Box(Modifier.size(24.dp)) {
                            if (set.id == selected.id) Icon(Icons.Rounded.Check, contentDescription = "Current set")
                        }
                    },
                    onClick = {
                        expanded = false
                        if (set.id != selected.id) onSelect(set)
                    }
                )
            }
        }
    }
}
