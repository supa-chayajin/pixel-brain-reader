@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.HistoryToggleOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.heightIn
import android.view.accessibility.AccessibilityManager
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDayEdits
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
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the sheet saves. [at]: null while the chip says Now (taken at Save); never in the future. */
data class MoodCheckInDraft(
    val score: Int,
    val activities: List<String>,
    val note: String,
    val at: LocalDateTime?,
    /** The Mood Meter's part (v14, MM3); null on a fix none of its pages changed, which keeps what the day file holds. */
    val meter: MoodMeterChoice? = null
)

/** Daily's sheet (MainScreen): a new check-in, now, saved through [viewModel]. */
@OptIn(ExperimentalMaterial3Api::class)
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
        onSave = { draft -> viewModel.addMoodEntry(draft.score, draft.activities, draft.note, draft.at, draft.meter) },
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
 * - One page a step (v14, MM3; the owner's Q5, Q13–Q15): the face, the energy, "which is closer?" while
 *   the face and the energy leave the quadrant open (a skipped energy too), the quadrant's words, the
 *   tags, the note ([MoodSheetSteps]). A single choice moves on by itself, Skip or Next moves on, Back
 *   (the button or the gesture) steps back, and Save works on every page once a face is picked. The
 *   wash and Save take the quadrant's tone once it is known. A fix hands its Mood Meter choice over
 *   only when one of those pages changed it.
 * - No face until one is tapped ([initialScore] or the entry's own), and Save waits for it (MD17).
 * - The moment is taken at Save while the chip says Now; a past [day] starts at the current time of
 *   day on that day; a moment still to come is refused. An edit keeps its day and time (MD4).
 * - The whole draft survives a rotation (the tab keeps the sheet open and wraps it in `key`).
 * - The Mood widget's sheet (15.0) completes a check-in its tap already wrote: [loggedAt] is its time,
 *   shown and fixed; [onDraft] gets what the sheet holds at each change, since leaving it halfway keeps
 *   it; Delete takes back a slip of the finger; and [properties] are its window's, over the home screen.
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
    onDelete: (() -> Unit)? = null,
    loggedAt: LocalDateTime? = null,
    onDraft: ((MoodCheckInDraft) -> Unit)? = null,
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties
) {
    val haptic = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    val startTags = remember { MoodSheetRules.initialTags(editing, book) }
    var score by rememberSaveable { mutableStateOf(editing?.score ?: initialScore) }
    var picked by rememberSaveable(stateSaver = NamesSaver) { mutableStateOf(startTags.picked.toList()) }
    var keptOld by rememberSaveable(stateSaver = NamesSaver) { mutableStateOf(startTags.kept) }
    var note by rememberSaveable { mutableStateOf(editing?.note.orEmpty()) }
    // The Mood Meter (v14, MM3): the energy and the closer quadrant by their keys, the words picked, and
    // whether a fix changed any of them (only then does Save hand a choice over: MM1's review).
    // 15.0 (MW): the words as the owner set them.
    val meterWords = LocalMeterWords.current
    val carriedWords = remember { MoodSheetSteps.initialWords(editing?.feelings.orEmpty(), meterWords) }
    var energyKey by rememberSaveable { mutableStateOf(MoodEnergy.fromKey(editing?.energy)?.key) }
    var pickedKey by rememberSaveable { mutableStateOf(MoodQuadrant.fromKey(editing?.quadrant)?.key) }
    var feelings by rememberSaveable(stateSaver = NamesSaver) { mutableStateOf(carriedWords) }
    var meterTouched by rememberSaveable { mutableStateOf(false) }
    var stepName by rememberSaveable { mutableStateOf(MoodSheetSteps.first(editing != null, initialScore).name) }
    // The move a single choice schedules (one tap a page); any other move cancels it.
    var advance by remember { mutableStateOf<Job?>(null) }
    val questionFocus = remember { FocusRequester() }
    var pagesShown by remember { mutableIntStateOf(0) }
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
    val chipMoment = editingMoment ?: loggedAt ?: at

    val moods = remember(emojiSet) { emojiSet.faces.mapIndexed { index, face -> (index + 1) to face } }
    val energy = MoodEnergy.fromKey(energyKey)
    val pickedQuadrant = MoodQuadrant.fromKey(pickedKey)
    val quadrant = score?.let { MoodMeter.quadrantOf(it, energy, pickedQuadrant) }
    val steps = MoodSheetSteps.steps(score, energy, pickedQuadrant, feelings, carriedWords)
    val step = MoodSheetSteps.shown(MoodSheetStep.entries.firstOrNull { it.name == stepName } ?: MoodSheetStep.FACE, steps)
    val back = MoodSheetSteps.previous(step, steps)
    val next = MoodSheetSteps.next(step, steps)
    // 12.19 (owner's M5): the mood's color on the picked face, the Save button and a wash at the top;
    // neutral while no face is picked (MD17). v14 (Q10, Q15): the quadrant's tone once it is known.
    val tone = quadrant?.let { MoodQuadrantTones.of(it, scheme) } ?: score?.let { MoodPalette.of(it, dark) }
    val moodColor by animateColorAsState(tone?.container ?: scheme.surfaceContainerHigh, label = "moodColor")
    val onMoodColor by animateColorAsState(tone?.content ?: scheme.onSurface, label = "onMoodColor")
    val surface = scheme.surface
    val washTop = lerp(surface, moodColor, 0.5f)
    // Each page asks its own question (Q13); the face's is the sheet's title.
    val question = when (step) {
        MoodSheetStep.FACE -> MoodSheetRules.title(editing != null, day, pastDay, today)
        MoodSheetStep.ENERGY -> "How's your energy?"
        MoodSheetStep.CLOSER -> "Which is closer?"
        MoodSheetStep.WORDS -> "Which words fit?"
        MoodSheetStep.TAGS -> "What's going on?"
        MoodSheetStep.NOTE -> "Anything to add?"
    }

    fun goTo(target: MoodSheetStep?) {
        advance?.cancel()
        if (target != null) stepName = target.name
    }

    // A single choice shows for a moment, then the next page; nothing moves once the sheet left that page.
    // Not with TalkBack (the review of MM3): a page changing under the finger is a change of context it
    // doesn't expect, so Next moves on there.
    fun advanceFrom(from: MoodSheetStep) {
        advance?.cancel()
        if (accessibility?.isTouchExplorationEnabled == true) return
        advance = scope.launch {
            delay(MoodSheetSteps.AUTO_ADVANCE_MS)
            if (stepName != from.name) return@launch
            val now = MoodSheetSteps.steps(score, MoodEnergy.fromKey(energyKey), MoodQuadrant.fromKey(pickedKey), feelings, carriedWords)
            MoodSheetSteps.next(from, now)?.let { stepName = it.name }
        }
    }

    // The words picked for another quadrant go when the quadrant shown moves; the check-in's own stay.
    fun quadrantMoves(newScore: Int?, newEnergy: MoodEnergy?, newPicked: MoodQuadrant?) {
        val before = score?.let { MoodMeter.quadrantOf(it, MoodEnergy.fromKey(energyKey), MoodQuadrant.fromKey(pickedKey)) }
        val after = newScore?.let { MoodMeter.quadrantOf(it, newEnergy, newPicked) }
        if (after != before) feelings = MoodSheetSteps.wordsAfter(feelings, after, carriedWords, meterWords)
    }

    // The quadrant shown before a move carries over as the pick while it is still one (the review of MM3),
    // so the closer page shows what Save hands over. A fix that leaves the Mood Meter untouched shows the
    // pick the writer keeps from the check-in as written (null meter: MoodDayEdits.keptQuadrant).
    fun shownNow(): MoodQuadrant? = score?.let { MoodMeter.quadrantOf(it, MoodEnergy.fromKey(energyKey), MoodQuadrant.fromKey(pickedKey)) }

    val pickFace: (Int) -> Unit = { chosen ->
        val energyNow = MoodEnergy.fromKey(energyKey)
        val carried = if (editing != null && !meterTouched) {
            MoodQuadrant.fromKey(MoodDayEdits.keptQuadrant(editing.score, editing.energy, editing.quadrant, chosen))
        } else {
            MoodSheetSteps.carriedPick(chosen, energyNow, shownNow())
        }
        quadrantMoves(chosen, energyNow, carried)
        score = chosen
        pickedKey = carried?.key
        advanceFrom(MoodSheetStep.FACE)
    }
    val pickEnergy: (MoodEnergy?) -> Unit = { chosen ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val carried = score?.let { MoodSheetSteps.carriedPick(it, chosen, shownNow()) }
        quadrantMoves(score, chosen, carried)
        energyKey = chosen?.key
        pickedKey = carried?.key
        meterTouched = true
        if (chosen != null) advanceFrom(MoodSheetStep.ENERGY) else advance?.cancel()
    }
    val pickCloser: (MoodQuadrant?) -> Unit = { chosen ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        quadrantMoves(score, MoodEnergy.fromKey(energyKey), chosen)
        pickedKey = chosen?.key
        meterTouched = true
        if (chosen != null) advanceFrom(MoodSheetStep.CLOSER) else advance?.cancel()
    }
    val toggleWord: (String) -> Unit = { key ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        feelings = if (key in feelings) feelings - key else feelings + key
        meterTouched = true
    }

    // What the sheet holds, saved at [draftAt]; null while no face is picked.
    fun draftOf(draftAt: LocalDateTime?): MoodCheckInDraft? {
        val chosen = score ?: return null
        val current = tags.filter { it.name in picked }.map { it.name }
        val old = startTags.kept.filter { it in keptOld }
        val meter = MoodSheetSteps.choice(editing != null, meterTouched, MoodEnergy.fromKey(energyKey), MoodQuadrant.fromKey(pickedKey), feelings)
        return MoodCheckInDraft(chosen, current + old, note, draftAt, meter)
    }

    val save: () -> Unit = save@{
        val chosen = score ?: return@save
        // The time is taken at Save (MD17); an edit keeps its own (the repository never moves it), and so
        // does a check-in already written.
        val now = LocalDateTime.now()
        val draftAt = if (editing != null || loggedAt != null) null else at
        if (!MoodSheetRules.canSave(chosen, draftAt, now)) {
            refusedFuture = true
            return@save
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        draftOf(draftAt)?.let(onSave)
        onDismiss()
    }
    if (onDraft != null) {
        val held = draftOf(null)
        SideEffect { held?.let(onDraft) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
        containerColor = surface,
        tonalElevation = 0.dp,
        properties = properties,
        // The mood's wash runs from the sheet's top edge, drag handle included, into the surface. It is
        // drawn inside the sheet: on the sheet's own modifier it was painted before the sheet moved into
        // place, at the top of the window (hidden while the sheet was tall; v14's short pages showed it).
        dragHandle = { WashedDragHandle(washTop) }
    ) {
        // Back steps back a page; on the first page it closes the sheet, as before.
        BackHandler(enabled = back != null) { goTo(back) }
        // A page that went away under its name (the words, once nothing keeps them) is left for good, so
        // the page shown before it doesn't jump on when it comes back (the review of MM3).
        LaunchedEffect(step, stepName) { if (step.name != stepName) stepName = step.name }
        // Each new page takes the focus on its question (the review of MM3): the control that moved it is
        // gone, and TalkBack would lose its place.
        LaunchedEffect(step) { if (pagesShown++ > 0) runCatching { questionFocus.requestFocus() } }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to washTop, 0.35f to surface))
                .padding(horizontal = 24.dp)
                .padding(bottom = 40.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = question,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .focusRequester(questionFocus)
                    .focusable()
                    .semantics { heading() }
            )

            MomentChip(
                label = MoodSheetRules.chipLabel(chipMoment, today),
                error = refusedFuture,
                enabled = editing == null && loggedAt == null,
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
            StepDots(steps, step)

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    (slideInHorizontally { width -> if (forward) width / 4 else -width / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { width -> if (forward) -width / 4 else width / 4 } + fadeOut())
                },
                modifier = Modifier.fillMaxWidth(),
                label = "moodStep"
            ) { page ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (page) {
                        MoodSheetStep.FACE -> MoodSelector(
                            selectedMood = score,
                            onMoodSelected = pickFace,
                            moods = moods,
                            words = words,
                            pillColor = moodColor
                        )
                        MoodSheetStep.ENERGY -> EnergyStep(energy, pickEnergy)
                        MoodSheetStep.CLOSER -> CloserStep(
                            rows = MoodSheetSteps.grid(score?.let { MoodMeter.candidates(it, energy) }.orEmpty()),
                            picked = pickedQuadrant,
                            onPick = pickCloser
                        )
                        MoodSheetStep.WORDS -> WordsStep(
                            chips = MoodSheetSteps.wordChips(quadrant, feelings, carriedWords, meterWords),
                            picked = feelings,
                            tone = tone ?: MoodPalette.Tone(scheme.secondaryContainer, scheme.onSecondaryContainer),
                            onToggle = toggleWord
                        )
                        // The tags by category (12.19, owner's M4): a colored card each, empty categories left out.
                        MoodSheetStep.TAGS -> if (tags.isEmpty() && startTags.kept.isEmpty()) {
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
                        MoodSheetStep.NOTE -> OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Quick note (optional)") },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("What's on your mind?") },
                            shape = MaterialTheme.shapes.large
                        )
                    }
                }
            }

            // Its height is kept while no button shows, so the first face doesn't push the sheet up (MM3's review).
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (back != null) {
                    TextButton(onClick = { goTo(back) }, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text("Back")
                    }
                }
                Spacer(Modifier.weight(1f))
                if (next != null) {
                    // Skip while the page has no answer, Next once it has one (Q7, Q13).
                    val answered = when (step) {
                        MoodSheetStep.FACE, MoodSheetStep.NOTE -> true
                        MoodSheetStep.ENERGY -> energy != null
                        MoodSheetStep.CLOSER -> quadrant != null
                        MoodSheetStep.WORDS -> feelings.isNotEmpty()
                        MoodSheetStep.TAGS -> picked.isNotEmpty() || keptOld.isNotEmpty()
                    }
                    FilledTonalButton(onClick = { goTo(next) }, shapes = ButtonDefaults.shapes()) {
                        Text(if (answered) "Next" else "Skip")
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    }
                }
            }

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

            // No confirmation: the snackbar's Undo is the safety (MD4); from the widget, the face is one tap away.
            if (onDelete != null) {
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
/**
 * The sheet's drag handle on the mood's wash (the review of MM3): the handle keeps its own size, so
 * material3's tap-to-dismiss stays the handle's 32 × 48 dp (a full-width slot made the whole top band
 * close the sheet and drop the draft), and the wash is drawn behind it across the sheet's width and up
 * through any window inset above it. The sheet's shape clips what goes past its edges.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WashedDragHandle(wash: Color) {
    BoxWithConstraints {
        val sheetWidth = constraints.maxWidth.toFloat()
        BottomSheetDefaults.DragHandle(
            modifier = Modifier.drawBehind {
                val reach = WASH_REACH_ABOVE.toPx()
                drawRect(
                    color = wash,
                    topLeft = Offset((size.width - sheetWidth) / 2f, -reach),
                    size = Size(sheetWidth, size.height + reach)
                )
            }
        )
    }
}

/** How far above the drag handle its wash is drawn: past a status bar's height, clipped at the sheet's edge. */
private val WASH_REACH_ABOVE = 120.dp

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
