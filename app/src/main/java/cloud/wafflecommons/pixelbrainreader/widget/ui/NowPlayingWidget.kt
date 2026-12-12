package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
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
import androidx.glance.text.TextStyle
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.NowPlaying
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeWidgets
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingLines.Button
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingLines.Lines
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingWidgetLayout.Shape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

/**
 * Now playing (13.6, GV4; redrawn in 13.7, NP, the owner's A14: album art). The game being played
 * with a live clock (a Chronometer the launcher ticks: Glance draws no ticking text), since when,
 * Stop (and Keep playing while "Still playing?" waits for an answer); else the game played last,
 * its last day and that day's play, with Start. Its four shapes ([NowPlayingWidgetLayout]): at 2×2
 * the cover fills the widget behind the title; from 4×2 it stands at the widget's full height, edge
 * to edge, beside the text; from three rows the figures, the awards and Up next follow. The lines
 * are [NowPlayingLines]'. A tap opens the Games tab; no path travels in any intent. A read-only
 * device shows the game played last from its synced files, without a button. Shown in every mode
 * and under screen-share safe, like the session's notification.
 */
class NowPlayingWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        NowPlayingWidgetLayout.SIZES.map { (width, height) -> DpSize(width.dp, height.dp) }.toSet()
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
        val zone = ZoneId.systemDefault()
        val lines = NowPlayingLines.of(state, LocalDate.now(zone), zone)
        if (lines == null) {
            WidgetSurface(onClick = open, contentPadding = PAD) { WidgetEmpty("🎮", "No game page yet") }
            return
        }
        val cover = when (state) {
            is NowPlaying.Running -> state.cover
            is NowPlaying.Last -> state.cover
            is NowPlaying.Empty -> null
        }
        val upNextCover = when (state) {
            is NowPlaying.Running -> state.upNext?.cover
            is NowPlaying.Last -> state.upNext?.cover
            is NowPlaying.Empty -> null
        }
        val size = LocalSize.current
        // No inner padding: the cover meets the widget's edges, and the text pads itself.
        WidgetSurface(onClick = open, contentPadding = 0.dp) {
            when (NowPlayingWidgetLayout.shapeOf(size.width.value, size.height.value)) {
                Shape.POSTER -> Poster(lines, cover)
                Shape.ALBUM -> Album(lines, cover)
                Shape.TOWER -> Tower(lines, cover)
                Shape.LARGE -> Large(lines, cover, upNextCover)
            }
        }
    }

    /** 2×2: the cover fills the widget, faded into the surface at the bottom, where the title sits. */
    @Composable
    private fun Poster(lines: Lines, cover: Bitmap?) {
        Box(modifier = GlanceModifier.fillMaxSize()) {
            Cover(cover, GlanceModifier.fillMaxSize(), emojiSize = 28.sp)
            Box(modifier = GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.now_playing_fade))) {}
            Column(modifier = GlanceModifier.fillMaxSize().padding(PAD)) {
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    Spacer(GlanceModifier.defaultWeight())
                    // The question's answer alone here: no answer ends the session at its time.
                    lines.buttons.firstOrNull()?.let { RoundButton(it, 36.dp) }
                }
                Spacer(GlanceModifier.defaultWeight())
                Title(lines.title, 14.sp, maxLines = 1)
                ClockOrLabel(lines, clockSp = 18f)
            }
        }
    }

    /** 4×2: the cover at the widget's full height, edge to edge, beside the text. */
    @Composable
    private fun Album(lines: Lines, cover: Bitmap?) {
        Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Cover(cover, GlanceModifier.fillMaxHeight().width(ALBUM_COVER), emojiSize = 28.sp)
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(start = 12.dp, top = PAD, end = PAD, bottom = PAD)) {
                Small(lines.label, accent = lines.asking)
                Title(lines.title, 16.sp, maxLines = if (lines.clockStart != null) 1 else 2)
                lines.clockStart?.let { LiveClock(it, 22f) }
                Spacer(GlanceModifier.defaultWeight())
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        val awards = lines.awards
                        if (awards != null) AwardsBar(awards) else lines.figures?.let { Small(it) }
                    }
                    Buttons(lines.buttons, 40.dp)
                }
            }
        }
    }

    /** 2×3 and taller: the cover on top, edge to edge, with its button on its corner; the text under it. */
    @Composable
    private fun Tower(lines: Lines, cover: Bitmap?) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Box(modifier = GlanceModifier.fillMaxWidth().height(TOWER_COVER), contentAlignment = Alignment.BottomEnd) {
                Cover(cover, GlanceModifier.fillMaxSize(), emojiSize = 28.sp)
                lines.buttons.firstOrNull()?.let { Box(modifier = GlanceModifier.padding(6.dp)) { RoundButton(it, 36.dp) } }
            }
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight().padding(start = PAD, top = 8.dp, end = PAD, bottom = PAD)) {
                Title(lines.title, 14.sp, maxLines = 1)
                ClockOrLabel(lines, clockSp = 18f)
                lines.figures?.let { Small(it, maxLines = 2) }
                lines.awards?.let { AwardsBar(it) }
                Spacer(GlanceModifier.defaultWeight())
                lines.upNext?.let { Small("Up next · $it") }
            }
        }
    }

    /** 4×3 and taller: the album row, then the build, the figures, the awards and Up next. */
    @Composable
    private fun Large(lines: Lines, cover: Bitmap?, upNextCover: Bitmap?) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth().height(LARGE_COVER)) {
                Cover(cover, GlanceModifier.fillMaxHeight().width(LARGE_COVER), emojiSize = 32.sp)
                Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(start = 12.dp, top = PAD, end = PAD, bottom = 4.dp)) {
                    Small(lines.label, accent = lines.asking)
                    Title(lines.title, 16.sp, maxLines = 2)
                    Spacer(GlanceModifier.defaultWeight())
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = GlanceModifier.defaultWeight()) { lines.clockStart?.let { LiveClock(it, 22f) } }
                        Buttons(lines.buttons, 36.dp)
                    }
                }
            }
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight().padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = PAD)) {
                lines.build?.let { Small(it) }
                lines.figures?.let { Small(it) }
                lines.awards?.let { AwardsBar(it) }
                Spacer(GlanceModifier.defaultWeight())
                lines.upNext?.let { UpNextRow(it, upNextCover) }
            }
        }
    }

    /** The live clock while playing, the question while it is asked, else the label (the last day). */
    @Composable
    private fun ClockOrLabel(lines: Lines, clockSp: Float) {
        val start = lines.clockStart
        when {
            lines.asking -> Small(lines.label, accent = true)
            start != null -> LiveClock(start, clockSp)
            else -> Small(lines.label)
        }
    }

    /**
     * The session's time, live: a Chronometer, which the launcher ticks itself. Its base is the boot
     * clock's: after a restart the widget is drawn again at its next update.
     */
    @Composable
    private fun LiveClock(startMillis: Long, sizeSp: Float) {
        val context = LocalContext.current
        val elapsed = (System.currentTimeMillis() - startMillis).coerceAtLeast(0L)
        val views = RemoteViews(context.packageName, R.layout.widget_now_playing_clock).apply {
            setChronometer(R.id.now_playing_clock, SystemClock.elapsedRealtime() - elapsed, null, true)
            setTextViewTextSize(R.id.now_playing_clock, TypedValue.COMPLEX_UNIT_SP, sizeSp)
        }
        AndroidRemoteViews(views)
    }

    /** The game's picture (a bounded bitmap), else the 🎮 on a tonal block. */
    @Composable
    private fun Cover(cover: Bitmap?, modifier: GlanceModifier, emojiSize: TextUnit) {
        if (cover != null) {
            Image(provider = ImageProvider(cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
        } else {
            Box(modifier = modifier.background(GlanceTheme.colors.secondaryContainer), contentAlignment = Alignment.Center) {
                Text("🎮", style = TextStyle(fontSize = emojiSize))
            }
        }
    }

    @Composable
    private fun Title(text: String, size: TextUnit, maxLines: Int) {
        Text(text, maxLines = maxLines, style = TextStyle(fontSize = size, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface))
    }

    /** A small line; [accent] for the question, in the theme's primary. */
    @Composable
    private fun Small(text: String, accent: Boolean = false, maxLines: Int = 1) {
        Text(
            text,
            maxLines = maxLines,
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal,
                color = if (accent) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant
            )
        )
    }

    /** "🏆 23/51 trophies" over a thin bar. */
    @Composable
    private fun AwardsBar(awards: NowPlayingLines.Awards) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Small(awards.text)
            Spacer(GlanceModifier.height(3.dp))
            LinearProgressIndicator(
                progress = awards.progress,
                modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                color = GlanceTheme.colors.primary,
                backgroundColor = GlanceTheme.colors.secondaryContainer
            )
        }
    }

    /** The Next group's first game: its small cover and title. */
    @Composable
    private fun UpNextRow(title: String, cover: Bitmap?) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Cover(cover, GlanceModifier.size(20.dp).cornerRadius(6.dp), emojiSize = 11.sp)
            Spacer(GlanceModifier.width(8.dp))
            Small("Up next · $title")
        }
    }

    /** Round buttons side by side, the first one filled and full size. */
    @Composable
    private fun Buttons(buttons: List<Button>, size: Dp) {
        buttons.forEachIndexed { index, button ->
            if (index > 0) Spacer(GlanceModifier.width(6.dp))
            RoundButton(button, if (index == 0) size else size * 0.85f, filled = index == 0)
        }
    }

    /** A round icon button like a media widget's; TalkBack reads its label. */
    @Composable
    private fun RoundButton(button: Button, size: Dp, filled: Boolean = true) {
        Box(
            modifier = GlanceModifier
                .size(size)
                .cornerRadius(size / 2)
                .background(if (filled) GlanceTheme.colors.primary else GlanceTheme.colors.secondaryContainer)
                .clickable(actionOf(button)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(iconOf(button)),
                contentDescription = button.label,
                colorFilter = ColorFilter.tint(if (filled) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSecondaryContainer),
                modifier = GlanceModifier.size(size * 0.5f)
            )
        }
    }

    private fun actionOf(button: Button): Action = when (button) {
        Button.START -> actionRunCallback<NowPlayingStartCallback>()
        Button.KEEP -> actionRunCallback<NowPlayingKeepCallback>()
        Button.STOP -> actionRunCallback<NowPlayingStopCallback>()
    }

    private fun iconOf(button: Button): Int = when (button) {
        Button.START, Button.KEEP -> R.drawable.ic_widget_play
        Button.STOP -> R.drawable.ic_widget_stop
    }

    private companion object {
        val PAD = 10.dp
        val ALBUM_COVER = 110.dp
        val TOWER_COVER = 80.dp
        val LARGE_COVER = 104.dp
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
