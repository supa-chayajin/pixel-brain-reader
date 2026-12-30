@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.daily

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.utils.isWideLayout
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upgrade
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.core.net.toUri
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.ui.theme.LocalNavRail
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingTitles
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexTopAppBar
import cloud.wafflecommons.pixelbrainreader.ui.components.MarkdownVisualTransformation
import cloud.wafflecommons.pixelbrainreader.ui.journal.DailyNoteHeader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ScratchNoteEntity
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.model.DailySection
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.watch.DailyFeeds
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import androidx.compose.ui.unit.sp
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexExpandableFAB
import cloud.wafflecommons.pixelbrainreader.ui.components.FabActionItem
import cloud.wafflecommons.pixelbrainreader.ui.components.PremiumWeatherCard
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.sharp.AddCircle
import androidx.compose.material.icons.sharp.CheckCircle
import androidx.compose.material.icons.sharp.Lightbulb
import androidx.compose.material.icons.sharp.Mood
import androidx.compose.material.icons.rounded.AutoAwesome
import cloud.wafflecommons.pixelbrainreader.ui.components.DailyBlockHeader
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.toShape
import androidx.compose.ui.draw.clip

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyNoteScreen(
    onCheckInClicked: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenNote: (String) -> Unit = {},
    onOpenModesSettings: () -> Unit = {},
    onOpenConfidentiality: () -> Unit = {},
    onOpenWork: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    onOpenProject: (String) -> Unit = {},
    onOpenChores: () -> Unit = {},
    onOpenReader: () -> Unit = {},
    onOpenMeetingPrep: (String) -> Unit = {},
    /** A game line's page (12.17, RFC-009). */
    onOpenGame: (String) -> Unit = {},
    onOpenSyncConflicts: () -> Unit = {},
    /** The Feeds tab: the Feeds block's See all (13.4, F5). */
    onOpenFeeds: () -> Unit = {},
    viewModel: DailyNoteViewModel = hiltViewModel(),
    modesViewModel: cloud.wafflecommons.pixelbrainreader.ui.modes.ModesViewModel = hiltViewModel(),
    guardStatus: cloud.wafflecommons.pixelbrainreader.ui.guard.GuardStatusViewModel = hiltViewModel(),
    aiSelfTest: AiSelfTestViewModel = hiltViewModel(),
    leaveViewModel: cloud.wafflecommons.pixelbrainreader.ui.work.LeaveViewModel = hiltViewModel(),
    activityViewModel: cloud.wafflecommons.pixelbrainreader.ui.work.ActivityViewModel = hiltViewModel(),
    layoutViewModel: DailyLayoutViewModel = hiltViewModel(),
    projectsViewModel: DailyProjectsViewModel = hiltViewModel(),
    rolloverViewModel: TaskRolloverViewModel = hiltViewModel(),
    dueTodayViewModel: DueTodayViewModel = hiltViewModel(),
    watchViewModel: WatchViewModel = hiltViewModel(),
    recoveryViewModel: cloud.wafflecommons.pixelbrainreader.ui.lifestats.RecoveryViewModel = hiltViewModel(),
    shutdownViewModel: ShutdownViewModel = hiltViewModel(),
    focusViewModel: FocusViewModel = hiltViewModel(),
    gamesViewModel: DailyGamesViewModel = hiltViewModel(),
    syncConflictViewModel: cloud.wafflecommons.pixelbrainreader.ui.sync.PendingConflictViewModel = hiltViewModel(),
    /** The tag book the vitals' top tags are read through, the Mood tab's look (13.5, MD15). */
    moodLook: cloud.wafflecommons.pixelbrainreader.ui.mood.MoodLookViewModel = hiltViewModel(),
    /** The past days most like today (13.6, SB4). */
    daysLikeViewModel: DaysLikeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val shownSections by layoutViewModel.shown.collectAsStateWithLifecycle()
    val sectionOrder by layoutViewModel.order.collectAsStateWithLifecycle()
    val moreExpanded by layoutViewModel.moreExpanded.collectAsStateWithLifecycle()
    val guardHeld by guardStatus.held.collectAsStateWithLifecycle()
    val selfTest by aiSelfTest.selfTest.collectAsStateWithLifecycle()
    val readOnlyDrift by viewModel.readOnlyDrift.collectAsStateWithLifecycle()
    val leaveReturn by leaveViewModel.returning.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { leaveViewModel.loadReturn() }
    // The Projects block: read each time Daily shows, so a pin or a sync made meanwhile is there.
    val dailyProjects by projectsViewModel.projects.collectAsStateWithLifecycle()
    val projectsPinned by projectsViewModel.isPinned.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { projectsViewModel.reload() }
    val syncDigest by activityViewModel.digest.collectAsStateWithLifecycle()
    val rolloverOffer by rolloverViewModel.offer.collectAsStateWithLifecycle()
    // The end of the workday (12.14, D8): re-read each time Daily shows.
    val shutdown by shutdownViewModel.state.collectAsStateWithLifecycle()
    val shutdownOffer by shutdownViewModel.offer.collectAsStateWithLifecycle()
    val winLoggedDay by shutdownViewModel.winLoggedDay.collectAsStateWithLifecycle()
    val winProblem by shutdownViewModel.winProblem.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { shutdownViewModel.reload() }
    // A sync stopped on a conflict (12.15, S1): re-read each time Daily shows, so a resolution clears it.
    val syncConflict by syncConflictViewModel.pending.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { syncConflictViewModel.reload() }
    val dueToday by dueTodayViewModel.due.collectAsStateWithLifecycle()
    // Only today's page lists what is due today.
    val dueItems = dueToday?.takeIf { it.first == state.date }?.second.orEmpty()
    // The feeds are about now: today's page only (13.4, F5: the five newest unread).
    val watch by watchViewModel.watch.collectAsStateWithLifecycle()
    val watchDaily = watch?.takeIf { it.first == state.date }?.second ?: DailyFeeds()
    // Days like this (13.6, SB4), today's page only: computed only while the block shows (placed on
    // screen, or the "More today" fold open; the owner's answer of 2026-12-02), read again each time it
    // starts showing, so a folded block never loads the model.
    val daysLikeState by daysLikeViewModel.days.collectAsStateWithLifecycle()
    val daysLikeToday by daysLikeViewModel.today.collectAsStateWithLifecycle()
    val visibility by modesViewModel.visibility.collectAsStateWithLifecycle()
    // 13.7 (OH, the owner's A9): a block the mode hides shows neither on screen nor in "More today".
    val modeShows = { section: DailySection -> section.key !in visibility.hiddenBlocks }
    val daysLikeOffered = ReadOnlyIndexing.indexes && state.date == daysLikeToday && modeShows(DailySection.DAYS_LIKE)
    val daysLikeShowing = daysLikeOffered && (DailySection.DAYS_LIKE in shownSections || moreExpanded)
    LaunchedEffect(daysLikeShowing) { daysLikeViewModel.setShown(daysLikeShowing) }
    // Rows built under another screen-share safe than the current one never show, not even a frame.
    val daysLike = daysLikeState?.takeIf { it.today == state.date && it.moodHidden == visibility.hideHealth }
    val countdowns by modesViewModel.countdowns.collectAsStateWithLifecycle()
    var showModeSheet by remember { mutableStateOf(false) }
    if (showModeSheet) {
        cloud.wafflecommons.pixelbrainreader.ui.modes.ModeSheet(
            visibility = visibility,
            onSelect = { mode -> modesViewModel.setMode(mode); showModeSheet = false },
            onFollowSchedule = { modesViewModel.followSchedule(); showModeSheet = false },
            onScreenShareSafe = modesViewModel::setScreenShareSafe,
            onOpenSettings = { showModeSheet = false; onOpenModesSettings() },
            onDismiss = { showModeSheet = false }
        )
    }
    val saveState by viewModel.saveState.collectAsStateWithLifecycle()
    val gratitudes by viewModel.gratitudes.collectAsStateWithLifecycle() // RFC-009
    val memoryEchoes by viewModel.memoryEchoes.collectAsStateWithLifecycle()
    // Spaced echoes' folders (K6): read when the picker opens.
    var echoFoldersOpen by remember { mutableStateOf(false) }
    if (echoFoldersOpen) {
        val choices by produceState<Pair<List<String>, Set<String>>?>(initialValue = null) { value = viewModel.echoFolderChoices() }
        choices?.let { (all, picked) ->
            cloud.wafflecommons.pixelbrainreader.ui.components.EchoFoldersDialog(
                choices = all,
                picked = picked,
                onSave = { folders ->
                    viewModel.setEchoFolders(folders)
                    echoFoldersOpen = false
                },
                onDismiss = { echoFoldersOpen = false }
            )
        }
    }
    val syncState by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isRefreshing = syncState is SyncState.Syncing


    var showAddTimelineDialog by remember { mutableStateOf(false) }
    var editTimelineEntry by remember { mutableStateOf<TimelineEntryEntity?>(null) }
    // The day's game lines (12.17): shown among the board's entries, never part of the board. 13.4:
    // the page's own day only (the day before's rows stay until the new day's are read), each drawn
    // with its game's picture on screen; the burned line stays text (settled decision #7).
    val gameRows by gamesViewModel.rows.collectAsStateWithLifecycle()
    LaunchedEffect(state.date) { gamesViewModel.show(state.date) }
    val todaysGameRows = remember(gameRows, state.date) { gameRowsOn(gameRows, state.date) }
    val gameArts = remember(todaysGameRows) { todaysGameRows.associate { it.entry.id to it.art } }
    val gameArtOf: (TimelineEntryEntity) -> cloud.wafflecommons.pixelbrainreader.data.games.GameArt? = { entry -> gameArts[entry.id] }
    val timelineEvents = state.timelineEvents + todaysGameRows.map { it.entry }
    // 15.1 (MT): what a line says; a meeting's title stays off a shared screen. Only the drawing changes: the
    // entry a tap opens is the board's own.
    val timelineText: (TimelineEntryEntity) -> String = { MeetingTitles.shown(it, visibility.screenShareSafe) }
    val onTimelineTap: (TimelineEntryEntity) -> Unit = { entry ->
        when {
            DailyGamesViewModel.isGameRow(entry) -> onOpenGame(DailyGamesViewModel.pageOf(entry))
            entry.googleEventId != null -> onOpenMeetingPrep(entry.id)
            // Its editor would show the title.
            MeetingTitles.hides(entry, visibility.screenShareSafe) -> Unit
            // A read-only device edits no entry (12.15, S2).
            !VaultWriteGate.readOnly -> editTimelineEntry = entry
        }
    }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var showFocusDialog by remember { mutableStateOf(false) }
    val focusSession by focusViewModel.session.collectAsStateWithLifecycle()
    var editTaskEntry by remember { mutableStateOf<DailyTaskEntity?>(null) }
    var showQuickCaptureSheet by remember { mutableStateOf(false) }
    var fabExpanded by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val dictationScope = rememberCoroutineScope()

    // Voice capture, transcribed on the device (fr-FR).
    val dictation = cloud.wafflecommons.pixelbrainreader.ui.utils.rememberOnDeviceDictation(
        allowNetworkFallback = true,
        onResult = { spokenText -> viewModel.compileAndSaveVoiceNote(spokenText) },
        onMessage = { message -> dictationScope.launch { snackbarHostState.showSnackbar(message) } }
    )
    cloud.wafflecommons.pixelbrainreader.ui.utils.DictationListeningDialog(dictation)

    LaunchedEffect(state.userMessage) {
        state.userMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUserMessage()
        }
    }

    // Weather needs a coarse location. Ask once when the daily note is shown and fetch the weather
    // the instant it's granted. Returning to the app re-checks it on its own (AppClock foreground
    // events, served from the reading cache while it is recent).
    val locationContext = LocalContext.current
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.refreshWeather(force = true)
    }
    LaunchedEffect(Unit) {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            locationContext, android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            locationPermissionLauncher.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    Scaffold(
        snackbarHost = {
            // Lift above the floating ExpressiveNavBar, which would otherwise cover it.
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.padding(bottom = NavBarClearance)
            )
        },
        topBar = {
            CortexTopAppBar(
                title = "Cortex",
                icon = Icons.Rounded.AutoAwesome,
                subtitle = state.date.format(DateTimeFormatter.ofPattern("MMM dd, yyyy")) +
                    if (VaultWriteGate.readOnlyDevice) " · Read-only" else "",
                navigationIcon = {
                    // A read-only device burns nothing.
                    if (!VaultWriteGate.readOnly) FilledTonalIconButton(
                        onClick = { viewModel.compileDay() }, shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Archive,
                            contentDescription = "Compile/Burn Day"
                        )
                    }

                    // Second Brain save feedback (it was gated on isLoading, so it never showed).
                    cloud.wafflecommons.pixelbrainreader.ui.components.SaveStatusIndicator(
                        state = saveState,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                },
                actions = {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    // 15.0's SD6: the private journal stays the phone's; a second device has no way in.
                    if (!VaultWriteGate.secondDevice) FilledTonalIconButton(
                        onClick = {
                            val intent = android.content.Intent(context, cloud.wafflecommons.pixelbrainreader.ui.privatevault.PrivateJournalActivity::class.java)
                            context.startActivity(intent)
                        }, shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Private Vault",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    
                    FilledTonalIconButton(
                        onClick = onNavigateToSettings, shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            // 13.7 (OH): Focus in the modes that show it, and while a session runs (to stop it).
            val focusOffered = ModeBlocks.FOCUS !in visibility.hiddenBlocks || focusSession != null
            val fabItems = listOfNotNull(
                FabActionItem(icon = Icons.Rounded.Mic, label = "Voice note") {
                    fabExpanded = false
                    dictation.start()
                },
                FabActionItem(icon = Icons.Rounded.Mood, label = "Mood Check-in") {
                    fabExpanded = false
                    onCheckInClicked()
                },
                FabActionItem(icon = Icons.Rounded.Event, label = "Timeline") {
                    fabExpanded = false
                    showAddTimelineDialog = true
                },
                FabActionItem(icon = Icons.Rounded.Checklist, label = "Task") {
                    fabExpanded = false
                    showAddTaskDialog = true
                },
                FabActionItem(icon = Icons.Rounded.TextFields, label = "Scratchpad") {
                    fabExpanded = false
                    showQuickCaptureSheet = true
                },
                if (focusOffered) {
                    FabActionItem(icon = Icons.Rounded.Timer, label = "Focus") {
                        fabExpanded = false
                        showFocusDialog = true
                    }
                } else {
                    null
                }
            )

            // Lift the FAB to sit just above the floating nav bar (which overlays content). Beside the
            // side rail there is no bar: it keeps the standard corner, clear of the last block.
            // A read-only device adds nothing.
            if (!VaultWriteGate.readOnly) Box(modifier = Modifier.padding(bottom = if (LocalNavRail.current) 0.dp else 66.dp)) {
                CortexExpandableFAB(
                    expanded = fabExpanded,
                    onExpandedChange = { fabExpanded = it },
                    items = fabItems
                )
            }
        }
    ) { padding ->
        cloud.wafflecommons.pixelbrainreader.ui.components.PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.triggerSync() },
            statusText = (syncState as? SyncState.Syncing)?.step?.label,
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
        ) {
        Box(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .imePadding()
                    .fillMaxSize()
            ) {
                val isWide = maxWidth > 600.dp

            if (state.isLoading && state.timelineEvents.isEmpty() && state.dailyTasks.isEmpty()) {
                 DailyNoteSkeleton()
            } else {
                // One column on a phone and a tablet in portrait. On a wide window (a tablet in
                // landscape, an unfolded Fold) the day's blocks pack into two: each goes under the
                // shorter column, in the user's order; what sits above them keeps the full width.
                val twoColumns = isWideLayout()
                // Mode (Work / Personal / Off, under the user's names) and the tools hub
                val modeChips: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        cloud.wafflecommons.pixelbrainreader.ui.modes.ModeChip(
                            visibility = visibility,
                            onClick = { showModeSheet = true }
                        )
                        // The mode may hide the tools hub's chip (E1, 12.21).
                        if (cloud.wafflecommons.pixelbrainreader.data.modes.ModeTabs.TOOLKIT !in visibility.hiddenTabs) {
                            Spacer(Modifier.width(8.dp))
                            androidx.compose.material3.FilledTonalButton(
                                onClick = onOpenWork,
                                shapes = androidx.compose.material3.ButtonDefaults.shapes(),
                                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            ) {
                                Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(visibility.appearance.toolkitName)
                            }
                        }
                    }
                }
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(if (twoColumns) 2 else 1),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    // Room under the last block for the floating + button, so "More today" never sits beneath it.
                    contentPadding = PaddingValues(top = 16.dp, bottom = NavBarClearance + 88.dp),
                    verticalItemSpacing = 24.dp,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    if (!twoColumns) {
                        item(key = "mode", span = StaggeredGridItemSpan.FullLine) { modeChips() }
                    }

                    // One input for the whole day: it files the line itself. On a wide window the mode
                    // chips share its line, leaving more of the height to the day. (The input keeps its
                    // place in this item either way, so a line half typed survives a rotation.)
                    // A read-only device files nothing: no Add box (on a wide window the line keeps the chips).
                    // A second device files each line into its inbox (15.0's SD6).
                    if (twoColumns || !VaultWriteGate.readOnlyDevice) item(key = "quick-add", span = StaggeredGridItemSpan.FullLine) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (twoColumns) {
                                modeChips()
                                Spacer(Modifier.width(16.dp))
                            }
                            if (!VaultWriteGate.readOnlyDevice) QuickAddBar(
                                onCapture = viewModel::capture,
                                onVoice = { dictation.start() },
                                modifier = Modifier.weight(1f),
                                onInbox = if (VaultWriteGate.secondDevice) viewModel::captureToInbox else null
                            )
                        }
                    }
                    // A read-only device whose copy no longer matches GitHub (its tripwire)
                    if (readOnlyDrift.isNotEmpty()) {
                        item(key = "read-only-drift", span = StaggeredGridItemSpan.FullLine) {
                            ReadOnlyDriftBanner(changes = readOnlyDrift, onReset = viewModel::resetToGitHub)
                        }
                    }

                    // A sync stopped on files changed both here and on GitHub: the pulls wait for a choice
                    syncConflict?.let { pending ->
                        item(key = "sync-conflict", span = StaggeredGridItemSpan.FullLine) {
                            cloud.wafflecommons.pixelbrainreader.ui.sync.SyncConflictBanner(pending = pending, onResolve = onOpenSyncConflicts)
                        }
                    }

                    // Changes held back by the confidentiality guard
                    if (guardHeld.isNotEmpty()) {
                        item(key = "guard", span = StaggeredGridItemSpan.FullLine) {
                            cloud.wafflecommons.pixelbrainreader.ui.guard.GuardHoldBanner(
                                held = guardHeld,
                                onReview = onOpenConfidentiality
                            )
                        }
                    }

                    // The on-device AI failed its latest self-test (after a download, or from Settings).
                    selfTest?.takeIf { !it.passed }?.let { failed ->
                        item(key = "ai-self-test", span = StaggeredGridItemSpan.FullLine) {
                            AiSelfTestBanner(result = failed, onDetails = onNavigateToSettings)
                        }
                    }

                    // What the last sync brought, until dismissed.
                    if (syncDigest?.let { !it.dismissed && it.total > 0 } == true) {
                        item(key = "sync-digest", span = StaggeredGridItemSpan.FullLine) {
                            cloud.wafflecommons.pixelbrainreader.ui.work.SyncDigestCard(onOpen = onOpenActivity, viewModel = activityViewModel)
                        }
                    }

                    // The days after a leave: what changed meanwhile (Work mode only).
                    if (leaveReturn != null && !visibility.hideWork) {
                        item(key = "back-from-leave", span = StaggeredGridItemSpan.FullLine) {
                            cloud.wafflecommons.pixelbrainreader.ui.work.BackFromLeaveCard(onOpenNote = onOpenNote, viewModel = leaveViewModel)
                        }
                    }

                    // An earlier day's unfinished tasks, offered on today's page only (12.11.0): Bring adds one
                    // to today's board, Dismiss forgets it on this phone. The earlier note is never rewritten.
                    rolloverOffer?.takeIf { it.to == state.date && !VaultWriteGate.readOnly }?.let { offer ->
                        item(key = "rollover", span = StaggeredGridItemSpan.FullLine) {
                            TaskRolloverCard(
                                offer = offer,
                                onBring = rolloverViewModel::bring,
                                onDismiss = rolloverViewModel::dismiss,
                                onBringAll = { rolloverViewModel.bringAll() },
                                onDismissAll = { rolloverViewModel.dismissAll() }
                            )
                        }
                    }

                    // The end of the workday (12.14, D8): today's page only, a banner, not a block.
                    shutdown?.takeIf { it.day == state.date && !VaultWriteGate.readOnly }?.let { wrapUp ->
                        item(key = "shutdown", span = StaggeredGridItemSpan.FullLine) {
                            ShutdownBanner(
                                state = wrapUp,
                                onTomorrow = shutdownViewModel::tomorrow,
                                onSomeday = shutdownViewModel::someday,
                                onLetGo = shutdownViewModel::letGo,
                                onLogWin = shutdownViewModel::logWin,
                                winLogged = winLoggedDay == wrapUp.day,
                                winProblem = winProblem,
                                onOpenInbox = onOpenInbox,
                                onCloseDay = shutdownViewModel::closeDay
                            )
                        }
                    }
                    shutdownOffer?.let { offer ->
                        item(key = "shutdown-offer", span = StaggeredGridItemSpan.FullLine) {
                            ShutdownOfferCard(offer = offer, onSwitch = shutdownViewModel::acceptOffer, onDismiss = shutdownViewModel::dismissOffer)
                        }
                    }

                    // The day's blocks: the ones the user shows first, then the "More today" fold.
                    val hasContent: (DailySection) -> Boolean = { s ->
                        when (s) {
                            DailySection.COUNTDOWNS -> countdowns.isNotEmpty()
                            DailySection.ECHOES -> memoryEchoes.isNotEmpty()
                            DailySection.SCRATCHPAD -> state.scratchNotes.isNotEmpty()
                            DailySection.PROJECTS -> dailyProjects.isNotEmpty()
                            DailySection.DUE -> dueItems.isNotEmpty()
                            // Shown once the mode's feeds have headlines, all read included (it says so).
                            DailySection.WATCH -> watchDaily.hasFeeds && watchDaily.anyCached
                            DailySection.DAYS_LIKE -> daysLike?.rows?.isNotEmpty() == true
                            else -> true
                        }
                    }
                    val renderSection: LazyStaggeredGridScope.(DailySection, Int) -> Unit = { s, index ->
                        when (s) {
                            DailySection.WEATHER -> item(key = "weather") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    PremiumWeatherCard(weather = state.weather)
                                }
                            }
                            DailySection.COUNTDOWNS -> item(key = "countdowns") {
                                cloud.wafflecommons.pixelbrainreader.ui.modes.CountdownCard(countdowns)
                            }
                            DailySection.VITALS -> item(key = "vitals") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    val moodData = state.moodData
                                    val lastUpdate = remember(moodData) { moodData?.entries?.firstOrNull()?.time }
                                    // Screen-share safe: no mood or health figures on screen.
                                    val hideHealth = visibility.hideHealth
                                    val recovery by recoveryViewModel.state.collectAsStateWithLifecycle()
                                    // The day's top tags through the mapping (MD13, MD15): old names count as their tag.
                                    val book by moodLook.book.collectAsStateWithLifecycle()
                                    val topTags = remember(moodData, book) { book.topOf(moodData?.entries.orEmpty()) }
                                    val dayPlaces by viewModel.places.collectAsStateWithLifecycle()
                                    // The day's quadrant and its top words (v14, MM5, the owner's Q19).
                                    val meterWords = cloud.wafflecommons.pixelbrainreader.ui.mood.LocalMeterWords.current
                                    val dayLook = remember(moodData, meterWords) {
                                        cloud.wafflecommons.pixelbrainreader.ui.mood.MoodMeterLook.day(moodData?.entries.orEmpty(), meterWords)
                                    }
                                    DailyNoteHeader(
                                        emoji = if (hideHealth) null else moodData?.summary?.mainEmoji,
                                        lastUpdate = if (hideHealth) null else lastUpdate,
                                        topDailyTags = if (hideHealth) emptyList() else topTags,
                                        healthMetrics = if (hideHealth) null else state.healthMetrics,
                                        moodTrend = if (hideHealth) emptyList() else state.moodTrend,
                                        // Last night's verdict, on today's page only.
                                        recovery = recovery.readout?.verdict?.takeIf { !hideHealth && state.date == recovery.readout?.night?.date },
                                        // Beside another block, its top lines up with that block's.
                                        verticalMargin = if (twoColumns) 0.dp else 8.dp,
                                        tagBook = book,
                                        // The face opens the Mood tab (MD15); a hidden mood shows the hidden mark (MD18).
                                        onOpenMood = cloud.wafflecommons.pixelbrainreader.ui.mood.LocalOpenMoodTab.current,
                                        moodHidden = hideHealth,
                                        // The halo's quadrant tone and the top words hide with the face (Q19).
                                        quadrant = if (hideHealth) null else dayLook.quadrant,
                                        topWords = if (hideHealth) emptyList() else dayLook.topWords,
                                        // 15.0's EC (R44): today's places, hidden under screen-share safe; a long-press
                                        // removes a wrong one on the phone.
                                        places = if (visibility.screenShareSafe) emptyList() else dayPlaces,
                                        onRemovePlace = if (VaultWriteGate.readOnly) null else viewModel::removePlace
                                    )
                                }
                            }
                            DailySection.MANTRA -> item(key = "mantra") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    Text(
                                        text = state.mantra,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            DailySection.GRATITUDE -> item(key = "gratitude") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    GratitudeSection(
                                        gratitudes = gratitudes,
                                        onAddGratitude = viewModel::addGratitude,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }
                            DailySection.ECHOES -> item(key = "echoes") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    cloud.wafflecommons.pixelbrainreader.ui.components.MemoryEchoSection(
                                        echoes = memoryEchoes,
                                        onOpenNote = onOpenNote,
                                        onMarkReviewed = viewModel::markEchoReviewed,
                                        modifier = Modifier.padding(bottom = 16.dp),
                                        onAnswer = viewModel::answerEcho,
                                        onChooseFolders = if (cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate.readOnly) null else ({ echoFoldersOpen = true })
                                    )
                                }
                            }
                            DailySection.TIMELINE -> item(key = "timeline") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    Column {
                                        TimelineHeader()
                                        Spacer(Modifier.height(8.dp))
                                        TimelineList(events = timelineEvents, onEdit = onTimelineTap, artOf = gameArtOf, textOf = timelineText)
                                    }
                                }
                            }
                            DailySection.TASKS -> item(key = "tasks") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    Column {
                                        JournalHeader()
                                        Spacer(Modifier.height(8.dp))
                                        TaskList(
                                            tasks = state.dailyTasks,
                                            onToggle = { id, done -> viewModel.toggleTask(id, done) },
                                            onEdit = { editTaskEntry = it }
                                        )
                                    }
                                }
                            }
                            DailySection.SECOND_BRAIN -> item(key = "second-brain") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    SecondBrainSection(
                                        ideas = viewModel.ideasText,
                                        notes = viewModel.notesText,
                                        onIdeasChange = viewModel::onIdeasChanged,
                                        onNotesChange = viewModel::onNotesChanged
                                    )
                                }
                            }
                            DailySection.PROJECTS -> item(key = "projects") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    DailyProjectsSection(
                                        projects = dailyProjects,
                                        isPinned = projectsPinned,
                                        onOpenProject = onOpenProject,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }
                            DailySection.WATCH -> item(key = "watch") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    val context = androidx.compose.ui.platform.LocalContext.current
                                    val readOnly = VaultWriteGate.readOnly
                                    WatchSection(
                                        daily = watchDaily,
                                        now = remember(watchDaily) { System.currentTimeMillis() },
                                        onRead = { entry ->
                                            if (readOnly) {
                                                // A read-only device imports nothing: the article opens outside the
                                                // app, and is read on this device.
                                                watchViewModel.openedOutside(entry)
                                                runCatching {
                                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, entry.url.toUri()))
                                                }
                                            } else {
                                                watchViewModel.read(entry)
                                                onOpenReader()
                                            }
                                        },
                                        onImport = if (readOnly) null else { entry ->
                                            if (watchViewModel.import(entry)) {
                                                android.widget.Toast.makeText(context, "Importing to the inbox…", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onSeeAll = onOpenFeeds,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }
                            DailySection.DUE -> item(key = "due") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    DueTodaySection(
                                        items = dueItems,
                                        today = state.date,
                                        onOpenNote = onOpenNote,
                                        onOpenChores = onOpenChores,
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }
                            DailySection.DAYS_LIKE -> item(key = "days-like") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    val emojiSet by moodLook.emojiSet.collectAsStateWithLifecycle()
                                    val moodWords by moodLook.words.collectAsStateWithLifecycle()
                                    daysLike?.let { days ->
                                        DaysLikeSection(
                                            days = days,
                                            emojiSet = emojiSet,
                                            words = moodWords,
                                            onOpenDay = onOpenNote,
                                            modifier = Modifier.padding(bottom = 16.dp)
                                        )
                                    }
                                }
                            }
                            DailySection.SCRATCHPAD -> item(key = "scratchpad") {
                                cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                    ScratchpadWidget(
                                        scraps = state.scratchNotes,
                                        onDelete = { viewModel.deleteScrap(it) },
                                        onPromote = { viewModel.promoteScrapToIdeas(it) }
                                    )
                                }
                            }
                        }
                    }
                    // In one column wider than a phone (a tablet in portrait), Timeline and Tasks sit side by
                    // side when they follow each other in a group (in the place of the first of the two);
                    // otherwise each keeps its own place. In two columns they pack like the other blocks, so
                    // they fill the space under a short block instead of waiting below the tallest one.
                    val renderGroup: LazyStaggeredGridScope.(List<DailySection>) -> Unit = { group ->
                        val visible = group.filter(hasContent)
                        val pairAt = if (isWide && !twoColumns) timelineTasksPairAt(visible) else null
                        visible.forEachIndexed { index, s ->
                            if (pairAt != null && index == pairAt + 1) return@forEachIndexed
                            if (index == pairAt) {
                                item(key = "timeline-tasks", span = StaggeredGridItemSpan.FullLine) {
                                    cloud.wafflecommons.pixelbrainreader.ui.utils.StaggeredEntry(index = index) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Column(modifier = Modifier.weight(0.4f)) {
                                                TimelineHeader()
                                                Spacer(Modifier.height(8.dp))
                                                TimelineList(events = timelineEvents, onEdit = onTimelineTap, artOf = gameArtOf, textOf = timelineText)
                                            }
                                            Column(modifier = Modifier.weight(0.6f)) {
                                                JournalHeader()
                                                Spacer(Modifier.height(8.dp))
                                                TaskList(
                                                    tasks = state.dailyTasks,
                                                    onToggle = { id, done -> viewModel.toggleTask(id, done) },
                                                    onEdit = { editTaskEntry = it }
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                renderSection(s, index)
                            }
                        }
                    }
                    val shownGroup = sectionOrder.filter { it in shownSections && modeShows(it) }
                    val foldGroup = sectionOrder.filter { it !in shownSections && modeShows(it) }
                    renderGroup(shownGroup)
                    // Days like this computes only once the fold opens: until then the fold names it.
                    if (foldGroup.any { hasContent(it) || (it == DailySection.DAYS_LIKE && daysLikeOffered) }) {
                        item(key = "more-today", span = StaggeredGridItemSpan.FullLine) {
                            MoreTodayHeader(
                                summary = moreTodaySummary(
                                    fold = foldGroup.toSet(),
                                    // 13.4: the day's play counts among its moments (a day of play alone has some).
                                    moments = state.timelineEvents.size + todaysGameRows.size,
                                    tasks = state.dailyTasks.count { !it.isDone },
                                    gratitude = gratitudes.size,
                                    echoes = memoryEchoes.size,
                                    scraps = state.scratchNotes.size,
                                    hasIdeas = viewModel.ideasText.isNotBlank() || viewModel.notesText.isNotBlank(),
                                    countdowns = countdowns.size,
                                    projects = dailyProjects.size,
                                    due = dueItems.size,
                                    // 13.4: the unread headlines.
                                    headlines = watchDaily.unread,
                                    daysLike = daysLikeOffered
                                ),
                                expanded = moreExpanded,
                                onToggle = { layoutViewModel.setMoreExpanded(!moreExpanded) }
                            )
                        }
                        if (moreExpanded) renderGroup(foldGroup)
                    }
                }
            }
            
            // Backdrop Overlay
            AnimatedVisibility(
                visible = fabExpanded,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { fabExpanded = false }
                )
        }
    }
    } // Custom PullToRefreshBox
    } // Scaffold content
    } // Scaffold

    if (showAddTimelineDialog) {
        AddTimelineDialog(
            onDismiss = { showAddTimelineDialog = false },
            onConfirm = { content, time ->
                viewModel.addTimelineEntry(content, time)
                showAddTimelineDialog = false
            }
        )
    }

    // A focus session (12.14, D9): start one, or stop the running one.
    if (showFocusDialog) {
        FocusDialog(
            session = focusSession,
            onStart = { minutes -> focusViewModel.start(minutes); showFocusDialog = false },
            onStop = { focusViewModel.stop(); showFocusDialog = false },
            onDismiss = { showFocusDialog = false }
        )
    }

    if (showAddTaskDialog) {
        AddTaskDialog(
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { label, date, time ->
                viewModel.addTask(label, date, time)
                showAddTaskDialog = false
            }
        )
    }

    if (showQuickCaptureSheet) {
        QuickCaptureSheet(
            onDismiss = { showQuickCaptureSheet = false },
            onSave = { content, color ->
                viewModel.saveScrap(content, color)
                showQuickCaptureSheet = false
            }
        )
    }

    // Open when the screen starts being shared, a meeting's line leaves it too (15.1's MT).
    editTimelineEntry?.takeUnless { MeetingTitles.hides(it, visibility.screenShareSafe) }?.let { entryToEdit ->
        EditTimelineDialog(
            initialContent = entryToEdit.content,
            initialTime = entryToEdit.time,
            onDismiss = { editTimelineEntry = null },
            onDelete = {
                viewModel.deleteTimelineEvent(entryToEdit)
                editTimelineEntry = null
            },
            onConfirm = { newContent, newTime ->
                viewModel.updateTimelineEntry(entryToEdit.copy(content = newContent, time = newTime))
                editTimelineEntry = null
            }
        )
    }

    if (editTaskEntry != null) {
        val taskToEdit = editTaskEntry!!
        val scheduledTime = taskToEdit.scheduledTime?.let {
            LocalTime.parse(it, DateTimeFormatter.ofPattern("HH:mm"))
        }

        EditTaskDialog(
            initialLabel = taskToEdit.label,
            initialTime = scheduledTime,
            onDismiss = { editTaskEntry = null },
            onDelete = {
                viewModel.deleteTask(taskToEdit)
                editTaskEntry = null
            },
            onConfirm = { newLabel, newTime ->
                val newTimeStr = newTime?.format(DateTimeFormatter.ofPattern("HH:mm"))
                viewModel.updateTask(taskToEdit.copy(label = newLabel, scheduledTime = newTimeStr))
                editTaskEntry = null
            }
        )
    }
}

// --- Components ---

@Composable
private fun SecondBrainSection(
    ideas: String,
    notes: String,
    onIdeasChange: (String) -> Unit,
    onNotesChange: (String) -> Unit
) {
    val textColor = MaterialTheme.colorScheme.onSurface
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest

    val visualTransformation = remember(textColor, primaryColor) {
        MarkdownVisualTransformation(textColor, primaryColor, codeBackground)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        
        // Ideas
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🧠 Ideas / Second Brain",
                style = MaterialTheme.typography.titleMedium,
                color = secondaryColor,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = ideas,
                onValueChange = onIdeasChange,
                readOnly = VaultWriteGate.readOnly,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                placeholder = { Text("Capture lightning ideas...", color = textColor.copy(alpha = 0.4f)) },
                visualTransformation = visualTransformation,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    lineHeight = 26.sp,
                    color = textColor
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = primaryColor.copy(alpha = 0.5f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.3f)
                ),
                shape = MaterialTheme.shapes.medium
            )
        }
        
        // Notes
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "📑 Notes / Self-care",
                style = MaterialTheme.typography.titleMedium,
                color = secondaryColor,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = notes,
                onValueChange = onNotesChange,
                readOnly = VaultWriteGate.readOnly,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                placeholder = { Text("Reflection, gratitude, logs...", color = textColor.copy(alpha = 0.4f)) },
                visualTransformation = visualTransformation,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    lineHeight = 26.sp,
                    color = textColor
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = secondaryColor.copy(alpha = 0.5f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.3f)
                ),
                shape = MaterialTheme.shapes.medium
            )
        }
    }
}

@Composable
private fun TimelineHeader(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp), /* Added padding just in case */
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DailyBlockHeader(icon = Icons.Rounded.Schedule, title = "Timeline", modifier = Modifier.weight(1f) // Fix for Folded Mode
        )
    }
}

@Composable
private fun JournalHeader(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DailyBlockHeader(icon = Icons.Rounded.Checklist, title = "Tasks", modifier = Modifier.weight(1f) // Fix for Folded Mode
        )
    }
}

/**
 * The day's timeline; [artOf] gives a game line its game's picture (13.4, P1), null for any other entry;
 * [textOf] is what a line says (15.1's MT: never a meeting's title on a shared screen).
 */
@Composable
private fun TimelineList(
    events: List<TimelineEntryEntity>,
    onEdit: (TimelineEntryEntity) -> Unit,
    artOf: (TimelineEntryEntity) -> cloud.wafflecommons.pixelbrainreader.data.games.GameArt?,
    textOf: (TimelineEntryEntity) -> String
) {
    if (events.isEmpty()) {
        Text(
            text = "No events recorded yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp)
        )
    } else {
        Column(modifier = Modifier.padding(start = 8.dp)) {
            val sortedEvents = events.sortedBy { it.time }
            sortedEvents.forEachIndexed { index, event ->
                TimelineItem(
                    event = event,
                    text = textOf(event),
                    isLast = index == sortedEvents.lastIndex,
                    onClick = { onEdit(event) },
                    art = artOf(event)
                )
            }
        }
    }
}

@Composable
private fun TimelineItem(
    event: TimelineEntryEntity,
    text: String,
    isLast: Boolean,
    onClick: () -> Unit,
    art: cloud.wafflecommons.pixelbrainreader.data.games.GameArt? = null
) {
    Row(modifier = Modifier.height(IntrinsicSize.Min).clickable { onClick() }.padding(vertical = 4.dp)) {
        // Time Column & Line
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(48.dp)
        ) {
            Text(
                text = event.time.format(DateTimeFormatter.ofPattern("HH:mm")),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            
            // 13.2: a small expressive cookie instead of the dot
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(androidx.compose.material3.MaterialShapes.Cookie4Sided.toShape())
                    .background(MaterialTheme.colorScheme.primary)
            )
            
            // Line
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
                )
            }
        }
        
        Spacer(modifier = Modifier.width(12.dp))

        // Content. 13.4 (P1): a game line shows its game's picture first, on screen only. Its fixed size
        // answers this row's intrinsic measure itself: the picture's own layout can't.
        if (art != null) {
            Row(modifier = Modifier.padding(bottom = 24.dp)) {
                cloud.wafflecommons.pixelbrainreader.ui.games.GamePicture(
                    art = art,
                    modifier = Modifier.size(cloud.wafflecommons.pixelbrainreader.ui.games.GamePictureSizes.Daily),
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 24.dp) // Spacing for next item
            )
        }
    }
}

@Composable
private fun TaskList(tasks: List<DailyTaskEntity>, onToggle: (String, Boolean) -> Unit, onEdit: (DailyTaskEntity) -> Unit) {
    if (tasks.isEmpty()) {
        Text(
            text = "All caught up.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp)
        )
    } else {
        // IRON SORTING:
        // 1. Incomplete before Complete
        // 2. Timed tasks (ASC) before No-time tasks
        // 3. No-time tasks at the bottom
        val sorted = remember(tasks) {
            tasks.sortedWith(
                compareBy<DailyTaskEntity> { it.isDone }
                    .thenBy { it.scheduledTime == null } // False (has time) < True (null) -> Timed first
                    .thenBy { it.scheduledTime }
                    .thenByDescending { it.priority }
            )
        }

        // 13.2: the Android 16 list, one segmented group.
        cloud.wafflecommons.pixelbrainreader.ui.components.SegmentedGroup {
            sorted.forEach { task ->
                TaskItem(task, onToggle, onEdit)
            }
        }
    }
}

@Composable
private fun TaskItem(task: DailyTaskEntity, onToggle: (String, Boolean) -> Unit, onEdit: (DailyTaskEntity) -> Unit) {
    // A read-only device shows the board and changes nothing on it (12.15, S2).
    val editable = !VaultWriteGate.readOnly
    Surface(
        onClick = { onEdit(task) },
        enabled = editable,
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CortexIconButton(
                onClick = { onToggle(task.id, !task.isDone) },
                enabled = editable,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = if (task.isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (task.isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (task.scheduledTime != null) {
                        Text(
                            text = task.scheduledTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    Text(
                        text = task.label,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (task.isDone) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        color = if (task.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (task.priority > 1) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = "‼️",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTimelineDialog(onDismiss: () -> Unit, onConfirm: (String, LocalTime) -> Unit) {
    var content by remember { mutableStateOf("") }
    // Ideally use a TimePicker... simplifying to "Auto Now" for speed as per previous iteration unless demanded.
    // User Constraint: "Action: 'Add' button opens a TimePicker + TextField."
    // Let's implemented a TimePicker properly this time.
    
    val timePickerState = rememberTimePickerState(
        initialHour = LocalTime.now().hour,
        initialMinute = LocalTime.now().minute,
        is24Hour = true
    )
    val contentFocus = remember { androidx.compose.ui.focus.FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Moment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("What happened?") },
                    // One line: a timeline entry is one line of the daily note.
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(contentFocus)
                )
                TimeInput(state = timePickerState) // Or TimePicker for full dial
            }
            // Focus the text field (not the TimeInput, which otherwise grabs focus)
            // when the dialog opens.
            LaunchedEffect(Unit) { contentFocus.requestFocus() }
        },
        confirmButton = {
            Button(onClick = { 
                if (content.isNotBlank()) {
                    onConfirm(content, LocalTime.of(timePickerState.hour, timePickerState.minute))
                }
            }, shapes = ButtonDefaults.shapes()) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTaskDialog(onDismiss: () -> Unit, onConfirm: (String, java.time.LocalDate, LocalTime?) -> Unit) {
    var label by remember { mutableStateOf("") }
    var useTime by remember { mutableStateOf(false) }
    var selectedDate by remember { mutableStateOf(java.time.LocalDate.now()) }
    val labelFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    
    val context = androidx.compose.ui.platform.LocalContext.current
    val dateFormatter = java.time.format.DateTimeFormatter.ofPattern("EEE, MMM dd")

    val timePickerState = rememberTimePickerState(
        initialHour = LocalTime.now().hour,
        initialMinute = LocalTime.now().minute,
        is24Hour = true
    )
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Goal / Task") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(labelFocus)
                )
                LaunchedEffect(Unit) { labelFocus.requestFocus() }

                // Date Picker
                Row(
                    verticalAlignment = Alignment.CenterVertically, 
                    modifier = Modifier.fillMaxWidth().clickable {
                        android.app.DatePickerDialog(
                            context,
                            { _, y, m, d -> selectedDate = java.time.LocalDate.of(y, m + 1, d) },
                            selectedDate.year,
                            selectedDate.monthValue - 1,
                            selectedDate.dayOfMonth
                        ).show()
                    }
                ) {
                    Icon(Icons.Default.AddCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (selectedDate == java.time.LocalDate.now()) "Today" else selectedDate.format(dateFormatter),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Time Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { useTime = !useTime }
                ) {
                    cloud.wafflecommons.pixelbrainreader.ui.components.CortexBouncyCheckbox(
                        checked = useTime, 
                        onCheckedChange = { useTime = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Scheduled Time?")
                }
                
                // Visible Time Input
                AnimatedVisibility(visible = useTime) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TimeInput(state = timePickerState)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { 
                if (label.isNotBlank()) {
                     val time = if (useTime) LocalTime.of(timePickerState.hour, timePickerState.minute) else null
                     onConfirm(label, selectedDate, time)
                } 
            }, shapes = ButtonDefaults.shapes()) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickCaptureSheet(
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit
) {
    var content by remember { mutableStateOf("") }
    val colors = listOf(MaterialTheme.colorScheme.surfaceVariant) +
        cloud.wafflecommons.pixelbrainreader.ui.theme.NotePastels.swatches
    var selectedColor by remember { mutableStateOf(colors[0]) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
                // imePadding only: the ModalBottomSheet already insets for the nav bar,
                // so adding navigationBarsPadding() double-counts it and leaves a gap
                // above the keyboard.
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Quick Capture",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp)
                    .focusRequester(focusRequester),
                placeholder = { Text("What's on your mind?", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = selectedColor.copy(alpha = 0.1f),
                    unfocusedContainerColor = selectedColor.copy(alpha = 0.05f)
                ),
                shape = RoundedCornerShape(16.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Color Selectors
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(color, androidx.compose.foundation.shape.CircleShape)
                                .clickable { selectedColor = color }
                                .let { if (selectedColor == color) it.border(2.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape) else it }
                        )
                    }
                }

                Button(
                    onClick = { if (content.isNotBlank()) onSave(content, selectedColor.toArgb()) },
                    shapes = ButtonDefaults.shapes(shape = RoundedCornerShape(12.dp))
                ) {
                    Text("Save Scrap")
                }
            }
            
            Spacer(modifier = Modifier.height(24.dp))
        }

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ScratchpadWidget(
    scraps: List<ScratchNoteEntity>,
    onDelete: (ScratchNoteEntity) -> Unit,
    onPromote: (ScratchNoteEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "💡 Scratchpad",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(end = 16.dp)
        ) {
            items(scraps, key = { it.id }) { scrap ->
                Box(Modifier.animateItem()) {
                    ScratchItem(scrap, onDelete, onPromote)
                }
            }
        }
    }
}

@Composable
private fun ScratchItem(
    scrap: ScratchNoteEntity,
    onDelete: (ScratchNoteEntity) -> Unit,
    onPromote: (ScratchNoteEntity) -> Unit
) {
    Surface(
        modifier = Modifier
            .width(220.dp)
            .heightIn(min = 100.dp, max = 160.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(scrap.color).copy(alpha = 0.15f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(scrap.color).copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = scrap.content,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!VaultWriteGate.readOnly) CortexIconButton(onClick = { onDelete(scrap) }) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "Delete",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                if (!VaultWriteGate.readOnly) CortexIconButton(onClick = { onPromote(scrap) }) {
                    Icon(
                        imageVector = Icons.Default.Upgrade,
                        contentDescription = "Promote to Ideas",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditTimelineDialog(
    initialContent: String, 
    initialTime: LocalTime,
    onDismiss: () -> Unit,
    onDelete: () -> Unit = {},
    onConfirm: (String, LocalTime) -> Unit
) {
    var content by remember { mutableStateOf(initialContent) }
    
    val timePickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = true
    )
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Moment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("What happened?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TimeInput(state = timePickerState)
            }
        },
        confirmButton = {
            Button(onClick = { 
                if (content.isNotBlank()) {
                    onConfirm(content, LocalTime.of(timePickerState.hour, timePickerState.minute))
                }
            }, shapes = ButtonDefaults.shapes()) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete, shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
                TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditTaskDialog(
    initialLabel: String, 
    initialTime: LocalTime?, 
    onDismiss: () -> Unit,
    onDelete: () -> Unit = {},
    onConfirm: (String, LocalTime?) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var useTime by remember { mutableStateOf(initialTime != null) }
    
    val timePickerState = rememberTimePickerState(
        initialHour = initialTime?.hour ?: LocalTime.now().hour,
        initialMinute = initialTime?.minute ?: LocalTime.now().minute,
        is24Hour = true
    )
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Goal / Task") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { useTime = !useTime }
                ) {
                    cloud.wafflecommons.pixelbrainreader.ui.components.CortexBouncyCheckbox(
                        checked = useTime, 
                        onCheckedChange = { useTime = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Scheduled Time?")
                }
                
                AnimatedVisibility(visible = useTime) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        TimeInput(state = timePickerState)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { 
                if (label.isNotBlank()) {
                     val time = if (useTime) LocalTime.of(timePickerState.hour, timePickerState.minute) else null
                     onConfirm(label, time)
                } 
            }, shapes = ButtonDefaults.shapes()) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete, shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
                TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            }
        }
    )
}



