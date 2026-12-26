@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexTopAppBar
import cloud.wafflecommons.pixelbrainreader.ui.components.PullToRefreshBox
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.modes.HealthPrivacyGate
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModesViewModel
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import cloud.wafflecommons.pixelbrainreader.ui.utils.ContentMaxWidth
import cloud.wafflecommons.pixelbrainreader.ui.utils.isWideLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The space under each block of the tab (the check-in rows stand 2 dp apart, a segmented list). */
internal val MOOD_BLOCK_GAP: Dp = 14.dp

/** What the page's blocks ask of the two ViewModels. */
@Immutable
private class MoodPageActions(
    val calendar: MoodCalendarActions,
    val onOpenNew: (LocalDate, Int?) -> Unit,
    val onOpenEdit: (LocalDate, MoodEntry) -> Unit,
    val onDelete: (LocalDate, MoodEntry) -> Unit,
    val onHighlight: (String?) -> Unit,
    val onWindow: (Int) -> Unit,
    val onOpenMoodSettings: () -> Unit
)

/**
 * The Mood tab (13.5, MD1–MD12): one page, one scroll, nothing folded (MD2): the calendar, the
 * chosen day's card and its check-ins, then "What moves my mood". From 840 dp the calendar and the
 * patterns sit on the left and the day on the right, on its own scroll (MD9). Pull to refresh starts
 * a sync (default 12); screen-share safe hides the page and its pill (MD18). A read-only device reads
 * everything, with no faces row, no editing and no swipe (default 16).
 */
@Composable
fun MoodHistoryScreen(
    onOpenMoodSettings: () -> Unit = {},
    viewModel: MoodTabViewModel = hiltViewModel(),
    patternsViewModel: MoodPatternsViewModel = hiltViewModel(),
    modesViewModel: ModesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheet by viewModel.sheet.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val patterns by patternsViewModel.state.collectAsStateWithLifecycle()
    val visibility by modesViewModel.visibility.collectAsStateWithLifecycle()
    val hideHealth = visibility.hideHealth
    val snackbar = remember { SnackbarHostState() }

    // Unlike the Games tab, a delete's Undo is never pushed away by another line: nothing else
    // brings a deleted check-in back.
    LaunchedEffect(viewModel, snackbar) {
        var undoShown: Job? = null
        viewModel.messages.collect { message ->
            val undo = message.undo
            // A plain line showing gives way to any newer line.
            snackbar.currentSnackbarData?.takeIf { it.visuals.actionLabel == null }?.dismiss()
            if (undo != null) {
                // The new Undo holds every delete the older one held (MoodTabViewModel merges them):
                // the older one leaves, shown or still queued. Cancelling showSnackbar removes it.
                undoShown?.cancel()
                undoShown = launch {
                    var undone = false
                    try {
                        undone = snackbar.showSnackbar(message.text, actionLabel = "Undo", duration = SnackbarDuration.Long) ==
                            SnackbarResult.ActionPerformed
                        if (undone) viewModel.undo(undo)
                    } finally {
                        // Timed out, swiped, replaced, or gone with the screen: the ViewModel forgets the
                        // batch only if it is still the current one (a replaced one never is).
                        if (!undone) viewModel.undoGone(undo)
                    }
                }
            } else {
                // Waits its turn behind an Undo on screen (SnackbarHostState queues the calls).
                launch { snackbar.showSnackbar(message.text, duration = SnackbarDuration.Short) }
            }
        }
    }

    val actions = remember(viewModel, patternsViewModel, onOpenMoodSettings) {
        MoodPageActions(
            calendar = MoodCalendarActions(
                onSelect = viewModel::select,
                onWeekPage = viewModel::showWeek,
                onMode = viewModel::setMode,
                onStepMonth = viewModel::stepMonth,
                onStepYear = viewModel::stepYear,
                onShowMonth = viewModel::showMonth,
                onToday = viewModel::goToday
            ),
            onOpenNew = viewModel::openNew,
            onOpenEdit = viewModel::openEdit,
            onDelete = viewModel::delete,
            onHighlight = viewModel::highlight,
            onWindow = patternsViewModel::setWindow,
            onOpenMoodSettings = onOpenMoodSettings
        )
    }

    Scaffold(
        topBar = {
            CortexTopAppBar(
                // The tab's own name (default 9): the open tab's emblem matches it, no emblemKey.
                title = "Mood",
                subtitle = if (hideHealth || state.loading) null else MoodText.pill(state.todayDay?.count ?: 0, state.todayDay?.average),
                icon = Icons.Rounded.Mood,
                actions = {
                    CortexIconButton(onClick = onOpenMoodSettings) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Faces and tags")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.padding(bottom = NavBarClearance)) }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = syncState is SyncState.Syncing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            statusText = (syncState as? SyncState.Syncing)?.step?.label
        ) {
            HealthPrivacyGate(hidden = hideHealth, onReveal = { modesViewModel.setScreenShareSafe(false) }) {
                if (isWideLayout()) {
                    WideMoodPage(state, patterns, actions)
                } else {
                    MoodPage(state, patterns, actions)
                }
            }
        }
    }

    // The tab hosts its own sheet (§4.9); MainScreen's shared one stays Daily's. key(open): a new
    // request starts fresh, and an equal one after a recreation gets its saved draft back. While
    // screen-share safe hides the page, an Edit sheet waits closed (MD18) and comes back after.
    val open = sheet
    if (open != null && open.shownWhile(hideHealth)) {
        key(open) {
            when (open) {
                is MoodSheet.New -> MoodCheckInSheet(
                    tags = state.book.tags,
                    book = state.book,
                    emojiSet = state.emojiSet,
                    words = state.words,
                    today = state.today,
                    onSave = viewModel::save,
                    onDismiss = viewModel::closeSheet,
                    initialScore = open.score,
                    day = open.date
                )
                is MoodSheet.Edit -> MoodCheckInSheet(
                    tags = state.book.tags,
                    book = state.book,
                    emojiSet = state.emojiSet,
                    words = state.words,
                    today = state.today,
                    onSave = viewModel::save,
                    onDismiss = viewModel::closeSheet,
                    day = open.date,
                    editing = open.entry,
                    onDelete = {
                        viewModel.delete(open.date, open.entry)
                        viewModel.closeSheet()
                    }
                )
            }
        }
    }
}

/** Under 840 dp: one scroll, centred at ContentMaxWidth with its margins inside it, nothing folded (MD2). */
@Composable
private fun MoodPage(state: MoodTabState, patterns: MoodPatternsState, actions: MoodPageActions) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // MD10: a tag's days show on the calendar, at the top of the page (a pattern's tag or the day's).
    val showTag: (String) -> Unit = { tag ->
        actions.onHighlight(tag)
        scope.launch { listState.animateScrollToItem(if (state.readOnly) 1 else 0) }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val side = max(16.dp, (maxWidth - ContentMaxWidth) / 2 + 16.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, top = 8.dp, end = side, bottom = NavBarClearance),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (state.readOnly) {
                item(key = "read-only") { ReadOnlyNotice(Modifier.padding(bottom = MOOD_BLOCK_GAP)) }
            }
            item(key = "calendar") {
                MoodCalendar(state, actions.calendar, Modifier.padding(bottom = MOOD_BLOCK_GAP))
            }
            highlightItem(state, actions)
            dayItems(state, actions, onTag = showTag)
            moodPatternsItems(
                patterns = patterns,
                book = state.book,
                today = state.today,
                onWindow = actions.onWindow,
                onTag = showTag,
                onOpenMoodSettings = actions.onOpenMoodSettings
            )
        }
    }
}

/** From 840 dp (MD9): the calendar and the patterns on the left, the chosen day on its own scroll on the right. */
@Composable
private fun WideMoodPage(state: MoodTabState, patterns: MoodPatternsState, actions: MoodPageActions) {
    val left = rememberLazyListState()
    val right = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The calendar is on the left: a tag tapped on either side scrolls it into view.
    val showTag: (String) -> Unit = { tag ->
        actions.onHighlight(tag)
        scope.launch { left.animateScrollToItem(0) }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        if (state.readOnly) {
            ReadOnlyNotice(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LazyColumn(
                state = left,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(top = 8.dp, bottom = NavBarClearance),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                item(key = "calendar") {
                    MoodCalendar(state, actions.calendar, Modifier.padding(bottom = MOOD_BLOCK_GAP))
                }
                highlightItem(state, actions)
                moodPatternsItems(
                    patterns = patterns,
                    book = state.book,
                    today = state.today,
                    onWindow = actions.onWindow,
                    onTag = showTag,
                    onOpenMoodSettings = actions.onOpenMoodSettings
                )
            }
            LazyColumn(
                state = right,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(top = 8.dp, bottom = NavBarClearance),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                dayItems(state, actions, onTag = showTag)
            }
        }
    }
}

/** While a tag is highlighted: "Days with <tag> · N" and a way to stop. */
private fun LazyListScope.highlightItem(state: MoodTabState, actions: MoodPageActions) {
    val tag = state.highlightTag ?: return
    item(key = "highlight") {
        val name = state.book.tagFor(tag)?.name ?: tag
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.padding(bottom = MOOD_BLOCK_GAP)
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Days with $name · ${state.highlightDays.size}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f, fill = false)
                )
                CortexIconButton(onClick = { actions.onHighlight(null) }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Stop showing $name's days")
                }
            }
        }
    }
}

/**
 * The chosen day's card, then its check-ins (newest first, a segmented list), or the empty line.
 * [onTag]: a tag on the card shows its days on the calendar and scrolls the calendar into view.
 */
private fun LazyListScope.dayItems(state: MoodTabState, actions: MoodPageActions, onTag: (String) -> Unit) {
    item(key = "day") {
        MoodDayCard(
            state = state,
            onOpenNew = actions.onOpenNew,
            onTagClick = onTag,
            modifier = Modifier.padding(bottom = MOOD_BLOCK_GAP)
        )
    }
    val entries = state.entries
    val day = state.selected
    itemsIndexed(entries, key = { _, entry -> "entry:${entry.key}" }) { index, entry ->
        CheckInRow(
            entry = entry,
            index = index,
            count = entries.size,
            set = state.emojiSet,
            words = state.words,
            book = state.book,
            readOnly = state.readOnly,
            onEdit = { actions.onOpenEdit(day, entry) },
            onDelete = { actions.onDelete(day, entry) },
            modifier = Modifier
                .animateItem()
                .padding(bottom = if (index == entries.lastIndex) MOOD_BLOCK_GAP else 0.dp)
        )
    }
    if (entries.isEmpty() && !state.loading) {
        item(key = "empty") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .padding(bottom = MOOD_BLOCK_GAP),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NoCheckInMark(40.dp, contentDescription = null)
                Text(
                    MoodText.noCheckIn(state.selected, state.today),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
