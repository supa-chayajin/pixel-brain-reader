package cloud.wafflecommons.pixelbrainreader.ui.main

import android.widget.TextView
import cloud.wafflecommons.pixelbrainreader.ui.utils.ReadingMaxWidth
import cloud.wafflecommons.pixelbrainreader.ui.utils.centeredMaxWidth
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.editor.NoteSegments
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.utils.FrontmatterManager
import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import cloud.wafflecommons.pixelbrainreader.ui.daily.ReaderDaysLikeCard
import cloud.wafflecommons.pixelbrainreader.ui.journal.DailyNoteHeader
import cloud.wafflecommons.pixelbrainreader.ui.journal.DayPlacesLine
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodViewModel
import cloud.wafflecommons.pixelbrainreader.ui.utils.ObsidianCalloutPlugin
import cloud.wafflecommons.pixelbrainreader.ui.utils.ObsidianHelper
import cloud.wafflecommons.pixelbrainreader.ui.utils.ObsidianImagePlugin
import cloud.wafflecommons.pixelbrainreader.ui.utils.LocalVaultAttachments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.linkify.LinkifyPlugin
import java.time.LocalDate

/**
 * The reader's mood header (13.5, MD15, MD18): only above a daily note, live (`10_Journal/yyyy-MM-dd.md`)
 * or archived under `90_Archives/91_Journal/` (15.0's DA, R22: [DailyNotePaths]), never a worklog or another
 * dated name; only with that day's own mood, never under screen-share safe. Pure.
 */
internal object ReaderMoodHeader {

    /** The day a daily note holds, live or archived (DA, 15.0, R22), else null (a worklog or any other dated name). */
    fun dayOf(path: String?): LocalDate? = path?.let(DailyNotePaths::dayOf)

    /** A daily note, outside screen-share safe, whose loaded mood ([loadedDate], `DailyMoodData.date`) is its own day's. */
    fun shows(path: String?, hideHealth: Boolean, loadedDate: String?): Boolean {
        if (hideHealth || loadedDate == null) return false
        return dayOf(path)?.toString() == loadedDate
    }
}

/** How many recent editor emissions are remembered to recognize their delayed echo. */
private const val MAX_TRACKED_EDITS = 32

/** The outline shows from this many `#`–`###` headings. */
private const val OUTLINE_MIN_HEADINGS = 3

/** Scrolled this far (px), the note offers a way back to the top. */
private const val BACK_TO_TOP_PX = 1_500

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileDetailPane(
    content: String?,
    fileName: String? = null,
    isLoading: Boolean,
    isRefreshing: Boolean,
    statusText: String? = null,
    onRefresh: () -> Unit,
    isExpandedScreen: Boolean,
    isEditing: Boolean,
    /** A desktop mirror or a worklog: shown with a banner, never in the editor, nothing dropped into it. */
    isReadOnly: Boolean = false,
    /** Read-only because the whole device is (DeviceRole), not because the note is generated. */
    readOnlyDevice: Boolean = false,
    /** The read-only note is a desktop worklog: the banner says so. */
    isWorklog: Boolean = false,
    onContentChange: (String) -> Unit,
    saveState: cloud.wafflecommons.pixelbrainreader.ui.components.SaveState,
    hasUnsavedChanges: Boolean,
    onWikiLinkClick: (String) -> Unit,
    onCreateNew: () -> Unit = {},
    onSave: () -> Unit = {},
    moodViewModel: MoodViewModel = hiltViewModel(),
    relatedNotesViewModel: RelatedNotesViewModel = hiltViewModel(),
    onFetchHistory: (suspend () -> List<cloud.wafflecommons.pixelbrainreader.data.remote.GitCommitDto>)? = null,
    /** A version's text at a commit, under the note's path then (null: today's); K3 follows renames. */
    onFetchRevisionContent: (suspend (commitId: String, path: String?) -> String?)? = null,
    onRestoreRevision: ((String) -> Unit)? = null,
    filePath: String? = null,
    /** Opens the note's folder in the file list (13.0, D5); null leaves its location shown, not tappable. */
    onOpenFolder: ((String) -> Unit)? = null,
    onOpenNote: (String) -> Unit = {},
    /** Hands the note off to a desktop session (a link to it); null when it can't be. */
    onHandOff: (() -> Unit)? = null,
    /** "Ask this note" (K2, 12.20): Chat on this note alone; null where it can't be asked. */
    onAskNote: (() -> Unit)? = null,
    /** What the last sync did to this note, which its history opens on (K3, D4); null if nothing. */
    lastSync: cloud.wafflecommons.pixelbrainreader.data.sync.SyncChange? = null,
    /** Screen-share safe hides the daily note's mood header (13.5, MD18). */
    modesViewModel: cloud.wafflecommons.pixelbrainreader.ui.modes.ModesViewModel = hiltViewModel(),
    /** The tag book the header's top tags are read through (13.5, MD13, MD15). */
    moodLook: cloud.wafflecommons.pixelbrainreader.ui.mood.MoodLookViewModel = hiltViewModel()
) {
    var showTimeMachine by rememberSaveable { mutableStateOf(false) }
    var showConnections by rememberSaveable { mutableStateOf(false) }
    val relatedEnabled by relatedNotesViewModel.enabled.collectAsStateWithLifecycle()
    val related = RelatedSupport(
        enabled = relatedEnabled,
        find = relatedNotesViewModel::closestTo,
        onOpenNote = onOpenNote
    )
    if (showConnections && filePath != null) {
        ConnectionsSheet(
            path = filePath,
            onOpen = { target -> showConnections = false; onOpenNote(target) },
            onDismiss = { showConnections = false }
        )
    }
    var commitHistory by remember { mutableStateOf<List<cloud.wafflecommons.pixelbrainreader.data.remote.GitCommitDto>>(emptyList()) }
    var isLoadingHistory by remember { mutableStateOf(false) }

    LaunchedEffect(showTimeMachine) {
        if (showTimeMachine && onFetchHistory != null) {
            isLoadingHistory = true
            commitHistory = onFetchHistory()
            isLoadingHistory = false
        }
    }

    if (showTimeMachine && onFetchRevisionContent != null && onRestoreRevision != null && fileName != null) {
        cloud.wafflecommons.pixelbrainreader.ui.components.NoteTimeMachineSheet(
            filePath = fileName,
            currentContent = content ?: "",
            commits = commitHistory,
            isLoading = isLoadingHistory,
            onFetchRevisionContent = onFetchRevisionContent,
            lastSync = lastSync,
            onRestoreContent = { restored ->
                onRestoreRevision(restored)
                showTimeMachine = false
            },
            onDismiss = { showTimeMachine = false }
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    // The DisposableEffect below runs ONCE (its key, lifecycleOwner, is stable), so the
    // observer closes over whatever `hasUnsavedChanges`/`onSave` were at first composition —
    // which is always "no unsaved changes" right after a file opens. rememberUpdatedState
    // keeps the observer reading the LIVE values, so the ON_PAUSE/ON_STOP flush actually
    // fires after the user edits (the whole point of this safety net).
    val currentHasUnsavedChanges by rememberUpdatedState(hasUnsavedChanges)
    val currentOnSave by rememberUpdatedState(onSave)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                if (currentHasUnsavedChanges) {
                    currentOnSave() // Flushes auto-save immediately before death/background
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val shape = if (isExpandedScreen) {
        MaterialTheme.shapes.large
    } else {
        RoundedCornerShape(0.dp)
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isExpandedScreen) Modifier.padding(start = 4.dp, end = 8.dp) else Modifier)
            .clip(shape)
            .then(if (isExpandedScreen) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f), shape) else Modifier),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxSize()) {
            if (fileName != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    shadowElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // The title gives way to the actions: measured after them, its folder under it (D5).
                        NoteTitle(
                            name = fileName,
                            path = filePath,
                            onOpenFolder = onOpenFolder,
                            modifier = Modifier.weight(1f)
                        )
                        if (filePath != null && content != null && !isReadOnly) {
                            VaultRulesBadge(path = filePath, content = content, onFix = onContentChange)
                        }
                        // Ask reads the note as saved: offered while reading; editing has the bulb.
                        if (onAskNote != null && !isEditing) {
                            IconButton(onClick = onAskNote, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.QuestionAnswer,
                                    contentDescription = "Ask this note",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (onHandOff != null) {
                            IconButton(onClick = onHandOff, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Computer,
                                    contentDescription = "Hand off to desktop",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (filePath != null && filePath.endsWith(".md")) {
                            IconButton(
                                onClick = { showConnections = true }, shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Hub,
                                    contentDescription = "Connections",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // Related while writing (K5): shown or hidden while editing, kept on the device.
                        if (isEditing && !isReadOnly) {
                            IconButton(
                                onClick = { relatedNotesViewModel.setEnabled(!relatedEnabled) }, shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lightbulb,
                                    contentDescription = if (relatedEnabled) "Hide related notes" else "Show related notes",
                                    tint = if (relatedEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (onFetchHistory != null) {
                            IconButton(
                                onClick = { showTimeMachine = true }, shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = "Time-Machine Git",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        cloud.wafflecommons.pixelbrainreader.ui.components.SaveStatusIndicator(
                            state = saveState,
                            modifier = Modifier.padding(start = 4.dp, end = 8.dp)
                        )
                    }
                }
            }

            cloud.wafflecommons.pixelbrainreader.ui.components.PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                statusText = statusText,
                modifier = Modifier.weight(1f)
            ) {
                Box(Modifier.fillMaxSize()) { // Wrap for FAB
                    when {
                        isLoading && content == null -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                LoadingIndicator()
                            }
                        }
                        content != null -> {
                            // Only a daily note has a mood header (MD15): a worklog named by its date doesn't.
                            val noteDay = remember(filePath) { ReaderMoodHeader.dayOf(filePath) }
                            val moodState by moodViewModel.uiState.collectAsStateWithLifecycle()
                            // AppClock's day: the header says "Today's" only on today's note (v14, MM5).
                            val today by moodViewModel.today.collectAsStateWithLifecycle()
                            // The note's day, loaded when the note opens and again if the shared model moved
                            // away from it (its midnight rule moves a "today" it holds to the new day).
                            LaunchedEffect(noteDay, moodState.selectedDate) {
                                if (noteDay != null && moodState.selectedDate != noteDay) moodViewModel.loadMood(noteDay)
                            }
                            val visibility by modesViewModel.visibility.collectAsStateWithLifecycle()
                            val moodBook by moodLook.book.collectAsStateWithLifecycle()
                            // The header shows that day's own mood only (the model keeps the previous day's data until
                            // the new day's first emission), and never under screen-share safe (MD18).
                            val moodHeaderShown = ReaderMoodHeader.shows(filePath, visibility.hideHealth, moodState.moodData?.date)

                            val tabletop = cloud.wafflecommons.pixelbrainreader.ui.utils.rememberTabletop()
                            @OptIn(ExperimentalLayoutApi::class)
                            val imeVisible = WindowInsets.isImeVisible
                            if (isEditing && !isReadOnly && tabletop && !imeVisible) {
                                // --- TABLETOP (E6): the rendered note above the hinge, the editor below it ---
                                cloud.wafflecommons.pixelbrainreader.ui.utils.HingeSplit(
                                    modifier = Modifier.fillMaxSize(),
                                    top = { LivePreview(content = content, onWikiLinkClick = onWikiLinkClick) },
                                    bottom = {
                                        NoteEditor(
                                            fileKey = fileName,
                                            content = content,
                                            onContentChange = onContentChange,
                                            notePath = filePath,
                                            related = related,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .windowInsetsPadding(WindowInsets.navigationBars)
                                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                )
                            } else if (isEditing && !isReadOnly) {
                                if (isExpandedScreen) {
                                    // --- EXPANDED (unfolded) SCREEN ---
                                    Column(Modifier.fillMaxSize()) {
                                        // Editor fills the pane and is IME/nav-inset, so its bounded
                                        // height lets BasicTextField scroll to the caret natively.
                                        NoteEditor(
                                            fileKey = fileName,
                                            content = content,
                                            onContentChange = onContentChange,
                                            notePath = filePath,
                                            related = related,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                                                .padding(16.dp)
                                        )
                                    }
                                } else {
                                    // --- STANDARD MODE: Reactive & Optimized ---
                                    Column(Modifier.fillMaxSize()) {
                                        // Editor fills the pane and is IME/nav-inset, so its bounded
                                        // height lets BasicTextField scroll to the caret natively.
                                        NoteEditor(
                                            fileKey = fileName,
                                            content = content,
                                            onContentChange = onContentChange,
                                            notePath = filePath,
                                            related = related,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            } else {
                                // Parsed only for reading: while editing these ran on every keystroke.
                                val parsed = remember(content) { ObsidianHelper.parse(content) }
                                val displayContent = remember(content) { FrontmatterManager.stripFrontmatter(content) }
                                val scrollState = rememberSaveable(saver = ScrollState.Saver) {
                                    ScrollState(initial = 0)
                                }
                                // Long notes (RFCs, roadmaps on the Fold): sections the outline can
                                // jump to, wide tables scrolling sideways, a way back to the top.
                                val segments = remember(displayContent) { NoteSegments.split(displayContent) }
                                val outline = remember(segments) { NoteSegments.outline(segments) }
                                val sectionTops = remember(displayContent) { mutableStateMapOf<Int, Int>() }
                                var showOutline by remember { mutableStateOf(false) }
                                val readerScope = rememberCoroutineScope()
                                val farFromTop by remember { derivedStateOf { scrollState.value > BACK_TO_TOP_PX } }

                                // View Mode also benefits from the clean slate structure for consistency.
                                // Dropping text or an image here appends it to the note (E6), except
                                // into a desktop mirror, whose next rewrite would lose it.
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .navigationBarsPadding()
                                        .imePadding()
                                        .then(
                                            if (isReadOnly) Modifier
                                            else Modifier.noteDropTarget(filePath) { dropped -> onContentChange(content.trimEnd() + "\n\n" + dropped + "\n") }
                                        )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 16.dp)
                                            .verticalScroll(scrollState)
                                            // About 80 characters a line in a wide pane; the whole pane still scrolls.
                                            .centeredMaxWidth(ReadingMaxWidth)
                                    ) {
                                        val moodData = moodState.moodData
                                        // 15.0's EC (R44): a daily note's places, from its frontmatter; never under screen-share safe.
                                        val notePlaces = remember(content, noteDay) {
                                            if (noteDay == null) emptyList() else cloud.wafflecommons.pixelbrainreader.data.places.DayPlaces.fromNote(content)
                                        }.takeUnless { visibility.screenShareSafe }.orEmpty()
                                        if (moodHeaderShown && moodData != null) {
                                            // The day's top tags through the mapping: old names count as their tag.
                                            val topDailyTags = remember(moodData, moodBook) { moodBook.topOf(moodData.entries) }
                                            val lastUpdate = remember(moodData) { moodData.entries.firstOrNull()?.time }
                                            // The day's quadrant and its top words (v14, MM5, Q19); the header never shows under screen-share safe.
                                            val meterWords = cloud.wafflecommons.pixelbrainreader.ui.mood.LocalMeterWords.current
                                            val dayLook = remember(moodData, meterWords) {
                                                cloud.wafflecommons.pixelbrainreader.ui.mood.MoodMeterLook.day(moodData.entries, meterWords)
                                            }

                                            DailyNoteHeader(
                                                emoji = moodData.summary.mainEmoji,
                                                lastUpdate = lastUpdate,
                                                topDailyTags = topDailyTags,
                                                modifier = Modifier.padding(top = 16.dp),
                                                tagBook = moodBook,
                                                quadrant = dayLook.quadrant,
                                                topWords = dayLook.topWords,
                                                isToday = noteDay == today,
                                                places = notePlaces
                                            )
                                            HorizontalDivider(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant
                                            )
                                        }

                                        // A day without the mood header still shows its places (15.0's EC).
                                        if (!(moodHeaderShown && moodData != null) && notePlaces.isNotEmpty()) {
                                            DayPlacesLine(places = notePlaces, modifier = Modifier.padding(top = 16.dp))
                                        }

                                        if (isReadOnly) MirrorNoteBanner(Modifier.padding(top = 16.dp), readOnlyDevice, isWorklog)

                                        // A daily note's places show above, never as raw metadata (nor under screen-share safe).
                                        val shownMetadata = remember(parsed, noteDay) {
                                            if (noteDay == null) parsed.metadata else parsed.metadata - cloud.wafflecommons.pixelbrainreader.data.places.DayPlaces.KEY
                                        }
                                        if (shownMetadata.isNotEmpty() || parsed.tags.isNotEmpty()) {
                                            MetadataHeader(shownMetadata, parsed.tags)
                                        } else if (!moodHeaderShown) {
                                            Spacer(Modifier.height(16.dp))
                                        }

                                        Spacer(Modifier.height(8.dp))

                                        NoteReader(segments = segments, onWikiLinkClick = onWikiLinkClick, sectionTops = sectionTops)

                                        // Copy buttons for the note's code (E4): rendered code is plain text.
                                        CodeBlocksFooter(path = filePath ?: fileName.orEmpty(), content = content)

                                        // A daily note lists the days like it (13.6, SB4): a tap opens one, day to day.
                                        if (noteDay != null) {
                                            val emojiSet by moodLook.emojiSet.collectAsStateWithLifecycle()
                                            val moodWords by moodLook.words.collectAsStateWithLifecycle()
                                            ReaderDaysLikeCard(
                                                day = noteDay,
                                                hideHealth = visibility.hideHealth,
                                                emojiSet = emojiSet,
                                                words = moodWords,
                                                onOpenDay = onOpenNote,
                                                modifier = Modifier.padding(top = 24.dp)
                                            )
                                        }

                                        // Reserve bottom space for the floating ExpressiveNavBar, which
                                        // overlays the content and reserves no layout space. Without this
                                        // the last markdown lines scroll under the bar and are unreadable.
                                        Spacer(Modifier.height(ExpressiveNavBarClearance))
                                    }
                                    // Above the floating nav bar: the outline (three headings or more)
                                    // and, once scrolled far, back to the top.
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(end = 16.dp, bottom = ExpressiveNavBarClearance + 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (outline.size >= OUTLINE_MIN_HEADINGS) {
                                            SmallFloatingActionButton(onClick = { showOutline = true }) {
                                                Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Outline")
                                            }
                                        }
                                        if (farFromTop) {
                                            SmallFloatingActionButton(onClick = { readerScope.launch { scrollState.animateScrollTo(0) } }) {
                                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Back to top")
                                            }
                                        }
                                    }
                                }
                                if (showOutline) {
                                    NoteOutlineSheet(
                                        outline = outline,
                                        onPick = { index ->
                                            showOutline = false
                                            sectionTops[index]?.let { top -> readerScope.launch { scrollState.animateScrollTo(top) } }
                                        },
                                        onDismiss = { showOutline = false }
                                    )
                                }
                            }
                        }

                        else -> {
                            WelcomeState(onCreateNew = onCreateNew)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The note editor with LOCAL text state: keystrokes update it synchronously, so fast typing can't
 * drop characters or make the caret jump while the ViewModel catches up. Content that changes
 * elsewhere (text appended from chat, a reload) is still adopted; the delayed echo of the editor's
 * own recent emissions is recognized by identity and ignored.
 */
@Composable
private fun NoteEditor(
    fileKey: String?,
    content: String,
    onContentChange: (String) -> Unit,
    notePath: String?,
    related: RelatedSupport,
    modifier: Modifier
) {
    var editorValue by remember(fileKey) { mutableStateOf(TextFieldValue(content)) }
    val sentTexts = remember(fileKey) { ArrayDeque<String>() }

    if (content != editorValue.text && sentTexts.none { it === content }) {
        editorValue = TextFieldValue(content, TextRange(content.length))
        sentTexts.clear()
    }

    fun update(newValue: TextFieldValue) {
        val textChanged = newValue.text != editorValue.text
        editorValue = newValue
        if (textChanged) {
            sentTexts.addLast(newValue.text)
            while (sentTexts.size > MAX_TRACKED_EDITS) sentTexts.removeFirst()
            onContentChange(newValue.text)
        }
    }

    // `/` commands and `[[` completion read the text right before the caret.
    val trigger = remember(editorValue.text, editorValue.selection) {
        if (editorValue.selection.collapsed) {
            cloud.wafflecommons.pixelbrainreader.data.editor.EditorAssist.trigger(editorValue.text, editorValue.selection.start)
        } else {
            null
        }
    }

    // Dropped text or files (E6) go in at the caret, on their own line.
    val dropModifier = Modifier.noteDropTarget(notePath) { dropped ->
        val at = editorValue.selection.start.coerceIn(0, editorValue.text.length)
        val before = editorValue.text.substring(0, at)
        val prefix = if (before.isEmpty() || before.endsWith("\n")) "" else "\n"
        val inserted = prefix + dropped + "\n"
        update(TextFieldValue(before + inserted + editorValue.text.substring(at), TextRange(at + inserted.length)))
    }

    // Related while writing (K5): the notes closest to the paragraph at the caret, 1.5 s after the
    // typing stops; the next keystroke cancels the wait (produceState restarts on its keys).
    val paragraph = remember(editorValue.text, editorValue.selection.start) {
        cloud.wafflecommons.pixelbrainreader.data.editor.RelatedWriting.paragraphAt(editorValue.text, editorValue.selection.start)
    }
    val relatedNotes by produceState(initialValue = emptyList<String>(), related.enabled, paragraph, notePath) {
        if (!related.enabled) {
            value = emptyList()
            return@produceState
        }
        if (paragraph == null) return@produceState
        kotlinx.coroutines.delay(RELATED_PAUSE_MS)
        value = related.find(paragraph, notePath)
    }
    // A tap links the note at the caret (the owner's D8); a long-press opens it.
    val linkHere: (String) -> Unit = { path ->
        val (text, caret) = cloud.wafflecommons.pixelbrainreader.data.editor.RelatedWriting
            .insertLink(editorValue.text, editorValue.selection.start, path)
        update(TextFieldValue(text, TextRange(caret)))
    }
    // The pane beside the text only when the editor itself has room for both: a wide window split
    // with the file list doesn't, and the text would wrap at every word.
    BoxWithConstraints(modifier.then(dropModifier)) {
        val wide = maxWidth >= RELATED_PANE_WIDTH + RELATED_EDITOR_MIN_WIDTH
        Row(Modifier.fillMaxSize()) {
            Column(modifier = Modifier.weight(1f)) {
                trigger?.let { active ->
                    EditorAssistBar(
                        trigger = active,
                        onEdit = { edit -> update(TextFieldValue(edit.text, TextRange(edit.caret))) },
                        text = editorValue.text,
                        caret = editorValue.selection.start
                    )
                }
                if (!wide && trigger == null && related.enabled && relatedNotes.isNotEmpty()) {
                    RelatedChips(paths = relatedNotes, onLink = linkHere, onOpen = related.onOpenNote)
                }
                cloud.wafflecommons.pixelbrainreader.ui.components.ComposeCortexEditor(
                    value = editorValue,
                    onValueChange = ::update,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
            if (wide && related.enabled) {
                RelatedPane(
                    paths = relatedNotes,
                    onLink = linkHere,
                    onOpen = related.onOpenNote,
                    modifier = Modifier.padding(start = 16.dp).width(RELATED_PANE_WIDTH).fillMaxHeight()
                )
            }
        }
    }
}

/** What the editor needs for Related while writing (K5): on or off, the finder, and opening a note. */
private class RelatedSupport(
    val enabled: Boolean,
    val find: suspend (paragraph: String, notePath: String?) -> List<String>,
    val onOpenNote: (String) -> Unit
)

private const val RELATED_PAUSE_MS = 1_500L
private val RELATED_PANE_WIDTH = 260.dp

/** The text's own minimum beside the pane: below it, the related notes go to chips above the text. */
private val RELATED_EDITOR_MIN_WIDTH = 480.dp

/** A note as the related chips and pane name it: its title, then its folder as people say it. */
private fun relatedTitle(path: String): Pair<String, String?> =
    cloud.wafflecommons.pixelbrainreader.data.editor.RelatedWriting.linkName(path) to
        path.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotEmpty() }
            ?.let { folder -> cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName(folder) }

/** A chip's label: a note named by its date (a daily note, a worklog) also says its folder. */
private fun relatedChipLabel(path: String): String {
    val (title, folder) = relatedTitle(path)
    return if (folder != null && DATE_NAMED.matches(title)) "$title · $folder" else title
}

private val DATE_NAMED = Regex("""\d{4}-\d{2}-\d{2}.*""")

/** Related notes above the editor, when it has no room for the pane beside it (K5). */
@Composable
private fun RelatedChips(paths: List<String>, onLink: (String) -> Unit, onOpen: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Icon(
            imageVector = Icons.Rounded.Lightbulb,
            contentDescription = "Related notes",
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(paths.size) { index ->
                val path = paths[index]
                RelatedChip(title = relatedChipLabel(path), onLink = { onLink(path) }, onOpen = { onOpen(path) })
            }
        }
    }
}

@Composable
private fun RelatedChip(title: String, onLink: () -> Unit, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .combinedClickable(onClickLabel = "Link it here", onLongClickLabel = "Open it", onClick = onLink, onLongClick = onOpen)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 220.dp)
        )
    }
}

/** Related notes beside the editor, when it has room for both (K5). */
@Composable
private fun RelatedPane(paths: List<String>, onLink: (String) -> Unit, onOpen: (String) -> Unit, modifier: Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Related", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            if (paths.isEmpty()) {
                Text(
                    "Notes close to the paragraph you're writing show up here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            paths.forEach { path ->
                val (title, folder) = relatedTitle(path)
                val shape = RoundedCornerShape(12.dp)
                Surface(
                    shape = shape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(shape)
                        .combinedClickable(
                            onClickLabel = "Link it here",
                            onLongClickLabel = "Open it",
                            onClick = { onLink(path) },
                            onLongClick = { onOpen(path) }
                        )
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (folder != null) {
                            Text(folder, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (paths.isNotEmpty()) {
                Text(
                    "Tap to link it here · hold to open it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** The suggestions for the token before the caret: `/` commands or note names for `[[`. */
@Composable
private fun EditorAssistBar(
    trigger: cloud.wafflecommons.pixelbrainreader.data.editor.EditorTrigger,
    text: String,
    caret: Int,
    onEdit: (cloud.wafflecommons.pixelbrainreader.data.editor.AssistEdit) -> Unit
) {
    val assist = cloud.wafflecommons.pixelbrainreader.data.editor.EditorAssist
    val names = cloud.wafflecommons.pixelbrainreader.ui.utils.LocalNoteNames.current
    val chips: List<Pair<String, () -> Unit>> = when (trigger) {
        is cloud.wafflecommons.pixelbrainreader.data.editor.EditorTrigger.Slash ->
            assist.matchingCommands(trigger.query, java.time.LocalDateTime.now()).map { command ->
                "/${command.id} · ${command.label}" to { onEdit(assist.apply(text, caret, trigger, command)) }
            }
        is cloud.wafflecommons.pixelbrainreader.data.editor.EditorTrigger.Link ->
            assist.matchingNotes(trigger.query, names).map { name ->
                name to { onEdit(assist.complete(text, caret, trigger, name)) }
            }
    }
    if (chips.isEmpty()) return
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    ) {
        items(chips.size) { index ->
            val (label, action) = chips[index]
            androidx.compose.material3.SuggestionChip(onClick = action, label = { Text(label, maxLines = 1) })
        }
    }
}

@Composable
fun WelcomeState(onCreateNew: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Article,
            contentDescription = null,
            modifier = Modifier.size(80.dp),
            tint = MaterialTheme.colorScheme.primaryContainer
        )
        Spacer(Modifier.height(24.dp))
        Text(
            "Ready to work",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Select a file from the list or create a new one to get started.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCreateNew()
        }, shapes = ButtonDefaults.shapes()) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Create new file")
        }
    }
}

/**
 * Above a desktop mirror, in place of the editor: the copy is rewritten from its source on the desktop.
 * A worklog ([isWorklog]) is rewritten by the desktop's worktrace on its next run.
 * On a read-only device ([readOnlyDevice]) every note opens this way: it is edited on the phone; on a
 * second device, a note the phone keeps (today's, the journal's own files; 15.0's SD6).
 */
@Composable
private fun MirrorNoteBanner(modifier: Modifier = Modifier, readOnlyDevice: Boolean = false, isWorklog: Boolean = false) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (readOnlyDevice) Icons.Rounded.Visibility else Icons.Rounded.Computer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = when {
                    readOnlyDevice && VaultWriteGate.secondDevice -> "Edit this note on your phone"
                    readOnlyDevice -> "Read-only device: edit this note on your phone"
                    isWorklog -> "Worklog, written by the desktop: rewritten on its next run"
                    else -> "Generated, edit the source on the desktop"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetadataHeader(metadata: Map<String, String>, tags: List<String>) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val title = metadata["title"]
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val displayMetadata = metadata.filterKeys { it != "title" && it != "tags" }
            if (displayMetadata.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    displayMetadata.forEach { (key, value) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$key: ",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (tags.isNotEmpty()) {
                if (displayMetadata.isNotEmpty() || !title.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    tags.forEach { tag ->
                        AssistChip(
                            onClick = {},
                            label = { Text("#$tag") },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = null,
                            shape = CircleShape
                        )
                    }
                }
            }
        }
    }
}


/** URI scheme used internally to carry an Obsidian wikilink target through Markwon's
 *  markdown-link machinery so clicks route to [MarkwonContent]'s LinkResolver. */
private const val WIKI_LINK_SCHEME = "pixelbrain-wiki"

// [[target]] / [[target|label]] → a standard markdown link carrying WIKI_LINK_SCHEME.
// This makes Markwon render just the label (no raw brackets) AND makes the region a real
// clickable link. The negative lookbehind keeps image embeds (![[image.png]]) untouched.
private val WIKI_LINK_REGEX = Regex("(?<!!)\\[\\[([^\\]|]+?)(?:\\|([^\\]]+))?\\]\\]")

private fun convertWikiLinks(markdown: String): String =
    WIKI_LINK_REGEX.replace(markdown) { m ->
        val target = m.groupValues[1].trim()
        val label = m.groupValues[2].trim().ifEmpty { target }
        val encoded = java.net.URLEncoder.encode(target, "UTF-8")
        "[$label]($WIKI_LINK_SCHEME://$encoded)"
    }

private fun decodeSafely(value: String): String =
    try { java.net.URLDecoder.decode(value, "UTF-8") } catch (e: Exception) { value }

/**
 * A fully configured Markwon, built once per call site and theme. It used to be rebuilt — every
 * plugin, the Prism grammars and a new image-loading executor — on EVERY recomposition. Link clicks
 * always reach the latest [onWikiLinkClick].
 */
@Composable
fun rememberMarkwon(onWikiLinkClick: (String) -> Unit): Markwon {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    val currentOnWikiLinkClick by rememberUpdatedState(onWikiLinkClick)
    // Read at parse time (off the main thread, see MarkwonContent), so a new index doesn't rebuild Markwon.
    val attachments by rememberUpdatedState(LocalVaultAttachments.current)
    return remember(context, colorScheme, density) {
        val textColor = colorScheme.onSurface.toArgb()
        val defaultLinkResolver = io.noties.markwon.LinkResolverDef()
        val vaultRootDir = java.io.File(context.filesDir, "vault")
        // Pure string → URI: no file access (Uri.fromFile doesn't stat, unlike File.toURI()).
        val vaultUri: (String) -> String = { path -> android.net.Uri.fromFile(java.io.File(vaultRootDir, path)).toString() }
        Markwon.builder(context)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(context))
            .usePlugin(LinkifyPlugin.create())
            .usePlugin(TaskListPlugin.create(textColor, textColor, textColor))
            // Fenced-code syntax highlighting: vendored Prism4j grammars via the
            // manual locator (see PrismHelper); theme follows the surface luminance.
            .usePlugin(
                io.noties.markwon.syntax.SyntaxHighlightPlugin.create(
                    cloud.wafflecommons.pixelbrainreader.ui.utils.PrismHelper.prism,
                    cloud.wafflecommons.pixelbrainreader.ui.utils.CodeTheme.create(colorScheme)
                )
            )
            .usePlugin(ObsidianImagePlugin { target -> attachments.resolve(target)?.let(vaultUri) })
            .usePlugin(ObsidianCalloutPlugin(density))
            .usePlugin(ImagesPlugin.create { plugin ->
                plugin.addSchemeHandler(io.noties.markwon.image.file.FileSchemeHandler.createWithAssets(context))
            })
            // Route every link click: internal wikilinks / relative note paths open
            // in-app; http(s)/mailto/tel fall through to the default resolver, which
            // fires ACTION_VIEW and opens the URL in the browser (Chrome).
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: io.noties.markwon.MarkwonConfiguration.Builder) {
                    builder.linkResolver { view, link ->
                        when {
                            link.startsWith("$WIKI_LINK_SCHEME://") ->
                                currentOnWikiLinkClick(decodeSafely(link.removePrefix("$WIKI_LINK_SCHEME://")))
                            link.startsWith("#") -> Unit // in-note anchor: no navigation
                            link.contains("://") || link.startsWith("mailto:") || link.startsWith("tel:") ->
                                defaultLinkResolver.resolve(view, link) // external → browser
                            else ->
                                currentOnWikiLinkClick(decodeSafely(link).removePrefix("./")) // relative → vault
                        }
                    }
                }
            })
            // --- HTML PLUGIN FOR FALLBACKS ---
            .usePlugin(io.noties.markwon.html.HtmlPlugin.create { plugin ->
                plugin.addHandler(object : io.noties.markwon.html.tag.SimpleTagHandler() {
                    override fun supportedTags() = listOf("obsidian-image")
                    override fun getSpans(
                        configuration: io.noties.markwon.MarkwonConfiguration,
                        renderProps: io.noties.markwon.RenderProps,
                        tag: io.noties.markwon.html.HtmlTag
                    ): Any? {
                        // An embed the attachment index doesn't know (yet): try it as a vault path.
                        val path = tag.attributes()["path"]?.substringBefore("|")?.trim() ?: return null
                        io.noties.markwon.image.ImageProps.DESTINATION.set(renderProps, vaultUri(path))
                        return configuration.spansFactory().get(org.commonmark.node.Image::class.java)
                            ?.getSpans(configuration, renderProps)
                    }
                })
            })
            .build()
    }
}

@Composable
fun MarkwonContent(content: String, onWikiLinkClick: (String) -> Unit, modifier: Modifier = Modifier) {
    val markwon = rememberMarkwon(onWikiLinkClick)
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val attachments = LocalVaultAttachments.current
    // Parse + render only when the text, theme or attachment index changes — and OFF the main
    // thread: a long note (or a streaming chat answer) used to be parsed during composition.
    // produceState keeps the previous rendering until the new one is ready, so nothing flickers.
    val rendered by produceState<android.text.Spanned?>(initialValue = null, markwon, content, attachments) {
        value = withContext(Dispatchers.Default) {
            try {
                markwon.toMarkdown(convertWikiLinks(content))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A note the renderer chokes on is shown as plain text, never a crash.
                android.util.Log.w("MarkwonContent", "Markdown render failed: ${e.message}")
                android.text.SpannableString(content)
            }
        }
    }

    AndroidView(
        factory = { context ->
            TextView(context).apply {
                textSize = 16f
                setLineSpacing(12f, 1.1f)
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                isNestedScrollingEnabled = false
            }
        },
        update = { tv ->
            tv.setTextColor(textColor)
            val spanned = rendered
            if (spanned != null && tv.tag !== spanned) {
                markwon.setParsedMarkdown(tv, spanned)
                tv.tag = spanned
            }
        },
        modifier = modifier
    )
}

/** The note as it renders, re-parsed a moment after typing stops (tabletop editing, E6). */
@Composable
private fun LivePreview(content: String, onWikiLinkClick: (String) -> Unit) {
    var preview by remember { mutableStateOf(content) }
    LaunchedEffect(content) {
        kotlinx.coroutines.delay(LIVE_PREVIEW_DELAY_MS)
        preview = content
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // The text in one piece, its diagrams drawn between (15.0).
        val segments = remember(preview) { NoteSegments.split(FrontmatterManager.stripFrontmatter(preview), diagramsOnly = true) }
        NoteReader(segments = segments, onWikiLinkClick = onWikiLinkClick, sectionTops = remember { mutableStateMapOf() }, live = true)
    }
}

private const val LIVE_PREVIEW_DELAY_MS = 400L
