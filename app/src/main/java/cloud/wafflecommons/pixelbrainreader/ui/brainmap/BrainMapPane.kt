@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.brainmap

import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ScatterPlot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ClusterNames
import cloud.wafflecommons.pixelbrainreader.data.brainmap.GroupLabel
import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapSearch
import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapTransform
import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapViewport
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ShownMap
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.vault.NoteLocation
import cloud.wafflecommons.pixelbrainreader.ui.brainmap.BrainMapState.Phase
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveBadge
import cloud.wafflecommons.pixelbrainreader.ui.main.ExpressiveNavBarClearance
import cloud.wafflecommons.pixelbrainreader.ui.theme.LocalNavRail
import kotlin.math.max
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The brain map (15.0's BM, the owner's answers): every indexed note placed by meaning, its groups
 * named, in the notes tab's list pane. Tap a note to open it, touch and hold for lines to its five
 * closest notes, pinch to zoom; the search finds a note by its title, the chips show or hide a top
 * folder, and the notes changed this week stand out.
 */
@Composable
fun BrainMapPane(
    onOpenNote: (String) -> Unit,
    onShowList: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BrainMapViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Each opening, and each return to the app while the map shows: the index may have changed meanwhile.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val view = viewModel.view
    val shown = state.shown
    val query = viewModel.query
    val matches = remember(query, shown) { if (shown == null) emptyList() else MapSearch.find(query, shown.folded) }
    // Held by its path: a new drawing, a chip, or the week's notes read again leave it held.
    val held = shown?.let { s -> view.heldPath?.let(s::indexOf) }?.takeIf { it >= 0 }
    // The card's height over the map (its margin and the bar's room included), 0 without one: framing keeps above it.
    var cardHeight by remember { mutableIntStateOf(0) }
    // Beside the rail nothing floats over the map; elsewhere the floating bar does (the system's own
    // bar is already left out of the pane), and the card and every framing keep above it.
    val barRoom = if (LocalNavRail.current) 0.dp else ExpressiveNavBarClearance
    val searching = query.isNotBlank()
    val searchKey = query.trim()
    val currentShown by rememberUpdatedState(shown)
    val currentMatches by rememberUpdatedState(matches)
    // A new drawing or new words (MapReframe says what moves). Keyed on the drawing and the words,
    // never on what the mode or the chips leave (they number the notes anew), and only on a change,
    // so an opening that finds the map as it was moves nothing.
    LaunchedEffect(shown?.drawing, searchKey) {
        val s = currentShown ?: return@LaunchedEffect
        if (s.drawing == view.framedDrawing && searchKey == view.framedQuery) return@LaunchedEffect
        val found = currentMatches
        val reframe = MapReframe.on(
            firstDrawing = view.framedDrawing == null,
            wordsChanged = searchKey != view.framedQuery,
            showsWhole = view.showsWhole,
            searching = searchKey.isNotEmpty(),
            found = found.isNotEmpty()
        )
        view.framedDrawing = s.drawing
        view.framedQuery = searchKey
        when (reframe) {
            MapReframe.KEEP -> Unit
            MapReframe.WHOLE -> view.frame = view.frame.next(null)
            MapReframe.MATCHES -> view.frame = view.frame.next(found.map { s.paths[it] }, MapViewport.MAX_ZOOM)
        }
    }
    BackHandler(enabled = held != null) { view.heldPath = null }

    Column(modifier.fillMaxSize()) {
        MapHeader(query = query, onQuery = viewModel::onQuery, onShowList = onShowList)
        if (shown != null) {
            if (searching) {
                MatchChips(shown, matches) { note ->
                    val path = shown.paths[note]
                    view.heldPath = path
                    view.frame = view.frame.next(listOf(path), FOUND_ZOOM)
                }
            }
            FolderChips(shown, onToggle = viewModel::toggleFolder)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state.phase) {
                Phase.READY -> if (shown != null) {
                    MapCanvas(
                        shown = shown,
                        matches = matches,
                        held = held,
                        view = view,
                        barRoom = barRoom,
                        onTap = { path -> if (path != null) onOpenNote(path) else view.heldPath = null },
                        onHold = { path ->
                            view.heldPath = path
                            view.frame = view.frame.next(listOf(path), keepZoom = true)
                        },
                        cardHeight = { cardHeight }
                    )
                    FilledTonalIconButton(
                        onClick = { view.frame = view.frame.next(null) },
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                    ) {
                        Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Show the whole map")
                    }
                }
                Phase.LOADING -> MapMessage("Drawing the map…", loading = true)
                Phase.NOTHING_INDEXED -> MapMessage(
                    if (ReadOnlyIndexing.indexes) {
                        "No note is indexed yet. The map draws itself from the index: Settings › Knowledge vault › Index the vault."
                    } else {
                        "This device doesn't index notes, so there is no map to draw."
                    }
                )
                Phase.NO_NOTES -> MapMessage("None of the indexed notes go on the map: daily notes and worklogs stay off it.")
                Phase.ALL_HIDDEN -> MapMessage(
                    if (state.foldersOff) "Every folder is off: turn one back on above." else "No note on the map shows in this mode."
                )
                Phase.FAILED -> MapMessage("The map couldn't be drawn.") {
                    FilledTonalButton(onClick = viewModel::refresh, shapes = ButtonDefaults.shapes()) { Text("Try again") }
                }
            }
            if (state.drawing && state.phase == Phase.READY) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            if (shown != null && held != null) {
                DisposableEffect(Unit) { onDispose { cardHeight = 0 } }
                HeldNoteCard(
                    shown = shown,
                    note = held,
                    onOpen = { onOpenNote(shown.paths[it]) },
                    onClose = { view.heldPath = null },
                    // Measured with the bar's room under it, so framing keeps the map above both.
                    modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { cardHeight = it.height }.padding(bottom = barRoom)
                )
            }
        }
    }
}

/** How far in a chip's note is shown, against the whole map's framing. */
private const val FOUND_ZOOM = 4f

/**
 * Where the map moves: the notes at [notes] (null = every note shown), zoomed in at most [zoom] times
 * the whole map; with [keepZoom], only as far as needed to show the first of them. While a note's
 * card shows, the map above the card. Paths, not numbers: a chip or a mode change numbers the notes
 * shown anew. [tick] makes each request new.
 */
@Immutable
data class MapFrame(val notes: List<String>? = null, val zoom: Float = 1f, val tick: Int = 0, val keepZoom: Boolean = false) {
    fun next(notes: List<String>?, zoom: Float = 1f, keepZoom: Boolean = false): MapFrame = MapFrame(notes, zoom, tick + 1, keepZoom)
}

/**
 * Where the brain map is looked at: the framing asked last and the last one carried out, the view
 * and the canvas it was made for, the drawing and the words it was last framed for, and the held
 * note by its path. The ViewModel keeps it, so opening a note (on a phone the list pane leaves the
 * screen) or turning the device brings the map back as it was left.
 */
@Stable
class MapViewState {
    var frame by mutableStateOf(MapFrame())
    var transform by mutableStateOf<MapTransform?>(null)
    var heldPath by mutableStateOf<String?>(null)

    /** The [MapFrame.tick] of the last framing that reached its end. */
    var applied = -1

    /** The canvas size [transform] was made for. */
    var size = IntSize.Zero

    /** The drawing and the words typed the map was last framed for. */
    var framedDrawing: String? = null
    var framedQuery: String? = null

    /** The view is still the whole map as last framed: no finger has moved it, no note was framed since. */
    var showsWhole = false
}

@Composable
private fun MapHeader(query: String, onQuery: (String) -> Unit, onShowList: () -> Unit) {
    val focus = LocalFocusManager.current
    val inputModes = LocalInputModeManager.current
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    // The field takes focus only when asked: a press on it, an accessibility service, a keyboard.
    // Coming back from a note on a phone-wide screen, the field was handed focus with no one asking
    // and the keyboard opened by itself (seen on the tablet in portrait, 19 December).
    var pressed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Find a note on the map") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (query.isEmpty()) null else {
                {
                    CortexIconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            modifier = Modifier
                .weight(1f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pressed = true
                        // The field takes focus as the press ends: one that ends without it asks nothing.
                        waitForUpOrCancellation(PointerEventPass.Final)
                        if (!focused) pressed = false
                    }
                }
                .focusProperties {
                    canFocus = focused || pressed ||
                        inputModes.inputMode == InputMode.Keyboard ||
                        accessibility?.isEnabled == true
                }
                .onFocusChanged {
                    focused = it.hasFocus
                    if (!it.hasFocus) pressed = false
                }
        )
        FilledTonalIconButton(onClick = onShowList, shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Show the list")
        }
    }
}

@Composable
private fun MatchChips(shown: ShownMap, matches: List<Int>, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (matches.isEmpty()) {
            Text(
                "No note on the map is called that",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            if (matches.size > MapSearch.CHIPS) {
                Text(
                    "${matches.size} found",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            matches.take(MapSearch.CHIPS).forEach { note ->
                AssistChip(
                    onClick = { onPick(note) },
                    label = { Text(shown.titles[note], maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
    }
}

@Composable
private fun FolderChips(shown: ShownMap, onToggle: (String) -> Unit) {
    // One folder alone needs no chip, unless it is off: its chip is the way back.
    if (shown.folders.size < 2 && shown.folders.all { it.shown }) return
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        shown.folders.forEach { chip ->
            FilterChip(
                selected = chip.shown,
                onClick = { onToggle(chip.folder) },
                label = { Text(chip.label) }
            )
        }
    }
}

/** The sizes the map draws with, in pixels. */
private class MapSizes(density: Density) {
    val dot = with(density) { 3.5.dp.toPx() }
    val recent = with(density) { 5.dp.toPx() }
    val match = with(density) { 6.dp.toPx() }
    val held = with(density) { 10.dp.toPx() }
    val halo = with(density) { 3.dp.toPx() }
    val ring = with(density) { 1.5.dp.toPx() }
    val line = with(density) { 2.dp.toPx() }
    val padding = with(density) { 40.dp.toPx() }
    val reach = with(density) { 24.dp.toPx() }
    val margin = with(density) { 12.dp.toPx() }
    val pillX = with(density) { 10.dp.toPx() }
    val pillY = with(density) { 4.dp.toPx() }
    val labelWidth = with(density) { 150.dp.roundToPx() }
    val corner = with(density) { 14.dp.toPx() }

    // Made once: the canvas draws every frame of a pinch or a framing.
    val ringStroke = Stroke(ring)
    val nearStroke = Stroke(ring * 1.5f)
    val heldStroke = Stroke(ring * 2)
}

/** A group's name as drawn: its folder, and its words on a second line when it has some. */
private class MapLabel(val group: GroupLabel, val title: TextLayoutResult, val words: TextLayoutResult?)

@Composable
private fun MapCanvas(
    shown: ShownMap,
    matches: List<Int>,
    held: Int?,
    view: MapViewState,
    barRoom: Dp,
    onTap: (String?) -> Unit,
    onHold: (String) -> Unit,
    cardHeight: () -> Int
) {
    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme.primary, scheme.surface, shown.groupCount) {
        MapColors.groups(scheme.primary, scheme.surface, shown.groupCount)
    }
    val density = LocalDensity.current
    val sizes = remember(density) { MapSizes(density) }
    val barPx = with(density) { barRoom.roundToPx() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val everyNote = remember(shown) { List(shown.size) { it } }
    // The whole map, above the floating bar: the zoom's bounds are measured against it.
    val whole = remember(shown, canvasSize, barPx) {
        if (canvasSize.width == 0 || canvasSize.height == 0) null
        else MapViewport.fit(shown.xy, everyNote, canvasSize.width.toFloat(), visibleHeight(canvasSize.height, barPx), sizes.padding)
    }
    val isMatch = remember(matches, shown) {
        BooleanArray(shown.size).also { marks -> for (i in matches) if (i < marks.size) marks[i] = true }
    }
    val measurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.labelMedium
    val wordsStyle = MaterialTheme.typography.labelSmall
    val labels = remember(shown, titleStyle, wordsStyle, measurer, sizes) {
        fun line(text: String, style: TextStyle) = measurer.measure(
            text,
            style,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            constraints = Constraints(maxWidth = sizes.labelWidth)
        )
        // The folder on top, the words under it: groups of one project differ by their words.
        shown.labels.sortedByDescending { it.notes }.map { label ->
            val words = label.name.substringAfter(ClusterNames.SEPARATOR, "")
            MapLabel(
                group = label,
                title = line(label.name.substringBefore(ClusterNames.SEPARATOR), titleStyle),
                words = if (words.isEmpty()) null else line(words, wordsStyle)
            )
        }
    }
    val currentShown by rememberUpdatedState(shown)
    val currentEveryNote by rememberUpdatedState(everyNote)
    val currentWhole by rememberUpdatedState(whole)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val currentHeld by rememberUpdatedState(held)
    val covering by rememberUpdatedState(cardHeight)
    val currentBar by rememberUpdatedState(barPx)

    /** The note drawn nearest the finger, within reach, as the map shows now. */
    fun noteAt(at: Offset): String? {
        val s = currentShown
        val t = view.transform ?: return null
        return MapViewport.nearest(s.xy, currentEveryNote, t, at.x, at.y, sizes.reach)?.let { s.paths[it] }
    }

    // Keyed on the request and the window, never on what is shown: a folder chip or a mode change
    // leaves the map where it is. A request already carried out (the pane coming back, the window
    // changing size) moves nothing: the view only keeps its middle where it was.
    LaunchedEffect(view.frame, canvasSize) {
        if (canvasSize.width == 0 || canvasSize.height == 0) return@LaunchedEffect
        val request = view.frame
        val start = view.transform
        if (start != null && request.tick == view.applied) {
            if (view.size != canvasSize) {
                view.transform = start.resized(
                    view.size.width.toFloat(), view.size.height.toFloat(),
                    canvasSize.width.toFloat(), canvasSize.height.toFloat()
                )
                view.size = canvasSize
                // The whole map stays the whole map: framed again for the new screen.
                if (view.showsWhole) view.frame = view.frame.next(null)
            }
            return@LaunchedEffect
        }
        val base = currentWhole ?: return@LaunchedEffect
        val s = currentShown
        val notes = request.notes?.map(s::indexOf)?.filter { it >= 0 }?.takeIf { it.isNotEmpty() }
        // While a note's card shows, the map above it: a card opened with this request is measured first.
        val covered = if (currentHeld == null) {
            currentBar
        } else {
            withTimeoutOrNull(CARD_WAIT_MS) { snapshotFlow { covering() }.first { it > 0 } } ?: currentBar
        }
        val width = canvasSize.width.toFloat()
        val height = visibleHeight(canvasSize.height, covered)
        val target = when {
            notes == null -> MapViewport.fit(s.xy, currentEveryNote, width, height, sizes.padding)
            request.keepZoom && start != null -> MapViewport.revealed(s.xy, notes.first(), start, width, height, sizes.padding)
            else -> MapViewport.fit(s.xy, notes, width, height, sizes.padding, maxScale = base.scale * request.zoom)
        }
        // Set as the framing starts: a finger that moves the map meanwhile has the last word.
        view.showsWhole = notes == null
        if (start == null) {
            view.transform = target
        } else if (target != start) {
            animate(0f, 1f, animationSpec = tween(FRAME_MS, easing = FastOutSlowInEasing)) { t, _ ->
                view.transform = MapTransform(
                    start.scale + (target.scale - start.scale) * t,
                    start.offsetX + (target.offsetX - start.offsetX) * t,
                    start.offsetY + (target.offsetY - start.offsetY) * t
                )
            }
        }
        // Only once carried out: a framing cut short (the window resized mid-way) runs again.
        view.applied = request.tick
        view.size = canvasSize
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { canvasSize = it }
            // Started once: a new drawing or a chip changes what they read, never a gesture under way.
            .pointerInput(sizes) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val t = view.transform ?: return@detectTransformGestures
                    val base = currentWhole ?: return@detectTransformGestures
                    view.showsWhole = false
                    view.transform = t.zoomedAt(
                        zoom, centroid.x, centroid.y,
                        base.scale * MapViewport.MIN_ZOOM, base.scale * MapViewport.MAX_ZOOM
                    ).panned(pan.x, pan.y)
                }
            }
            .pointerInput(sizes) {
                detectTapGestures(
                    onTap = { at -> tap(noteAt(at)) },
                    onLongPress = { at -> noteAt(at)?.let(hold) }
                )
            }
            .semantics {
                contentDescription = "Brain map: ${count(shown.size, "note")} in ${count(shown.labels.size, "group")}"
                customActions = listOf(
                    CustomAccessibilityAction("Show the whole map") {
                        view.frame = view.frame.next(null)
                        true
                    }
                ) + shown.labels.map { label ->
                    CustomAccessibilityAction("Show ${label.name}") {
                        view.frame = view.frame.next(shown.paths.filterIndexed { i, _ -> shown.groups[i] == label.group }, MapViewport.MAX_ZOOM)
                        true
                    }
                }
            }
    ) {
        val t = view.transform ?: return@Canvas
        val searching = matches.isNotEmpty()
        val heldNote = held?.takeIf { it < shown.size }
        fun at(i: Int) = Offset(t.x(shown.xy[2 * i]), t.y(shown.xy[2 * i + 1]))

        for (i in 0 until shown.size) {
            val centre = at(i)
            if (centre.x < -sizes.margin || centre.y < -sizes.margin ||
                centre.x > size.width + sizes.margin || centre.y > size.height + sizes.margin
            ) continue
            val color = colors[shown.groups[i].coerceAtLeast(0) % colors.size]
            val match = isMatch[i]
            val recent = shown.recent[i]
            val alpha = when {
                searching && !match -> 0.18f
                match || recent -> 1f
                else -> 0.62f
            }
            val radius = when {
                match -> sizes.match
                recent -> sizes.recent
                else -> sizes.dot
            }
            drawCircle(color.copy(alpha = alpha), radius, centre)
            if (recent && !searching) drawCircle(color.copy(alpha = 0.45f), radius + sizes.halo, centre, style = sizes.ringStroke)
            if (match) drawCircle(scheme.onSurface, radius + sizes.ring, centre, style = sizes.ringStroke)
        }
        // The groups' names over the dots, the largest first, each kept inside the map; a group whose
        // middle is off the screen has no name shown, and a name that would cover another is left out.
        // While a note is held, the names step back: dimmed, none over the note or its closest.
        val focus = if (heldNote == null) emptyList() else (shown.near[heldNote] + heldNote).map { at(it) }
        val placed = ArrayList<Rect>()
        for (label in labels) {
            val cx = t.x(label.group.x)
            val cy = t.y(label.group.y)
            if (cx < 0f || cy < 0f || cx > size.width || cy > size.height) continue
            val words = label.words
            val w = maxOf(label.title.size.width, words?.size?.width ?: 0) + sizes.pillX * 2
            val h = label.title.size.height + (words?.size?.height ?: 0) + sizes.pillY * 2
            val left = (cx - w / 2).coerceAtMost(size.width - sizes.margin - w).coerceAtLeast(sizes.margin)
            val top = (cy - h / 2).coerceAtMost(size.height - sizes.margin - h).coerceAtLeast(sizes.margin)
            val rect = Rect(left, top, left + w, top + h)
            if (placed.any { it.overlaps(rect) }) continue
            if (focus.any { rect.inflate(sizes.held).contains(it) }) continue
            placed += rect
            val dim = if (searching || heldNote != null) 0.55f else 1f
            val corner = CornerRadius(minOf(h / 2, sizes.corner))
            drawRoundRect(scheme.surfaceContainerHighest.copy(alpha = 0.85f * dim), rect.topLeft, rect.size, corner)
            drawRoundRect(
                colors[label.group.group.coerceAtLeast(0) % colors.size].copy(alpha = dim),
                rect.topLeft, rect.size, corner, style = sizes.ringStroke
            )
            drawText(
                label.title,
                color = scheme.onSurface.copy(alpha = dim),
                topLeft = Offset(rect.left + (w - label.title.size.width) / 2, rect.top + sizes.pillY)
            )
            if (words != null) {
                drawText(
                    words,
                    color = scheme.onSurfaceVariant.copy(alpha = dim),
                    topLeft = Offset(rect.left + (w - words.size.width) / 2, rect.top + sizes.pillY + label.title.size.height)
                )
            }
        }
        // The held note on top of everything: its lines to its closest, their rings, its own.
        if (heldNote != null) {
            for (n in shown.near[heldNote]) {
                drawLine(scheme.primary.copy(alpha = 0.85f), at(heldNote), at(n), strokeWidth = sizes.line, cap = StrokeCap.Round)
            }
            for (n in shown.near[heldNote]) drawCircle(scheme.primary, sizes.match + sizes.ring, at(n), style = sizes.nearStroke)
            drawCircle(scheme.onSurface, sizes.held, at(heldNote), style = sizes.heldStroke)
        }
    }
}

/** The canvas height left to frame in, [covered] pixels taken at its bottom (a quarter at least). */
private fun visibleHeight(total: Int, covered: Int): Float = max(total - covered, total / 4).toFloat()

private const val FRAME_MS = 450

/** How long a framing waits for a card opened with it to be measured (it takes a frame or two). */
private const val CARD_WAIT_MS = 300L

private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

@Composable
private fun HeldNoteCard(shown: ShownMap, note: Int, onOpen: (Int) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp
    ) {
        // Compact: the map is what the page shows, the card covers as little of it as it can.
        Column(Modifier.padding(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(shown.titles[note], style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        NoteLocation.label(NoteLocation.folderOf(shown.paths[note])),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis
                    )
                }
                Button(onClick = { onOpen(note) }, shapes = ButtonDefaults.shapes()) {
                    Text("Open")
                }
                IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Close, contentDescription = "Let go of this note")
                }
            }
            val near = shown.near[note]
            if (near.isNotEmpty()) {
                Text(
                    "Closest by meaning",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    near.forEach { n ->
                        AssistChip(
                            onClick = { onOpen(n) },
                            label = { Text(shown.titles[n], maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.widthIn(max = 240.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MapMessage(text: String, loading: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (loading) {
            LoadingIndicator(modifier = Modifier.size(48.dp))
        } else {
            ExpressiveBadge(icon = Icons.Rounded.ScatterPlot, key = "brain_map", size = 56.dp)
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        action?.invoke()
    }
}
