@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HistoryToggleOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.ui.components.PickDateDialog
import cloud.wafflecommons.pixelbrainreader.ui.components.PickTimeDialog
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the sheet saves. [at]: null while the chip says Now (taken at Save); never in the future. */
data class MoodCheckInDraft(val score: Int, val activities: List<String>, val note: String, val at: LocalDateTime?)

/** Daily's sheet (MainScreen): a new check-in, now, saved through [viewModel]. */
@Composable
fun MoodCheckInSheet(onDismiss: () -> Unit, viewModel: MoodViewModel = hiltViewModel()) {
    // Canonical activity tags, curated in Settings › Life OS › Moods and synced via the vault.
    val tags by viewModel.availableTags.collectAsStateWithLifecycle()
    val book by viewModel.tagBook.collectAsStateWithLifecycle()
    // The faces of the device's mood emoji set (Settings › RPG & Gamification Rules).
    val emojiSet by viewModel.emojiSet.collectAsStateWithLifecycle()
    val words by viewModel.scoreWords.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    MoodCheckInSheet(
        tags = tags,
        book = book,
        emojiSet = emojiSet,
        words = words,
        today = today,
        onSave = { draft -> viewModel.addMoodEntry(draft.score, draft.activities, draft.note, draft.at) },
        onDismiss = onDismiss
    )
}

/** The sheet's pickers, one at a time (kept through a rotation). */
private enum class SheetPicker { NONE, DATE, TIME }

/** A list of names kept as an ArrayList, the one list a saved state holds (an empty one included). */
private val NamesSaver: Saver<List<String>, Any> = Saver(
    save = { ArrayList(it) },
    restore = { saved -> (saved as? List<*>)?.filterIsInstance<String>() }
)

/**
 * The sheet (13.5): a new check-in, or a fix of [editing] with Delete. It keeps its 12.19 look: the
 * wash, the coloured category cards, the bouncing faces and the Save button in the mood's colour.
 * - No face until one is tapped ([initialScore] or the entry's own), and Save waits for it (MD17).
 * - The moment is taken at Save while the chip says Now; a past [day] starts at the current time of
 *   day on that day; a moment still to come is refused. An edit keeps its day and time (MD4).
 * - The whole draft survives a rotation (the tab keeps the sheet open and wraps it in `key`).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MoodCheckInSheet(
    tags: List<MoodTag>,
    book: MoodTagBook,
    emojiSet: MoodEmojiSet,
    words: MoodScoreWords,
    today: LocalDate,
    onSave: (MoodCheckInDraft) -> Unit,
    onDismiss: () -> Unit,
    initialScore: Int? = null,
    day: LocalDate? = null,
    editing: MoodEntry? = null,
    onDelete: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val startTags = remember { MoodSheetRules.initialTags(editing, book) }
    var score by rememberSaveable { mutableStateOf(editing?.score ?: initialScore) }
    var picked by rememberSaveable(stateSaver = NamesSaver) { mutableStateOf(startTags.picked.toList()) }
    var keptOld by rememberSaveable(stateSaver = NamesSaver) { mutableStateOf(startTags.kept) }
    var note by rememberSaveable { mutableStateOf(editing?.note.orEmpty()) }
    // The picked moment as its ISO text; null while the chip says Now. An edit's moment is its own.
    var atText by rememberSaveable {
        mutableStateOf(
            if (editing == null) MoodSheetRules.initialMoment(day, today, null, null, LocalDateTime.now())?.toString() else null
        )
    }
    var picker by rememberSaveable { mutableStateOf(SheetPicker.NONE) }
    var pickedDate by rememberSaveable { mutableStateOf<String?>(null) }
    var refusedFuture by rememberSaveable { mutableStateOf(false) }
    // Decided once, as the moment is: a sheet opened for today still asks about now after midnight.
    val pastDay = rememberSaveable { MoodSheetRules.opensOnPastDay(day, today) }

    val at = atText?.let { LocalDateTime.parse(it) }
    val editingMoment = remember(editing, day, today) {
        editing?.let { MoodSheetRules.initialMoment(day, today, it, day, LocalDateTime.now()) }
    }
    val chipMoment = editingMoment ?: at

    val moods = remember(emojiSet) { emojiSet.faces.mapIndexed { index, face -> (index + 1) to face } }
    // 12.19 (owner's M5): the mood's color on the picked face, the Save button and a wash at the top;
    // neutral while no face is picked (MD17).
    val tone = score?.let { MoodPalette.of(it, dark) }
    val moodColor by animateColorAsState(tone?.container ?: MaterialTheme.colorScheme.surfaceContainerHigh, label = "moodColor")
    val onMoodColor by animateColorAsState(tone?.content ?: MaterialTheme.colorScheme.onSurface, label = "onMoodColor")
    val surface = MaterialTheme.colorScheme.surface
    val title = MoodSheetRules.title(editing != null, day, pastDay, today)

    val save: () -> Unit = save@{
        val chosen = score ?: return@save
        // The time is taken at Save (MD17); an edit keeps its own (the repository never moves it).
        val now = LocalDateTime.now()
        val draftAt = if (editing != null) null else at
        if (!MoodSheetRules.canSave(chosen, draftAt, now)) {
            refusedFuture = true
            return@save
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val current = tags.filter { it.name in picked }.map { it.name }
        val old = startTags.kept.filter { it in keptOld }
        onSave(MoodCheckInDraft(chosen, current + old, note, draftAt))
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
        // The mood's wash runs from the sheet's top edge, drag handle included, into the surface.
        modifier = Modifier.background(
            Brush.verticalGradient(0f to lerp(surface, moodColor, 0.5f), 0.35f to surface),
            BottomSheetDefaults.ExpandedShape
        ),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 40.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )

            MomentChip(
                label = MoodSheetRules.chipLabel(chipMoment, today),
                error = refusedFuture,
                enabled = editing == null,
                onChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    picker = SheetPicker.DATE
                }
            )
            if (refusedFuture) {
                Text(
                    "That time hasn't come yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            MoodSelector(
                selectedMood = score,
                onMoodSelected = { score = it },
                moods = moods,
                words = words,
                pillColor = moodColor
            )

            // The tags by category (12.19, owner's M4): a colored card each, empty categories left out.
            if (tags.isEmpty() && startTags.kept.isEmpty()) {
                Text(
                    // 13.4: the tags are on the Moods page (S10).
                    text = "No tags yet. Add some in Settings › Life OS › Moods.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                MoodTagCategories.grouped(tags)
                    .filter { (_, categoryTags) -> categoryTags.isNotEmpty() }
                    .forEach { (category, categoryTags) ->
                        TagCategoryCard(
                            category = category,
                            tags = categoryTags,
                            selected = picked,
                            onToggle = { name ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                picked = if (name in picked) picked - name else picked + name
                            }
                        )
                    }
                // An edit's names no tag answers to (MD13): kept unless untapped.
                if (startTags.kept.isNotEmpty()) {
                    OldNamesCard(
                        names = startTags.kept,
                        selected = keptOld,
                        onToggle = { name ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            keptOld = if (name in keptOld) keptOld - name else keptOld + name
                        }
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Quick note (optional)") },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("What's on your mind?") },
                shape = MaterialTheme.shapes.large
            )

            Button(
                onClick = save,
                enabled = score != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shapes = ButtonDefaults.shapes(shape = MaterialTheme.shapes.medium),
                colors = ButtonDefaults.buttonColors(containerColor = moodColor, contentColor = onMoodColor)
            ) {
                Text(if (editing != null) "Save" else "Save mood", style = MaterialTheme.typography.titleMedium)
            }

            // No confirmation: the snackbar's Undo is the safety (MD4).
            if (editing != null && onDelete != null) {
                TextButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDelete()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            }
        }
    }

    when (picker) {
        SheetPicker.DATE -> PickDateDialog(
            initial = (at ?: LocalDateTime.now()).toLocalDate().let { if (it.isAfter(today)) today else it },
            onConfirm = { date ->
                pickedDate = date.toString()
                picker = SheetPicker.TIME
            },
            onDismiss = { picker = SheetPicker.NONE },
            latest = today
        )
        SheetPicker.TIME -> {
            val date = pickedDate?.let { LocalDate.parse(it) } ?: today
            val initial = (at ?: LocalDateTime.now()).toLocalTime()
            PickTimeDialog(
                initial = MoodRows.normalizedTime(initial.toString()),
                onConfirm = { time ->
                    atText = LocalDateTime.of(date, LocalTime.parse(time)).toString()
                    refusedFuture = false
                    picker = SheetPicker.NONE
                },
                onDismiss = { picker = SheetPicker.NONE },
                latest = if (date == today) MoodRows.normalizedTime(LocalTime.now().toString()) else null
            )
        }
        SheetPicker.NONE -> Unit
    }
}

/**
 * The moment chip: "Now", "Today, 14:05" or "Sat 28 Nov, 14:05"; fixed on an edit, in `error` after a
 * refusal. TalkBack reads a button that changes the time (the outer semantics replace the Surface's
 * unlabelled click).
 */
@Composable
private fun MomentChip(label: String, error: Boolean, enabled: Boolean, onChange: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onChange,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        color = if (error) scheme.errorContainer else scheme.surfaceVariant,
        contentColor = if (error) scheme.onErrorContainer else scheme.onSurfaceVariant,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .semantics {
                if (enabled) {
                    role = Role.Button
                    onClick(label = "Change the time") {
                        onChange()
                        true
                    }
                }
            }
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (enabled) Icons.Outlined.Schedule else Icons.Outlined.HistoryToggleOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(text = label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        }
    }
}

/** One category's tags in a card of its own color (12.19, M4); a picked chip takes the card's strong color. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagCategoryCard(
    category: MoodTagCategory,
    tags: List<MoodTag>,
    selected: List<String>,
    onToggle: (String) -> Unit
) {
    val colors = MoodTagCategories.colors(category, MaterialTheme.colorScheme)
    val picked = tags.count { it.name in selected }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.container,
        contentColor = colors.content
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(32.dp).clip(CircleShape).background(colors.strong),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(MoodTagCategories.icon(category), contentDescription = null, tint = colors.onStrong, modifier = Modifier.size(18.dp))
                }
                Text(MoodTagCategories.title(category), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (picked > 0) {
                    Spacer(Modifier.weight(1f))
                    Text("$picked picked", style = MaterialTheme.typography.labelMedium)
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tags.forEach { tag ->
                    FilterChip(
                        selected = tag.name in selected,
                        onClick = { onToggle(tag.name) },
                        label = { Text(tag.name) },
                        leadingIcon = {
                            Icon(MoodTagIcons.resolve(tag).image, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            iconColor = colors.strong,
                            selectedContainerColor = colors.strong,
                            selectedLabelColor = colors.onStrong,
                            selectedLeadingIconColor = colors.onStrong
                        ),
                        border = null
                    )
                }
            }
        }
    }
}

/** An edit's old names (MD13), in a neutral card: "Not in your list", picked until untapped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OldNamesCard(names: List<String>, selected: List<String>, onToggle: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Not in your list", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                names.forEach { name ->
                    FilterChip(
                        selected = name in selected,
                        onClick = { onToggle(name) },
                        label = { Text(name) },
                        leadingIcon = {
                            Icon(MoodTagIcons.GENERIC.image, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = scheme.surface.copy(alpha = 0.7f),
                            labelColor = scheme.onSurface,
                            iconColor = scheme.onSurfaceVariant,
                            selectedContainerColor = scheme.secondaryContainer,
                            selectedLabelColor = scheme.onSecondaryContainer,
                            selectedLeadingIconColor = scheme.onSecondaryContainer
                        ),
                        border = null
                    )
                }
            }
        }
    }
}

/**
 * The faces on a pill (12.19, M5): bigger faces that bounce, a wiggle when one is picked, and the
 * pill behind the picked face in [pillColor] (the mood's color in the check-in sheet). [selectedMood]
 * null: no pill, nothing picked (MD17). TalkBack reads the faces as one choice, each by its word.
 */
@Composable
fun MoodSelector(
    selectedMood: Int?,
    onMoodSelected: (Int) -> Unit,
    moods: List<Pair<Int, String>>,
    words: MoodScoreWords = MoodScoreWords.DEFAULT,
    pillColor: Color = MaterialTheme.colorScheme.secondaryContainer
) {
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
    ) {
        val segmentCount = moods.size.coerceAtLeast(1)
        val segmentWidth = maxWidth / segmentCount
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * ((selectedMood ?: 1) - 1),
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "indicatorOffset"
        )

        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {}

        if (selectedMood != null) {
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                    .width(segmentWidth - 12.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(pillColor)
            )
        }

        Row(modifier = Modifier.fillMaxSize().selectableGroup()) {
            moods.forEach { (score, face) ->
                val isSelected = selectedMood == score
                val scale by animateFloatAsState(
                    targetValue = if (isSelected) 1.3f else 0.85f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "faceScale"
                )
                // A little wiggle when a face is picked.
                val tilt = remember { Animatable(0f) }
                LaunchedEffect(isSelected) {
                    if (isSelected) {
                        tilt.snapTo(-16f)
                        tilt.animateTo(0f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessLow))
                    }
                }
                val description = "${words.of(score)}, $score out of 5"

                // One node per face: its words, the radio role, the state and the click. The clearing
                // node sits inside selectable's, which adds its own on top; the face's glyph never
                // becomes a child node (a merging node with a child gets its words on a node apart).
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.RadioButton,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onMoodSelected(score)
                            }
                        )
                        .clearAndSetSemantics { contentDescription = description },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = face,
                        fontSize = 36.sp,
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                rotationZ = tilt.value
                            }
                    )
                }
            }
        }
    }
}

/** The tags an edit starts with (MD13): the current tags already picked, and the old names kept. */
internal data class SheetTags(val picked: Set<String>, val kept: List<String>)

/** The sheet's rules, pure (MD4, MD17). */
internal object MoodSheetRules {

    /** "Now" while no moment is picked; "Today, 14:05" for a moment today; else "Sat 28 Nov, 14:05". */
    fun chipLabel(at: LocalDateTime?, today: LocalDate): String {
        if (at == null) return "Now"
        val time = MoodRows.normalizedTime(at.toLocalTime().toString())
        val date = at.toLocalDate()
        if (date == today) return "Today, $time"
        val locale = Locale.getDefault()
        val words = "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, locale)}"
        val dated = if (date.year != today.year) "$words ${date.year}" else words
        return "$dated, $time"
    }

    /**
     * The moment the sheet opens on: an edit's own day and time; a past [day] at the current time of
     * day ([now], to the minute) on that day; null (Now) for today.
     */
    fun initialMoment(day: LocalDate?, today: LocalDate, editing: MoodEntry?, editingDate: LocalDate?, now: LocalDateTime): LocalDateTime? = when {
        editing != null -> LocalDateTime.of(editingDate ?: today, LocalTime.parse(MoodRows.normalizedTime(editing.time)))
        day != null && day != today -> LocalDateTime.of(day, now.toLocalTime().truncatedTo(ChronoUnit.MINUTES))
        else -> null
    }

    /** A face is picked, and the moment (null: now) isn't still to come. */
    fun canSave(score: Int?, at: LocalDateTime?, now: LocalDateTime): Boolean = score != null && (at == null || !at.isAfter(now))

    /** Whether a sheet opening on [today] is about a past [day]: decided once, when it opens. */
    fun opensOnPastDay(day: LocalDate?, today: LocalDate): Boolean = day != null && day != today

    /**
     * The sheet's title. [pastDay] comes from [opensOnPastDay] at the opening: a sheet opened for
     * today keeps asking about now after midnight, as its chip still says Now and Save takes the
     * time then; a past day's sheet names the day against the live [today].
     */
    fun title(editing: Boolean, day: LocalDate?, pastDay: Boolean, today: LocalDate): String = when {
        editing -> "Edit check-in"
        pastDay && day != null -> "How were you ${MoodText.dayInSentence(day, today)}?"
        else -> "How are you right now?"
    }

    /**
     * An edit's tags: the current tags its names stand for, picked; its names no tag answers to
     * (old names), kept as written, once each. A new check-in starts with none.
     */
    fun initialTags(entry: MoodEntry?, book: MoodTagBook): SheetTags {
        if (entry == null) return SheetTags(emptySet(), emptyList())
        val picked = LinkedHashSet<String>()
        val kept = mutableListOf<String>()
        entry.activities.filter { it.isNotBlank() }.forEach { name ->
            val tag = book.tagFor(name)
            if (tag != null) {
                picked += tag.name
            } else if (kept.none { it.equals(name, ignoreCase = true) }) {
                kept += name
            }
        }
        return SheetTags(picked, kept)
    }
}
