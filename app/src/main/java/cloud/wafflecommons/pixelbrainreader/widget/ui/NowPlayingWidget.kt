package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.NowPlaying
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeWidgets
import cloud.wafflecommons.pixelbrainreader.ui.games.clock
import cloud.wafflecommons.pixelbrainreader.ui.games.hours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Now playing (13.6, GV4): the game being played, since when, with Stop (and Keep playing while
 * "Still playing?" waits for an answer); else the game played last (the tile's rule) and its
 * hours, with Start. From 2×2 (compact: a small cover beside the label) to 4×2 (wide: the cover
 * beside the text). Glance has no ticking clock of its own: the widget shows the start time, as
 * the session's notification does. A tap opens the Games tab; no path travels in any intent. A
 * read-only device shows the game played last from its synced files, without a button. Shown in
 * every mode and under screen-share safe, like the session's notification.
 */
class NowPlayingWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(
            DpSize(NowPlayingWidgetLayout.COMPACT_WIDTH_DP.dp, NowPlayingWidgetLayout.HEIGHT_DP.dp),
            DpSize(NowPlayingWidgetLayout.WIDE_WIDTH_DP.dp, NowPlayingWidgetLayout.HEIGHT_DP.dp)
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Hidden in the current mode (13.6, WM2): the mode's emblem, no data.
        val hold = WidgetLiveData.modeHold(context, ModeWidgets.NOW_PLAYING)
        if (hold != null) provideContent { GlanceTheme { WidgetModePlaceholder(context, hold) } }
        val initial = readState(context)
        val changes = sessionChanges(context)
        provideContent {
            // Glance keeps a session alive a while after each update, and an update never runs
            // provideGlance again inside it: a start, a stop, "Started earlier" or "Still playing?"
            // made meanwhile is read here, so the widget never offers a stale Start or Stop.
            val state by changes.collectAsState(initial)
            GlanceTheme { Content(context, state) }
        }
    }

    /** What the widget shows now; a failure shows the empty state, logged by its type. */
    private suspend fun readState(context: Context): NowPlaying = try {
        WidgetLiveData.entryPoint(context).nowPlayingReader().read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Now playing not read: ${e.javaClass.simpleName}")
        NowPlaying.Empty(VaultWriteGate.readOnly)
    }

    /** The state read again each time the running session or its question changes. */
    private fun sessionChanges(context: Context): Flow<NowPlaying> {
        val controller = try {
            WidgetLiveData.entryPoint(context).gameSessionController()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Now playing won't follow the session: ${e.javaClass.simpleName}")
            return emptyFlow()
        }
        return combine(controller.running, controller.runningCheck) { running, check -> running to check }
            .distinctUntilChanged()
            .map { readState(context) }
            .flowOn(Dispatchers.IO)
    }

    @Composable
    private fun Content(context: Context, state: NowPlaying) {
        val open = actionStartActivity(WidgetNav.openIntent(context, WidgetNav.SCREEN_GAMES))
        val wide = NowPlayingWidgetLayout.wide(LocalSize.current.width.value)
        WidgetSurface(onClick = open, contentPadding = PAD) {
            when (state) {
                is NowPlaying.Empty -> WidgetEmpty("🎮", "No game page yet")
                is NowPlaying.Running -> {
                    val since = "Since ${clock(state.startMillis)}"
                    val buttons = when {
                        state.readOnly -> emptyList()
                        // Compact: the question's answer alone (no answer ends the session at its time).
                        state.asking && !wide -> listOf(WidgetButton("Keep playing", actionRunCallback<NowPlayingKeepCallback>()))
                        state.asking -> listOf(
                            WidgetButton("Keep playing", actionRunCallback<NowPlayingKeepCallback>()),
                            WidgetButton("Stop", actionRunCallback<NowPlayingStopCallback>())
                        )
                        else -> listOf(WidgetButton("Stop", actionRunCallback<NowPlayingStopCallback>()))
                    }
                    val lines = if (!state.asking) listOf(since) else if (wide) listOf(since, ASKING) else listOf(ASKING)
                    Body(wide, state.cover, "Now playing", state.title, lines, buttons)
                }
                is NowPlaying.Last -> {
                    val played = state.hours?.let { hours(it) + " played" } ?: "No play time yet"
                    val buttons = if (state.readOnly) emptyList() else listOf(WidgetButton("Start", actionRunCallback<NowPlayingStartCallback>()))
                    Body(wide, state.cover, "Last played", state.title, listOf(played), buttons)
                }
            }
        }
    }

    /** The cover, the label, the title, [lines] under it, then the buttons at the bottom. */
    @Composable
    private fun Body(wide: Boolean, cover: Bitmap?, label: String, title: String, lines: List<String>, buttons: List<WidgetButton>) {
        if (wide) {
            Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Cover(cover, GlanceModifier.fillMaxHeight().width(WIDE_COVER), radius = 16.dp)
                Spacer(GlanceModifier.width(12.dp))
                Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                    Label(label)
                    // Two lines of title while one line follows; one when the question is asked too.
                    Title(title, maxLines = if (lines.size > 1) 1 else 2)
                    lines.forEach { Line(it) }
                    Spacer(GlanceModifier.defaultWeight())
                    Buttons(buttons)
                }
            }
        } else {
            Column(modifier = GlanceModifier.fillMaxSize()) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cover(cover, GlanceModifier.size(COMPACT_COVER), radius = 8.dp)
                    Spacer(GlanceModifier.width(8.dp))
                    Box(modifier = GlanceModifier.defaultWeight()) { Label(label) }
                }
                Spacer(GlanceModifier.height(4.dp))
                Title(title, maxLines = 1)
                lines.forEach { Line(it) }
                Spacer(GlanceModifier.defaultWeight())
                Buttons(buttons)
            }
        }
    }

    /** The game's picture (a bounded bitmap), else the 🎮 on a tonal square. */
    @Composable
    private fun Cover(cover: Bitmap?, modifier: GlanceModifier, radius: Dp) {
        if (cover != null) {
            Image(
                provider = ImageProvider(cover),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier.cornerRadius(radius)
            )
        } else {
            Box(
                modifier = modifier.background(GlanceTheme.colors.secondaryContainer).cornerRadius(radius),
                contentAlignment = Alignment.Center
            ) {
                Text("🎮", style = TextStyle(fontSize = 16.sp))
            }
        }
    }

    @Composable
    private fun Label(text: String) {
        Text(text, maxLines = 1, style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
    }

    @Composable
    private fun Title(text: String, maxLines: Int) {
        Text(
            text,
            maxLines = maxLines,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface)
        )
    }

    @Composable
    private fun Line(text: String) {
        Text(text, maxLines = 1, style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
    }

    /** Small pills side by side, the first one filled: they fit the widget's 110 dp height. */
    @Composable
    private fun Buttons(buttons: List<WidgetButton>) {
        if (buttons.isEmpty()) return
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            buttons.forEachIndexed { index, button ->
                if (index > 0) Spacer(GlanceModifier.width(6.dp))
                Pill(button, filled = index == 0)
            }
        }
    }

    @Composable
    private fun Pill(button: WidgetButton, filled: Boolean) {
        Box(
            modifier = GlanceModifier
                .background(if (filled) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.secondaryContainer)
                .cornerRadius(14.dp)
                .padding(horizontal = 10.dp, vertical = 5.dp)
                .clickable(button.action),
            contentAlignment = Alignment.Center
        ) {
            Text(
                button.label,
                maxLines = 1,
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    color = if (filled) GlanceTheme.colors.onPrimaryContainer else GlanceTheme.colors.onSecondaryContainer
                )
            )
        }
    }

    private class WidgetButton(val label: String, val action: Action)

    private companion object {
        val PAD = 10.dp
        val COMPACT_COVER = 28.dp
        val WIDE_COVER = 80.dp
        const val ASKING = "Still playing?"
    }
}

class NowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NowPlayingWidget()
}

/** Stop: the session ends and is kept, as the notification's Stop does. Nothing on a read-only device. */
class NowPlayingStopCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return
        nowPlayingAction(context) { it.stop() }
    }
}

/** Keep playing: the answer to "Still playing?". Nothing on a read-only device. */
class NowPlayingKeepCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return
        nowPlayingAction(context) { it.keepPlaying() }
    }
}

/** Start: the game played last, by the tile's rule (no path in the intent). Nothing on a read-only device. */
class NowPlayingStartCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return
        // Only while nothing runs, checked under the controller's lock: a stale or doubled tap never
        // turns into a switch that splits the session and loses "Started earlier".
        nowPlayingAction(context) { controller -> controller.defaultPage()?.let { controller.start(it, onlyWhenIdle = true) } }
    }
}

/** [action] through the controller's one lock, then the widget drawn again; a failure is logged by its type. */
private suspend fun nowPlayingAction(context: Context, action: suspend (GameSessionController) -> Unit) {
    try {
        action(WidgetLiveData.entryPoint(context).gameSessionController())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Now playing action failed: ${e.javaClass.simpleName}")
    }
    try {
        NowPlayingWidget().updateAll(context)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Now playing not redrawn: ${e.javaClass.simpleName}")
    }
}

private const val TAG = "NowPlayingWidget"
