@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.games

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.CarouselItemDrawInfo
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cloud.wafflecommons.pixelbrainreader.data.games.GameArt
import cloud.wafflecommons.pixelbrainreader.data.games.GameArtRules
import cloud.wafflecommons.pixelbrainreader.data.games.GamePictures
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameGroup
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionGuard
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.OrphanedPage
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexTopAppBar
import cloud.wafflecommons.pixelbrainreader.ui.components.EmptyHint
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import cloud.wafflecommons.pixelbrainreader.ui.components.toneFor
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import cloud.wafflecommons.pixelbrainreader.ui.utils.ContentMaxWidth
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Games tab (RFC-009 §4.1; 13.4, P2: a grid of covers, the review's ui #7). Its own Scaffold
 * under the tab's header ("Games": the tab's drawn emblem matches it), over [GamesContent]. The tab
 * reads the vault only while it is on screen ([GamesViewModel.watch]); a hide, a link and the other
 * fold actions answer in the snackbar, with an Undo where one applies. 13.7 (NG): the header's New
 * game, on a writing device once a game page is there, opens [NewGameDialog]; the page written opens.
 */
@Composable
fun GamesScreen(
    onOpenGame: (String) -> Unit,
    onOpenPsn: () -> Unit,
    onOpenXbox: () -> Unit = {},
    onOpenSteam: () -> Unit = {},
    onOpenMap: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenNote: (String) -> Unit = {},
    viewModel: GamesViewModel = hiltViewModel(),
    newGameViewModel: NewGameViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    var picking by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf<UnlinkedTitle?>(null) }
    var relinking by remember { mutableStateOf<OrphanedPage?>(null) }
    var addingGame by rememberSaveable { mutableStateOf(false) }

    // 13.4: the tab reads only while it is started (the audit's background reloads); each return loads once.
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.watch() }
    }
    // 13.7 (NG): the page New game wrote opens at once, the dialog closed.
    val openGame by rememberUpdatedState(onOpenGame)
    LaunchedEffect(newGameViewModel) {
        newGameViewModel.created.collect { path ->
            addingGame = false
            openGame(path)
        }
    }
    LaunchedEffect(viewModel, snackbar) {
        viewModel.messages.collect { message ->
            // A newer line takes the place of the one showing (hides in a row), never waits behind it.
            snackbar.currentSnackbarData?.dismiss()
            launch {
                val undo = message.undo
                val result = snackbar.showSnackbar(
                    message = message.text,
                    actionLabel = if (undo != null) "Undo" else null,
                    duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short
                )
                if (result == SnackbarResult.ActionPerformed && undo != null) viewModel.undo(undo)
            }
        }
    }

    val actions = remember(viewModel, newGameViewModel, onOpenGame, onOpenPsn, onOpenXbox, onOpenSteam, onOpenMap, onOpenNote) {
        GamesActions(
            onOpenGame = onOpenGame,
            onOpenMap = onOpenMap,
            onOpenPsn = onOpenPsn,
            onOpenXbox = onOpenXbox,
            onOpenSteam = onOpenSteam,
            onStart = { picking = true },
            onStop = viewModel::stop,
            onKeepPlaying = viewModel::keepPlaying,
            onLink = { linking = it },
            onLinkTo = viewModel::link,
            onCreatePage = viewModel::createPage,
            onHide = viewModel::hide,
            onUnhide = viewModel::unhide,
            onLinkOrphan = { relinking = it },
            onToggleFavorite = viewModel::toggleFavorite,
            onOpenNote = onOpenNote,
            onNewGame = {
                newGameViewModel.clearRefusal()
                addingGame = true
            }
        )
    }

    Scaffold(
        topBar = {
            CortexTopAppBar(
                title = "Games",
                icon = Icons.Rounded.SportsEsports,
                navigationIcon = {
                    if (onBack != null) {
                        CortexIconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    // 13.7 (NG): a writing device only; the first page too (A15: it goes to Games/).
                    if (!state.readOnly) {
                        CortexIconButton(onClick = actions.onNewGame) {
                            Icon(Icons.Rounded.Add, contentDescription = "New game")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.padding(bottom = NavBarClearance)) }
    ) { padding ->
        GamesContent(state, actions, Modifier.padding(padding))
    }

    // The pickers show each game with its picture (13.4, P1).
    val arts = remember(state.rows) { state.rows.associate { it.page.path to it.art } }
    // 13.5 (FV8, FV9): their hearts and their order follow a star not read back yet.
    val pickerPages = remember(state.pages, state.pendingFavorites) {
        state.pages.map { page -> state.pendingFavorites[page.path]?.let { page.copy(favorite = it) } ?: page }
    }
    if (picking) {
        GameChooserDialog(
            pages = pickerPages,
            arts = arts,
            lastPlayed = state.lastPlayedPath,
            offerEarlier = true,
            onPick = { page, minutesAgo ->
                picking = false
                viewModel.start(page, minutesAgo)
            },
            onDismiss = { picking = false }
        )
    }
    linking?.let { title ->
        GameChooserDialog(
            pages = pickerPages,
            arts = arts,
            title = "Link \"${title.name}\" to",
            lastPlayed = state.lastPlayedPath,
            onPick = { page, _ ->
                linking = null
                viewModel.link(title, page)
            },
            onDismiss = { linking = null }
        )
    }
    relinking?.let { orphan ->
        GameChooserDialog(
            pages = pickerPages,
            arts = arts,
            title = "Link the sessions of \"${orphan.name}\" to",
            lastPlayed = state.lastPlayedPath,
            onPick = { page, _ ->
                relinking = null
                viewModel.linkOrphan(orphan, page)
            },
            onDismiss = { relinking = null }
        )
    }
    if (addingGame && !state.readOnly) {
        val newGame by newGameViewModel.state.collectAsStateWithLifecycle()
        NewGameDialog(
            state = newGame,
            onCreate = newGameViewModel::create,
            onTitleChange = newGameViewModel::clearRefusal,
            onOpenPage = { path ->
                addingGame = false
                onOpenGame(path)
            },
            onOpenNote = { path ->
                addingGame = false
                onOpenNote(path)
            },
            onDismiss = { addingGame = false }
        )
    }
    if (state.askAccess) {
        GameNightDialog(
            personalLabel = state.personalLabel,
            onGrant = {
                viewModel.dismissAccess()
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            onDismiss = viewModel::dismissAccess
        )
    }
}

/** What the tab's content does on a tap: [GamesContent] holds no state of its own beyond its folds, so a device test draws it. */
internal class GamesActions(
    val onOpenGame: (String) -> Unit = {},
    val onOpenMap: (String) -> Unit = {},
    val onOpenPsn: () -> Unit = {},
    val onOpenXbox: () -> Unit = {},
    val onOpenSteam: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onKeepPlaying: () -> Unit = {},
    /** "Link to a page": the page picker opens. */
    val onLink: (UnlinkedTitle) -> Unit = {},
    /** "Link to <page>", one tap to the page the title looks like (13.4). */
    val onLinkTo: (UnlinkedTitle, GamePage) -> Unit = { _, _ -> },
    val onCreatePage: (UnlinkedTitle) -> Unit = {},
    val onHide: (UnlinkedTitle) -> Unit = {},
    val onUnhide: (UnlinkedTitle) -> Unit = {},
    /** A page that's gone: the page picker opens for its typed sessions. */
    val onLinkOrphan: (OrphanedPage) -> Unit = {},
    /** A long-press on a cover or a tile (13.5, FV3): the game starred, or unstarred when it is one. */
    val onToggleFavorite: (GamePage) -> Unit = {},
    /** A vault note opened in the reader (13.6, GV1: the running game's pinned build). */
    val onOpenNote: (String) -> Unit = {},
    /** New game's dialog opens (13.7, NG; the empty tab's button too, A15). */
    val onNewGame: () -> Unit = {}
)

/** The tab's lazy keys and test tags (13.4): each item's key is unique across the grid, and the device test scrolls to one. */
internal object GamesTags {
    const val GRID = "games-grid"
    const val NOW = "now"
    const val CAROUSEL = "carousel"
    const val ORPHANS = "orphans"

    /** 13.5: the Favorites heading (no GameGroup is named so), its carousel and the hint shown before the first one. */
    const val FAVORITES = "h:FAVORITES"
    const val FAVORITES_CAROUSEL = "carousel:favorites"
    const val FAVORITES_HINT = "favorites-hint"

    /** 13.5 (FV10): the Backlog's key in the tab's saved folds (never a grid key), and the "Fold the backlog" row after its last cover. */
    const val BACKLOG_FOLD = "fold:backlog"
    const val BACKLOG_END = "backlog-end"

    /** A Favorites tile's test tag (13.5): the carousel is one grid item, so a game drawn there never shares a page cell's key. */
    fun favorite(path: String): String = "fav:$path"

    fun heading(group: GameGroup): String = "h:${group.name}"

    fun page(path: String): String = "page:$path"

    fun fold(console: GameConsole): String = "fold:${console.name}"

    fun hiddenFold(console: GameConsole): String = "hidden:${console.name}"

    fun unlinked(title: UnlinkedTitle): String = "u:${title.console.name}:${title.titleId}"

    fun hiddenRow(title: UnlinkedTitle): String = "hid:${title.console.name}:${title.titleId}"

    fun orphan(orphan: OrphanedPage): String = "o:${orphan.oldPath}"
}

/**
 * The tab's content (13.4, P2): one lazy grid of covers, about 3 a row on a phone and 6 to 7 from
 * 840 dp, built only as it scrolls into view (the review's ui #7). Full-line items, in order: the
 * read-only notice, the game being played as a wide card (or Start a session), the console lines and
 * links.json's notice, the loading or empty state, each group under its count in the owner's order
 * (13.5, FV2): Playing (a carousel), Next, Favorites (a carousel), the Backlog (folded at each fresh
 * start, FV10) and Done, then the console folds (rows leaving at once on Hide), the Hidden folds and
 * the typed sessions of a page that's gone. A long-press on a cover or a tile stars it (13.5, FV3),
 * never on a read-only device. The margins scroll with the grid; the floating bar still hides on
 * scroll (MainScreen's nested scroll).
 */
@Composable
internal fun GamesContent(state: GamesUiState, actions: GamesActions, modifier: Modifier = Modifier) {
    // The folds open while the app runs (rotations, tab switches, a game's page), never in DataStore:
    // the console folds and, since 13.5, the Backlog (GamesTags.BACKLOG_FOLD), all closed at a fresh start.
    var open by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val toggle: (String) -> Unit = { key -> open = if (key in open) open - key else open + key }
    val gridState = rememberLazyGridState()
    // A read-only device stars nothing (default 4): no long-press, no TalkBack action, no hint.
    val toggleFavorite: ((GamePage) -> Unit)? = if (state.readOnly) null else actions.onToggleFavorite
    // FV11: folded from the row after its last cover, the grid goes back to the Backlog's heading when
    // that heading has scrolled off above. Its cells leave in the same frame, and the grid would
    // otherwise keep their index (past Done). A heading still on screen stays where it is.
    val foldBacklogFromEnd: (Int) -> Unit = { cells ->
        val end = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == GamesTags.BACKLOG_END }?.index
        val heading = end?.minus(cells + 1)
        if (heading != null && heading >= 0 && gridState.firstVisibleItemIndex > heading) gridState.requestScrollToItem(heading)
        toggle(GamesTags.BACKLOG_FOLD)
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // A readable column on a wide window: centred at ContentMaxWidth, its margins inside the grid.
        val side = max(16.dp, (maxWidth - ContentMaxWidth) / 2 + 16.dp)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(GamePictureSizes.CellMin),
            state = gridState,
            contentPadding = PaddingValues(start = side, top = 16.dp, end = side, bottom = NavBarClearance),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            // The rows of a fold are one segmented list, 2 dp apart; every other block (and each row
            // of cells) keeps BLOCK_PAD below it, so blocks stand 16 dp apart as before.
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
            modifier = Modifier.fillMaxSize().testTag(GamesTags.GRID)
        ) {
            if (state.readOnly) {
                item(key = "read-only", span = FULL_LINE) { ReadOnlyNotice(Modifier.padding(bottom = BLOCK_PAD)) }
            }

            val running = state.running
            if (running != null) {
                item(key = GamesTags.NOW, span = FULL_LINE) {
                    Box(Modifier.padding(bottom = BLOCK_PAD)) { NowPlayingCard(state, running, actions) }
                }
            } else if (!state.readOnly && state.pages.isNotEmpty()) {
                item(key = "start", span = FULL_LINE) {
                    Box(Modifier.padding(bottom = BLOCK_PAD)) {
                        Button(onClick = actions.onStart, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text("Start a session", modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }

            // The console lines and links.json's notice, one block.
            if (state.psn.configured || state.xbox.configured || state.steam != null || state.linksUnreadable) {
                item(key = "lines", span = FULL_LINE) {
                    Column(Modifier.padding(bottom = BLOCK_PAD), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.psn.configured) PsnLineRow(state.psn, state.today, actions.onOpenPsn)
                        if (state.xbox.configured) XboxLineRow(state.xbox, state.today, actions.onOpenXbox)
                        state.steam?.let { SteamLineRow(it, state.today, actions.onOpenSteam) }
                        if (state.linksUnreadable) LinksNotice()
                    }
                }
            }

            if (state.loading) {
                item(key = "loading", span = FULL_LINE) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                }
            } else if (state.pages.isEmpty()) {
                item(key = "empty", span = FULL_LINE) {
                    Column(Modifier.padding(bottom = BLOCK_PAD), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EmptyHint("No game pages yet. A note with game_template in its frontmatter shows here.")
                        // The owner's A15: the first page from the phone too.
                        if (!state.readOnly) {
                            FilledTonalButton(onClick = actions.onNewGame, shapes = ButtonDefaults.shapes()) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("New game")
                            }
                        }
                    }
                }
            }

            GameGroup.entries.forEach { group ->
                // 13.5 (FV2): the favorites sit between Next and the Backlog, exactly "above the backlog".
                if (group == GameGroup.BACKLOG) {
                    if (state.favorites.isNotEmpty()) {
                        item(key = GamesTags.FAVORITES, span = FULL_LINE) {
                            GroupHeading(
                                "Favorites · ${state.favorites.size}",
                                icon = Icons.Rounded.Favorite,
                                modifier = Modifier.animateItem().testTag(GamesTags.FAVORITES)
                            )
                        }
                        item(key = GamesTags.FAVORITES_CAROUSEL, span = FULL_LINE) {
                            // FV5: Playing's big tiles; no heart inside (FV8: the heading says it).
                            Box(Modifier.animateItem().padding(bottom = BLOCK_PAD)) {
                                GamesCarousel(
                                    rows = state.favorites,
                                    today = state.today,
                                    onOpen = actions.onOpenGame,
                                    isFavorite = state::isFavorite,
                                    badges = false,
                                    onToggleFavorite = toggleFavorite,
                                    tileTag = GamesTags::favorite
                                )
                            }
                        }
                    } else if (!state.readOnly && !state.loading && state.pages.isNotEmpty() && !state.anyFavorite) {
                        // Default 3: where they will go, until the first one (writing devices only).
                        item(key = GamesTags.FAVORITES_HINT, span = FULL_LINE) {
                            EmptyHint(FAVORITES_HINT_TEXT, modifier = Modifier.animateItem().padding(bottom = BLOCK_PAD).testTag(GamesTags.FAVORITES_HINT))
                        }
                    }
                }
                val rows = state.groups[group].orEmpty()
                if (rows.isEmpty()) return@forEach
                when (group) {
                    GameGroup.PLAYING -> {
                        item(key = GamesTags.heading(group), span = FULL_LINE) {
                            GroupHeading("${group.label} · ${rows.size}", modifier = Modifier.animateItem().testTag(GamesTags.heading(group)))
                        }
                        // 13.2: the games being played as an expressive carousel; 13.4: of their covers.
                        item(key = GamesTags.CAROUSEL, span = FULL_LINE) {
                            Box(Modifier.animateItem().padding(bottom = BLOCK_PAD)) {
                                GamesCarousel(
                                    rows = rows,
                                    today = state.today,
                                    onOpen = actions.onOpenGame,
                                    isFavorite = state::isFavorite,
                                    badges = true,
                                    onToggleFavorite = toggleFavorite
                                )
                            }
                        }
                    }
                    GameGroup.BACKLOG -> {
                        // FV10–FV12: folded at each fresh start; open, its cells in their order (paused
                        // first, then A to Z; default 1), then a row that folds it back. The count is the
                        // games left once the favorites are out (FV1).
                        val backlogOpen = GamesTags.BACKLOG_FOLD in open
                        item(key = GamesTags.heading(group), span = FULL_LINE) {
                            FoldingGroupHeading(
                                text = "${group.label} · ${rows.size}",
                                open = backlogOpen,
                                onToggle = { toggle(GamesTags.BACKLOG_FOLD) },
                                modifier = Modifier.animateItem().testTag(GamesTags.heading(group))
                            )
                        }
                        if (backlogOpen) {
                            gameCells(rows, state, actions, toggleFavorite)
                            item(key = GamesTags.BACKLOG_END, span = FULL_LINE) {
                                Box(Modifier.animateItem().fillMaxWidth().padding(bottom = BLOCK_PAD), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = { foldBacklogFromEnd(rows.size) }, shapes = ButtonDefaults.shapes()) {
                                        Icon(Icons.Rounded.ExpandLess, contentDescription = null)
                                        Text(FOLD_BACKLOG, modifier = Modifier.padding(start = 6.dp))
                                    }
                                }
                            }
                        }
                    }
                    // Next, and Done always open (default 2).
                    else -> {
                        item(key = GamesTags.heading(group), span = FULL_LINE) {
                            GroupHeading("${group.label} · ${rows.size}", modifier = Modifier.animateItem().testTag(GamesTags.heading(group)))
                        }
                        gameCells(rows, state, actions, toggleFavorite)
                    }
                }
            }

            // links.json unreadable (13.4): every title would look unclaimed, so the folds wait for the file.
            if (!state.linksUnreadable) {
                // One fold per console (13.3): a title linked to a deleted page comes back here too.
                GameConsole.entries.forEach { console ->
                    val titles = state.unlinked.filter { it.console == console && it.foldKey !in state.pendingHidden }
                    if (titles.isEmpty()) return@forEach
                    val fold = GamesTags.fold(console)
                    item(key = fold, span = FULL_LINE) {
                        FoldHeader(
                            text = "On ${console.label}, not in your library (${titles.size})",
                            open = fold in open,
                            onToggle = { toggle(fold) },
                            modifier = Modifier.testTag(fold)
                        )
                    }
                    if (fold in open) {
                        itemsIndexed(titles, key = { _, title -> GamesTags.unlinked(title) }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, title ->
                            UnlinkedRow(
                                title = title,
                                shape = segmentShape(index, titles.size),
                                today = state.today,
                                readOnly = state.readOnly,
                                actions = actions,
                                modifier = Modifier.animateItem().segmentEnd(index, titles.size).testTag(GamesTags.unlinked(title))
                            )
                        }
                    }
                }
                // 13.4: what Hide took out of a fold, with Unhide (nothing else in the app brings one back).
                GameConsole.entries.forEach { console ->
                    val titles = state.hidden.filter { it.console == console }
                    if (titles.isEmpty()) return@forEach
                    val fold = GamesTags.hiddenFold(console)
                    item(key = fold, span = FULL_LINE) {
                        FoldHeader(
                            text = "Hidden on ${console.label} (${titles.size})",
                            open = fold in open,
                            onToggle = { toggle(fold) },
                            modifier = Modifier.testTag(fold)
                        )
                    }
                    if (fold in open) {
                        itemsIndexed(titles, key = { _, title -> GamesTags.hiddenRow(title) }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, title ->
                            HiddenRow(
                                title = title,
                                shape = segmentShape(index, titles.size),
                                today = state.today,
                                readOnly = state.readOnly,
                                onUnhide = { actions.onUnhide(title) },
                                modifier = Modifier.animateItem().segmentEnd(index, titles.size)
                            )
                        }
                    }
                }
            }

            // 13.4: typed sessions of a page renamed or deleted on the desktop, linked to another page from here.
            if (state.orphans.isNotEmpty()) {
                item(key = GamesTags.ORPHANS, span = FULL_LINE) {
                    FoldHeader(
                        text = "Typed sessions of a page that's gone (${state.orphans.size})",
                        open = GamesTags.ORPHANS in open,
                        onToggle = { toggle(GamesTags.ORPHANS) },
                        modifier = Modifier.testTag(GamesTags.ORPHANS)
                    )
                }
                if (GamesTags.ORPHANS in open) {
                    itemsIndexed(state.orphans, key = { _, orphan -> GamesTags.orphan(orphan) }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, orphan ->
                        OrphanRow(
                            orphan = orphan,
                            shape = segmentShape(index, state.orphans.size),
                            today = state.today,
                            readOnly = state.readOnly,
                            onLink = { actions.onLinkOrphan(orphan) },
                            modifier = Modifier.animateItem().segmentEnd(index, state.orphans.size)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The game being played (13.4, P2): its square cover cropped wide, the title and start on a tonal
 * pill over it with Stop (a writing device), then "Still playing?" and Keep playing while asked.
 */
@Composable
private fun NowPlayingCard(state: GamesUiState, running: RunningGame, actions: GamesActions) {
    val title = state.runningTitle ?: "A game"
    val art = state.runningArt ?: GameArtRules.initialsOnly(title)
    val tone = toneFor(art.key)
    val asked = state.runningCheck?.takeIf { it.sessionStart == running.startMillis }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Box(Modifier.fillMaxWidth().height(GamePictureSizes.NowPlaying)) {
            // The card's shape clips the picture: none of its own (P6: its tone under it, no tint).
            GamePicture(art, Modifier.fillMaxSize(), shape = null, sizeHint = GamePictures.HERO_SIZE_HINT)
            Row(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Surface(shape = CircleShape, color = tone.container, contentColor = tone.content) {
                        Text(
                            "$title · since ${clock(running.startMillis)}",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
                if (!state.readOnly) {
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = actions.onStop, shapes = ButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Text("Stop", modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        // 13.6 (GV1): the build pinned on the game's page, one tap from the reader (it only reads).
        state.runningBuild?.let { build ->
            TextButton(
                onClick = { actions.onOpenNote(build.path) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                Icon(Icons.Rounded.PushPin, contentDescription = null)
                Text("Build: ${build.label}", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
        }
        // "Still playing?" (13.1): unanswered, the session ends at the time it was asked.
        val askedAt = asked?.askedAt
        if (asked != null && askedAt != null && !state.readOnly) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Still playing? No answer by ${clock(askedAt + GameSessionGuard.ANSWER_MS)}: the session ends at ${clock(asked.nextAskAt)}.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(onClick = actions.onKeepPlaying, shapes = ButtonDefaults.shapes()) { Text("Keep playing") }
            }
        }
    }
}

/**
 * A group's heading with its count (13.4), 8 dp above what it heads; [icon] (13.5: the Favorites'
 * filled heart, FV6) before it, in the primary colour.
 */
@Composable
private fun GroupHeading(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 6.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleLargeEmphasized)
    }
}

/**
 * The Backlog's heading (13.5, FV10/FV11): the groups' big heading with a chevron, at least 48 dp
 * tall; a tap folds or unfolds it, TalkBack reading the heading, its state and what a tap does.
 * Folded, a block's space below it; open, its cells right under it. Only the Backlog folds (default 2).
 */
@Composable
private fun FoldingGroupHeading(text: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(bottom = if (open) 6.dp else BLOCK_PAD)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = if (open) FOLD_BACKLOG else "Unfold the backlog", onClick = onToggle)
            .semantics {
                heading()
                stateDescription = if (open) "Open" else "Folded"
            }
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
    }
}

/** A group's covers (Next, Backlog, Done), each with its heart when starred and, on a writing device, its long-press. */
private fun LazyGridScope.gameCells(
    rows: List<GameRow>,
    state: GamesUiState,
    actions: GamesActions,
    toggleFavorite: ((GamePage) -> Unit)?
) {
    items(rows, key = { GamesTags.page(it.page.path) }, contentType = { CELL }) { row ->
        GameCell(
            row = row,
            favorite = state.isFavorite(row.page),
            onOpen = { actions.onOpenGame(row.page.path) },
            onOpenMap = { actions.onOpenMap(row.page.path) },
            onToggleFavorite = toggleFavorite?.let { toggle -> { toggle(row.page) } },
            modifier = Modifier.animateItem()
        )
    }
}

/**
 * One game of Next, Backlog or Done (13.4, P2): its square cover in the game's own shape, the title
 * under it, "Paused" or "100%" when so; the cell reads as one and opens the page. A map button sits
 * at the picture's top end when the page has maps, named with the game. 13.5: a starred game's heart
 * at the picture's top start (FV8); [onToggleFavorite] (null on a read-only device) on a long-press,
 * and as TalkBack's action (default 7).
 */
@Composable
private fun GameCell(
    row: GameRow,
    favorite: Boolean,
    onOpen: () -> Unit,
    onOpenMap: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val caption = when (row.page.state) {
        GameState.PAUSED -> "Paused"
        GameState.HUNDRED -> "100%"
        else -> null
    }
    Column(
        modifier = modifier
            // The space to the next row of cells, outside the tap target.
            .padding(bottom = BLOCK_PAD)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            // The long-press's haptic is combinedClickable's own; TalkBack's way is the custom action.
            .combinedClickable(role = Role.Button, onClick = onOpen, onLongClick = onToggleFavorite)
            .favoriteAction(favorite, onToggleFavorite)
            .padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            // The cell reads as its title: the initials would merge into it ("LB, Lantern Bay").
            GamePicture(row.art, Modifier.fillMaxSize().clearAndSetSemantics {}, contentDescription = null)
            if (favorite) FavoriteBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
            if (row.page.maps.isNotEmpty()) {
                FilledTonalIconButton(
                    onClick = onOpenMap,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = "Open the map of ${row.page.title}")
                }
            }
        }
        Text(
            row.page.title,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        if (caption != null) {
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A carousel of big tiles (13.2, Material 3 Expressive: the games being played; 13.5, FV5: the
 * favorites too). 13.4: each tile the game's cover over its tone, the title and facts on a tonal
 * pill in that tone, fading as the tile narrows so nothing is cut mid-word. 13.5: with [badges], a
 * starred game's heart at the tile's top start (Playing; never in Favorites, whose heading says it:
 * FV8); [onToggleFavorite] (null on a read-only device) on a long-press and as TalkBack's action
 * (default 7). [tileTag]: each tile's test tag, by page path.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GamesCarousel(
    rows: List<GameRow>,
    today: LocalDate,
    onOpen: (String) -> Unit,
    isFavorite: (GamePage) -> Boolean,
    badges: Boolean,
    onToggleFavorite: ((GamePage) -> Unit)?,
    tileTag: ((String) -> String)? = null
) {
    val carousel = rememberCarouselState { rows.size }
    HorizontalMultiBrowseCarousel(
        state = carousel,
        preferredItemWidth = 260.dp,
        itemSpacing = 10.dp,
        modifier = Modifier.fillMaxWidth().height(CAROUSEL_HEIGHT)
    ) { index ->
        // A list that just shrank may still be asked for its old last index once.
        val row = rows.getOrNull(index)
        if (row != null) {
            val tone = toneFor(row.art.key)
            val info = carouselItemDrawInfo
            val favorite = isFavorite(row.page)
            val toggle = onToggleFavorite?.let { toggleOf -> { toggleOf(row.page) } }
            val facts = listOfNotNull(
                row.page.template.label.takeIf { row.page.template.key.isNotEmpty() },
                row.hours?.let { hours(it) },
                row.lastPlayed?.let { "played ${dayLabel(it, today)}" }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (tileTag != null) Modifier.testTag(tileTag(row.page.path)) else Modifier)
                    .maskClip(MaterialTheme.shapes.extraLarge)
                    // The long-press's haptic is combinedClickable's own; TalkBack's way is the custom action.
                    .combinedClickable(role = Role.Button, onClick = { onOpen(row.page.path) }, onLongClick = toggle)
                    .favoriteAction(favorite, toggle)
            ) {
                GamePicture(row.art, Modifier.fillMaxSize().clearAndSetSemantics {}, shape = null, contentDescription = null)
                if (badges && favorite) {
                    FavoriteBadge(Modifier.align(Alignment.TopStart).padding(8.dp).fadesAsTileNarrows(info), size = 28.dp)
                }
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = tone.container,
                    contentColor = tone.content,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                        .fadesAsTileNarrows(info)
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(
                            row.page.title,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (facts.isNotEmpty()) {
                            // Two lines at most, each fact in one piece: "played 11 Jun 2025" goes down whole.
                            Text(
                                facts.joinToString(" · ") { it.replace(' ', '\u00A0') },
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The PSN line (13.4: its day, "syncing…", a read-only wording; red only while connected and failed). A tap opens its settings. */
@Composable
private fun PsnLineRow(psn: PsnLine, today: LocalDate, onOpenPsn: () -> Unit) =
    ConsoleLineRow(GamesLines.psn(psn, today), GamesLines.failed(psn), onOpenPsn)

/** The Xbox line (13.3), in PSN's style: hidden in a build without the Xbox app; a tap opens its settings. */
@Composable
private fun XboxLineRow(xbox: XboxLine, today: LocalDate, onOpenXbox: () -> Unit) =
    ConsoleLineRow(GamesLines.xbox(xbox, today), GamesLines.failed(xbox), onOpenXbox)

/** The Steam line (15.1), in the consoles' style; a tap opens its settings. */
@Composable
private fun SteamLineRow(steam: SteamLine, today: LocalDate, onOpenSteam: () -> Unit) =
    ConsoleLineRow(GamesLines.steam(steam, today), GamesLines.failed(steam), onOpenSteam)

/** A console's line, at least 48 dp tall (13.4: a tap target, the audit's small targets). */
@Composable
private fun ConsoleLineRow(text: String, failed: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** links.json can't be read (13.4): the folds wait, and Link, Hide and Create a page with them. */
@Composable
private fun LinksNotice() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
        Text(GamesLines.LINKS_UNREADABLE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

/**
 * A fold's header, at least 48 dp tall: its title and count, a chevron; a tap opens or closes it.
 * Closed, a block's space below it; open, its rows right under it.
 */
@Composable
private fun FoldHeader(text: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(bottom = if (open) 2.dp else BLOCK_PAD)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (open) "Fold" else "Unfold")
    }
}

/**
 * A console title no page claims (13.4: a segmented row with its picture). One that looks like a page
 * offers "Link to <page>" in one tap, "Create a page" and Hide; the others "Link to a page" and Hide.
 * A read-only device shows the titles without a button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnlinkedRow(
    title: UnlinkedTitle,
    shape: Shape,
    today: LocalDate,
    readOnly: Boolean,
    actions: GamesActions,
    modifier: Modifier = Modifier
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TitleLine(title.art, title.name, facts(title, today))
            val lookalike = title.looksLike
            if (lookalike != null) {
                Text("Looks like ${lookalike.title}?", style = MaterialTheme.typography.bodyMedium)
            }
            if (!readOnly) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (lookalike != null) {
                        FilledTonalButton(onClick = { actions.onLinkTo(title, lookalike) }, shapes = ButtonDefaults.shapes()) {
                            Text("Link to ${lookalike.title}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(onClick = { actions.onCreatePage(title) }, shapes = ButtonDefaults.shapes()) { Text("Create a page") }
                    } else {
                        // A game never opened (15.1): no sync makes its page, the owner may.
                        if (title.neverPlayed) {
                            OutlinedButton(onClick = { actions.onCreatePage(title) }, shapes = ButtonDefaults.shapes()) { Text("Create a page") }
                        }
                        OutlinedButton(onClick = { actions.onLink(title) }, shapes = ButtonDefaults.shapes()) { Text("Link to a page") }
                    }
                    TextButton(onClick = { actions.onHide(title) }, shapes = ButtonDefaults.shapes()) { Text("Hide") }
                }
            }
        }
    }
}

/** A title the owner hid (13.4), with Unhide on a writing device. */
@Composable
private fun HiddenRow(
    title: UnlinkedTitle,
    shape: Shape,
    today: LocalDate,
    readOnly: Boolean,
    onUnhide: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TitleLine(title.art, title.name, facts(title, today)) }
            if (!readOnly) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onUnhide, shapes = ButtonDefaults.shapes()) { Text("Unhide") }
            }
        }
    }
}

/** Typed sessions of a page that's gone (13.4): their old name, hours and count, with "Link to a page" on a writing device. */
@Composable
private fun OrphanRow(
    orphan: OrphanedPage,
    shape: Shape,
    today: LocalDate,
    readOnly: Boolean,
    onLink: () -> Unit,
    modifier: Modifier = Modifier
) {
    val facts = listOfNotNull(
        hours(orphan.minutes / 60.0),
        if (orphan.sessions == 1) "1 session" else "${orphan.sessions} sessions",
        orphan.lastDate?.let { "played ${dayLabel(it, today)}" }
    ).joinToString(" · ")
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TitleLine(GameArtRules.initialsOnly(orphan.name), orphan.name, facts)
            if (!readOnly) {
                OutlinedButton(onClick = onLink, shapes = ButtonDefaults.shapes()) { Text("Link to a page") }
            }
        }
    }
}

/** A fold row's head: the 40 dp picture (13.4, P1), the name, and its facts under it. */
@Composable
private fun TitleLine(art: GameArt, name: String, facts: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GamePicture(art, Modifier.size(GamePictureSizes.Row), contentDescription = null)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!facts.isNullOrEmpty()) {
                Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "4.5 h · played yesterday": the hours only when the console says (an Xbox title may not report its minutes). */
private fun facts(title: UnlinkedTitle, today: LocalDate): String? =
    if (title.neverPlayed) {
        "never opened"
    } else {
        listOfNotNull(title.hours?.let { hours(it) }, title.lastPlayed?.let { "played ${dayLabel(it, today)}" }).joinToString(" · ").ifEmpty { null }
    }

/** A grid item across the whole line: everything but the cells. */
private val FULL_LINE: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** The grid's own spacing: two rows of a fold, one segmented list. */
private val ROW_GAP = 2.dp

/** Below every other block and each row of cells: with [ROW_GAP], blocks stand 16 dp apart. */
private val BLOCK_PAD = 14.dp

/** The last row of a fold keeps a block's space below it; the others sit [ROW_GAP] apart. */
private fun Modifier.segmentEnd(index: Int, count: Int): Modifier = if (index == count - 1) padding(bottom = BLOCK_PAD) else this

/** The cells' content type: the grid reuses one cell's composition for another. */
private const val CELL = "cell"

private val CAROUSEL_HEIGHT = 230.dp

/** What a long-press does to a game (13.5, FV6): TalkBack's action, and the game page's heart. */
internal fun favoriteActionLabel(favorite: Boolean): String = if (favorite) "Remove from favorites" else "Add to favorites"

/**
 * TalkBack's way to star (13.5, default 7): the long-press as a named custom action. The only one
 * a target carries: its long-click keeps no label of its own, so the action isn't listed twice.
 * Nothing when [toggle] is null (a read-only device).
 */
private fun Modifier.favoriteAction(favorite: Boolean, toggle: (() -> Unit)?): Modifier =
    if (toggle == null) {
        this
    } else {
        semantics {
            customActions = listOf(
                CustomAccessibilityAction(favoriteActionLabel(favorite)) {
                    toggle()
                    true
                }
            )
        }
    }

/** A tile's pill and heart fade as the tile narrows (read at draw time, never in composition). */
@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.fadesAsTileNarrows(info: CarouselItemDrawInfo): Modifier = graphicsLayer {
    val span = (info.maxSize - info.minSize).coerceAtLeast(1f)
    alpha = ((info.size - info.minSize) / span).coerceIn(0f, 1f)
}

/** The row after the open Backlog's last cover, and what its heading's tap does while open (FV11). */
private const val FOLD_BACKLOG = "Fold the backlog"

/** Where the favorites will go, before the first one (13.5, default 3). */
internal const val FAVORITES_HINT_TEXT = "Long-press a game in the backlog to add it to your favorites: they show here."

internal fun hours(value: Double): String = when {
    value < 1.0 -> "${(value * 60).toInt()} min"
    value < 10.0 -> String.format(Locale.ENGLISH, "%.1f h", value)
    else -> "${value.toInt()} h"
}

internal fun clock(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
