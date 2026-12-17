package cloud.wafflecommons.pixelbrainreader.wear.mood

import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.TextButtonDefaults
import androidx.wear.compose.material3.dynamicColorScheme
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.wear.home.PageText
import cloud.wafflecommons.pixelbrainreader.wear.home.WaitingMark
import kotlin.math.min

/**
 * The Mood screen (v14, WO3; the owner's Q32 and Q33): one step a page, as previewed. The face page
 * only until a check-in is logged; then the energy, "which is closer?" in between only, the
 * quadrant's words and the tags, each skippable; the edge button reads Skip, Next or, on the last
 * page, Save, and every other page ends with Save. A swipe steps back; on the first page it leaves,
 * and leaving keeps what was picked. The Mood tile's faces and the Mood complication open it.
 */
@Composable
fun MoodApp(model: MoodViewModel, onDone: () -> Unit) {
    WatchTheme {
        AppScaffold {
            MoodPages(
                model,
                onFirstBack = null,
                onSaved = {
                    model.save()
                    onDone()
                }
            )
        }
    }
}

/**
 * The check-in's pages (14.1, WO5: also above the app's pager once a face is picked there). A swipe
 * or Back steps back a page; on the first page [onFirstBack] runs (the app's pager comes back), or,
 * when it is null, the swipe is the system's and leaves the screen. Save runs [onSaved].
 */
@Composable
fun MoodPages(model: MoodViewModel, onFirstBack: (() -> Unit)?, onSaved: () -> Unit) {
    val draft by model.draft.collectAsStateWithLifecycle()
    val vocabulary by model.vocabulary.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // A page changing under the finger surprises TalkBack: there, Next moves on.
    val autoAdvance = remember(context) { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true }
    val step = MoodFlow.shown(draft, vocabulary)
    val canGoBack = MoodFlow.previous(draft, vocabulary) != null
    val backable = canGoBack || (onFirstBack != null && step != MoodStep.FACE)
    val goBack = { if (canGoBack) model.back() else onFirstBack?.invoke() }

    BackHandler(enabled = backable) { goBack() }
    SwipeToDismissBox(onDismissed = { goBack() }, userSwipeEnabled = backable, contentKey = step) { isBackground ->
        if (!isBackground) {
            key(step) {
                MoodPage(
                    step = step,
                    draft = draft,
                    vocabulary = vocabulary,
                    actions = MoodActions(
                        pickFace = model::pickFace,
                        pickEnergy = { model.pickEnergy(it, autoAdvance) },
                        pickCloser = { model.pickCloser(it, autoAdvance) },
                        toggleWord = model::toggleWord,
                        toggleTag = model::toggleTag,
                        next = model::next,
                        save = onSaved
                    )
                )
            }
        }
    }
}

/**
 * The Mood page of the app's pager (14.1, WO5; the owner's Q52): the faces, today's last check-in
 * under them ([last], as the Mood tile shows it, [lastDescription] for TalkBack). A face logs the
 * check-in at once; its steps then take the screen above the pager.
 */
@Composable
fun MoodFacePage(model: MoodViewModel, last: List<String>, lastDescription: String?, lastWaiting: Boolean = false) {
    val draft by model.draft.collectAsStateWithLifecycle()
    val vocabulary by model.vocabulary.collectAsStateWithLifecycle()
    MoodPage(
        step = MoodStep.FACE,
        draft = draft,
        vocabulary = vocabulary,
        actions = MoodActions(model::pickFace, {}, {}, {}, {}, {}, {}),
        last = last,
        lastDescription = lastDescription,
        lastWaiting = lastWaiting
    )
}

/** The watch's colours: the wallpaper's on Wear OS 6 and later, Wear's defaults before. */
@Composable
fun WatchTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = remember(context) { dynamicColorScheme(context) ?: ColorScheme() }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** What a page can do. */
private class MoodActions(
    val pickFace: (Int) -> Unit,
    val pickEnergy: (String) -> Unit,
    val pickCloser: (String) -> Unit,
    val toggleWord: (String) -> Unit,
    val toggleTag: (String) -> Unit,
    val next: () -> Unit,
    val save: () -> Unit
)

@Composable
private fun MoodPage(
    step: MoodStep,
    draft: MoodDraft,
    vocabulary: MoodVocabulary,
    actions: MoodActions,
    last: List<String> = emptyList(),
    lastDescription: String? = null,
    lastWaiting: Boolean = false
) {
    val listState = rememberTransformingLazyColumnState()
    if (step == MoodStep.FACE) {
        ScreenScaffold(scrollState = listState) { padding ->
            TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
                item { Header("How are you?") }
                item { FaceGrid(vocabulary, enabled = !vocabulary.readOnly, onPick = actions.pickFace) }
                if (vocabulary.readOnly) {
                    item { Note("Your phone is read-only: check-ins are off.") }
                } else if (draft.notKept) {
                    item { Note("Not saved on the watch. Try again.") }
                } else if (last.isNotEmpty()) {
                    item { Note(last.joinToString(" · "), description = lastDescription, waiting = lastWaiting) }
                }
            }
        }
        return
    }
    val steps = MoodFlow.steps(draft, vocabulary)
    val edge = MoodFlow.edge(draft, vocabulary)
    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = if (edge == MoodEdge.SAVE) actions.save else actions.next,
                buttonSize = EdgeButtonSize.Medium,
                colors = if (edge == MoodEdge.SKIP) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors()
            ) {
                Text(edgeLabel(edge))
            }
        }
    ) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item { StepDots(steps, step) }
            when (step) {
                MoodStep.ENERGY -> energyPage(draft, vocabulary, actions)
                MoodStep.CLOSER -> closerPage(draft, vocabulary, actions)
                MoodStep.WORDS -> wordsPage(draft, vocabulary, actions)
                MoodStep.TAGS -> tagsPage(draft, vocabulary, actions)
                MoodStep.FACE -> Unit
            }
            // Save on every page (Q33); the last page's edge button is Save already.
            if (edge != MoodEdge.SAVE) item { SaveButton(actions.save) }
        }
    }
}

private fun TransformingLazyColumnScope.energyPage(draft: MoodDraft, vocabulary: MoodVocabulary, actions: MoodActions) {
    draft.score?.let { score -> item { LoggedFace(vocabulary.face(score)) } }
    item { Header("Your energy?") }
    item {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
            ENERGIES.forEach { choice ->
                ChoiceRow(choice.mark, choice.label, selected = draft.energy == choice.key, onClick = { actions.pickEnergy(choice.key) })
            }
        }
    }
}

private fun TransformingLazyColumnScope.closerPage(draft: MoodDraft, vocabulary: MoodVocabulary, actions: MoodActions) {
    val candidates = MoodFlow.candidates(draft)
    item { Header("Which is closer?") }
    item {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
            if (candidates.size > 2) {
                // The Mood Meter's grid: high energy on top, the unpleasant side first (the phone's closer page).
                listOf(listOf(MoodMeterRules.TENSE, MoodMeterRules.CHARGED), listOf(MoodMeterRules.DRAINED, MoodMeterRules.CALM)).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
                        row.filter { it in candidates }.forEach { key ->
                            QuadrantCard(key, draft, vocabulary, compact = true, onPick = actions.pickCloser, modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                GRID_ORDER.filter { it in candidates }.forEach { key ->
                    QuadrantCard(key, draft, vocabulary, compact = false, onPick = actions.pickCloser, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun TransformingLazyColumnScope.wordsPage(draft: MoodDraft, vocabulary: MoodVocabulary, actions: MoodActions) {
    val quadrant = MoodFlow.quadrant(draft)
    val offered = vocabulary.wordsOf(quadrant).map { it.key to it.label }
    val extra = draft.feelings.filter { picked -> offered.none { it.first == picked } }.map { it to it }
    item { Header(quadrant?.let(vocabulary::quadrantLabel) ?: "Words") }
    chipRows("word", offered + extra, draft.feelings, actions.toggleWord)
}

/**
 * The tags: the tag book by category (14.1, the owner's Q66), a heading per category, each tag in its
 * category's colour as on the phone's sheet, the most used first; a 14.0 phone's six most used
 * otherwise. A tag picked that the phone no longer lists stays, last. At most
 * [WatchActions.MAX_LIST] picked: past it, only a picked tag can be tapped (to take it back).
 */
private fun TransformingLazyColumnScope.tagsPage(draft: MoodDraft, vocabulary: MoodVocabulary, actions: MoodActions) {
    item { Header("Tags") }
    val full = draft.tags.size >= WatchActions.MAX_LIST
    if (vocabulary.tagGroups.isEmpty()) {
        chipRows("tag", vocabulary.tags.map { it to it }, draft.tags, actions.toggleTag, full = full)
    } else {
        vocabulary.tagGroups.forEach { group ->
            item(key = "group:" + group.key) { CategoryHeader(group) }
            chipRows("tag:" + group.key, group.tags.map { it to it }, draft.tags, actions.toggleTag, category = group.key, full = full)
        }
    }
    val offered = vocabulary.offeredTags
    val extra = draft.tags.filter { it !in offered }
    if (extra.isNotEmpty()) chipRows("tag:extra", extra.map { it to it }, draft.tags, actions.toggleTag, full = full)
    if (full) item { Note("${WatchActions.MAX_LIST} tags at most") }
}

@Composable
private fun Header(title: String) {
    ListHeader {
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Note(text: String, description: String? = null, waiting: Boolean = false) {
    // Inset from the round edge, which would otherwise cut the line's ends near the bottom.
    val inset = Modifier.fillMaxWidth().padding(start = NOTE_INSET, end = NOTE_INSET, top = ITEM_GAP)
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            text,
            modifier = modifier,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (!waiting) {
        words(inset.then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier))
        return
    }
    // A check-in of the watch's own, still on its way (14.1, WO8): Q48's mark after it, read as one.
    Row(
        modifier = inset.clearAndSetSemantics { contentDescription = description ?: "$text, ${PageText.WAITING}" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        words(Modifier)
        Spacer(Modifier.width(4.dp))
        WaitingMark()
    }
}

/** The five faces, three then two, in round tonal buttons: a tap logs the check-in. */
@Composable
private fun FaceGrid(vocabulary: MoodVocabulary, enabled: Boolean, onPick: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val size = ((maxWidth - ITEM_GAP * 2) / 3).coerceIn(MIN_FACE, MAX_FACE)
        val emoji = with(LocalDensity.current) { (size * ICON_SHARE).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
            listOf(1..3, 4..5).forEach { scores ->
                Row(horizontalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
                    scores.forEach { score ->
                        val word = vocabulary.scoreWord(score)
                        TextButton(
                            onClick = { onPick(score) },
                            enabled = enabled,
                            modifier = Modifier.size(size).semantics {
                                contentDescription = if (word != null) "$word, $score out of 5" else "$score out of 5"
                            },
                            shapes = TextButtonDefaults.animatedShapes(),
                            colors = TextButtonDefaults.filledTonalTextButtonColors()
                        ) {
                            // About half the circle, as an icon on its shape. The description says the face;
                            // TalkBack would otherwise read the emoji's name after it.
                            Text(vocabulary.face(score), fontSize = emoji, modifier = Modifier.clearAndSetSemantics {})
                        }
                    }
                }
            }
        }
    }
}

/** The logged face on a clover, above the energy question, as previewed. */
@Composable
private fun LoggedFace(face: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(LOGGED_FACE).clip(CloverShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            Text(face, fontSize = with(LocalDensity.current) { (LOGGED_FACE * ICON_SHARE).toSp() })
        }
    }
}

/** A row of a single choice (the energy): its mark, its label, the accent's container once picked. */
@Composable
private fun ChoiceRow(mark: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(mark, color = if (selected) content else colors.primary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clearAndSetSemantics {})
        Row(
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The row's selected state says it: TalkBack would otherwise read the check mark too.
            if (selected) Text("✓ ", color = content, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics {})
            Text(label, color = content, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** One quadrant "which is closer?" offers, in its tone: its label and, full width, its first words. */
@Composable
private fun QuadrantCard(
    key: String,
    draft: MoodDraft,
    vocabulary: MoodVocabulary,
    compact: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val (container, content) = toneOf(key)
    val selected = draft.pick == key
    val shape = RoundedCornerShape(if (compact) 18.dp else 26.dp)
    val words = vocabulary.wordsOf(key).take(CARD_WORDS).joinToString(" · ") { it.label }.takeIf { !compact && it.isNotEmpty() }
    Column(
        modifier = modifier
            .clip(shape)
            .background(container)
            .then(if (selected) Modifier.border(2.dp, content, shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = { onPick(key) })
            .padding(horizontal = 12.dp, vertical = if (compact) 12.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) Text("✓ ", color = content, style = style, modifier = Modifier.clearAndSetSemantics {})
            Text(vocabulary.quadrantLabel(key), color = content, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (words != null) {
            Text(words, color = content, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A multiple choice (the words, the tags) two by two, as previewed: a row per list item, so the list
 * scrolls and shapes them one row at a time. [category]: the tag book's category, whose colours the
 * chips take; [full]: no more can be picked, so only a picked chip can be tapped.
 */
private fun TransformingLazyColumnScope.chipRows(
    keyPrefix: String,
    options: List<Pair<String, String>>,
    picked: List<String>,
    onToggle: (String) -> Unit,
    category: String? = null,
    full: Boolean = false
) {
    options.chunked(2).forEachIndexed { index, pair ->
        item(key = "$keyPrefix:$index") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ITEM_GAP, Alignment.CenterHorizontally)) {
                pair.forEach { (key, label) ->
                    val checked = key in picked
                    ToggleChip(
                        label = label,
                        checked = checked,
                        onToggle = { onToggle(key) },
                        tone = categoryTone(category),
                        enabled = checked || !full,
                        modifier = if (pair.size == 2) Modifier.weight(1f) else Modifier.fillMaxWidth(HALF)
                    )
                }
            }
        }
    }
}

/** A chip's colours: its container and text, then the stronger pair once picked. */
private class ChipTone(val container: Color, val content: Color, val picked: Color, val onPicked: Color)

/**
 * A category's colours, as the phone's check-in sheet (MoodTagCategories): Activities the tertiary
 * tone, People a warm pink of its own (the phone's dark one: the watch is always dark), Places the
 * primary; any other chip the surface, picked in the primary container.
 */
@Composable
private fun categoryTone(category: String?): ChipTone {
    val colors = MaterialTheme.colorScheme
    return when (category) {
        CATEGORY_ACTIVITIES -> ChipTone(colors.tertiaryContainer, colors.onTertiaryContainer, colors.tertiary, colors.onTertiary)
        CATEGORY_PEOPLE -> ChipTone(PEOPLE_CONTAINER, PEOPLE_CONTENT, PEOPLE_PICKED, PEOPLE_ON_PICKED)
        CATEGORY_PLACES -> ChipTone(colors.primaryContainer, colors.onPrimaryContainer, colors.primary, colors.onPrimary)
        else -> ChipTone(colors.surfaceContainer, colors.onSurface, colors.primaryContainer, colors.onPrimaryContainer)
    }
}

/** A category's heading, in its picked colour. */
@Composable
private fun CategoryHeader(group: MoodVocabulary.TagGroup) {
    ListSubHeader {
        Text(group.label, color = categoryTone(group.key).picked, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ToggleChip(label: String, checked: Boolean, onToggle: () -> Unit, tone: ChipTone, enabled: Boolean, modifier: Modifier = Modifier) {
    val content = if (checked) tone.onPicked else tone.content
    Row(
        modifier = modifier
            .heightIn(min = CHIP_HEIGHT)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (checked) tone.picked else tone.container)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (checked) Text("✓ ", color = content, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clearAndSetSemantics {})
        Text(label, color = content, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Where the check-in is among its pages. */
@Composable
private fun StepDots(steps: List<MoodStep>, current: MoodStep) {
    if (steps.size < 2) return
    val colors = MaterialTheme.colorScheme
    val index = steps.indexOf(current)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Step ${index + 1} of ${steps.size}" },
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    ) {
        steps.forEach { step ->
            Box(Modifier.size(5.dp).clip(CircleShape).background(if (step == current) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.4f)))
        }
    }
}

@Composable
private fun SaveButton(onSave: () -> Unit) {
    OutlinedButton(onClick = onSave, modifier = Modifier.fillMaxWidth().padding(top = ITEM_GAP)) {
        Text("Save", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

/** A quadrant's tone, as the phone's (MoodQuadrantTones): Charged tertiary, Calm primary, Tense error, Drained secondary. */
@Composable
private fun toneOf(key: String): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    return when (key) {
        MoodMeterRules.CHARGED -> colors.tertiaryContainer to colors.onTertiaryContainer
        MoodMeterRules.CALM -> colors.primaryContainer to colors.onPrimaryContainer
        MoodMeterRules.TENSE -> colors.errorContainer to colors.onErrorContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
}

private fun edgeLabel(edge: MoodEdge): String = when (edge) {
    MoodEdge.SKIP -> "Skip"
    MoodEdge.NEXT -> "Next"
    MoodEdge.SAVE -> "Save"
}

private class EnergyChoice(val key: String, val mark: String, val label: String)

/** High on top, as the Mood Meter draws energy. */
private val ENERGIES = listOf(
    EnergyChoice(MoodMeterRules.HIGH, "▲", "High"),
    EnergyChoice(MoodMeterRules.MEDIUM, "●", "Medium"),
    EnergyChoice(MoodMeterRules.LOW, "▼", "Low")
)

/** Two candidates in a column, in the Mood Meter's reading order: high energy first, the unpleasant side first. */
private val GRID_ORDER = listOf(MoodMeterRules.TENSE, MoodMeterRules.CHARGED, MoodMeterRules.DRAINED, MoodMeterRules.CALM)

/** A four-leaf clover, a rounded diamond: four round leaves, each touching the edge, overlapping in the middle. */
private val CloverShape = GenericShape { size, _ ->
    val radius = min(size.width, size.height) / 2f
    val leaf = radius * CLOVER_LEAF
    val reach = radius - leaf
    val center = Offset(size.width / 2f, size.height / 2f)
    listOf(Offset(0f, -reach), Offset(reach, 0f), Offset(0f, reach), Offset(-reach, 0f)).forEach { shift ->
        addOval(Rect(center = center + shift, radius = leaf))
    }
}

/** A leaf's radius, of the clover's: the leaves overlap enough to leave only soft notches between them. */
private const val CLOVER_LEAF = 0.58f

/** An emoji's size, of its shape's: about half, as an icon on its emblem. */
private const val ICON_SHARE = 0.5f
private const val CARD_WORDS = 3
private const val HALF = 0.5f
private val ITEM_GAP: Dp = 6.dp
private val NOTE_INSET: Dp = 24.dp
private val ROW_HEIGHT: Dp = 44.dp
private val CHIP_HEIGHT: Dp = 40.dp
private val LOGGED_FACE: Dp = 52.dp
private val MIN_FACE: Dp = 40.dp
private val MAX_FACE: Dp = 56.dp
private const val DISABLED_ALPHA = 0.38f

/** The tag book's category keys (the phone's, persisted). */
private const val CATEGORY_ACTIVITIES = "activities"
private const val CATEGORY_PEOPLE = "people"
private const val CATEGORY_PLACES = "places"

/** People's pink, the phone's dark one (MoodTagCategories.PEOPLE_DARK): its text stays above 4.5:1. */
private val PEOPLE_CONTAINER = Color(0xFF7D2950)
private val PEOPLE_CONTENT = Color(0xFFFFD9E2)
private val PEOPLE_PICKED = Color(0xFFFFB1C8)
private val PEOPLE_ON_PICKED = Color(0xFF5E1133)
