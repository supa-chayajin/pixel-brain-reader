package cloud.wafflecommons.pixelbrainreader.wear.home

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileUpdates
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** What the app's pages share (14.1, WO5): their headings, notes, the waiting mark and their clocks. */
object PageText {
    /** A tap the outbox couldn't keep (the watch's storage full). */
    const val NOT_KEPT = "Not saved on the watch. Try again."

    /** What TalkBack reads for the waiting mark. */
    const val WAITING = "Waiting for the phone"
}

/** A page's title, with a quieter line under it (Today's date) when it has one. */
@Composable
fun PageHeader(title: String, detail: String? = null) {
    ListHeader {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            if (detail != null) {
                Text(detail, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A section's heading, with its count ("Tasks · 3/7") when it has one: one heading for TalkBack, "Tasks,
 * 3 of 7 done". With an [emblem] (15.0's Today page), Daily's block heading in small.
 */
@Composable
fun PageSubHeader(title: String, count: String? = null, emblem: (@Composable BoxScope.() -> Unit)? = null) {
    val spoken = if (count != null) "$title, ${count.replace("/", " of ")} done" else title
    ListSubHeader(modifier = Modifier.clearAndSetSemantics { contentDescription = spoken; heading() }, icon = emblem) {
        if (emblem == null) {
            Text(if (count != null) "$title · $count" else title, style = MaterialTheme.typography.labelMedium)
        } else {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (count != null) {
                Text(count, modifier = Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A short line under the rest (a notice, the phone-away line), inset from the round edge. */
@Composable
fun PageNote(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = NOTE_INSET, end = NOTE_INSET, top = 6.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** The phone-away line, its waiting count on a line of its own (as on the tiles: a wrap never leaves "· 1 waiting" alone). */
@Composable
fun PageAway(away: String) = PageNote(TileGlance.stacked(away))

/** Room under a page's last line, which would otherwise end under the page dots. */
@Composable
fun PageDotsClearance() = Spacer(Modifier.height(DOTS_CLEARANCE))

/** The small clock on what a waiting tap changed, until the phone answers (the owner's Q48), as on the tiles. */
@Composable
fun WaitingMark(size: Dp = MARK_SIZE) {
    Icon(painterResource(R.drawable.ic_tile_waiting), contentDescription = PageText.WAITING, modifier = Modifier.size(size))
}

/**
 * The pages' glance at the watch's clock: read again at each moment the pages change by themselves
 * ([HomeTicks]) and whenever [inputs] change, only while the app shows (never in the background).
 */
@Composable
fun rememberGlance(inputs: TileUpdates.Inputs): TileGlance {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(inputs, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Instant.now()
                delay(HomeTicks.waitMillis(glanceOf(inputs, now)))
            }
        }
    }
    return remember(inputs, now) { glanceOf(inputs, now) }
}

/**
 * The watch's clock to the second, for a timer, while the app shows and its display is fully on: in
 * always-on the system dims the page and the timer waits (no wake-up every second), catching up as
 * the screen wakes.
 */
@Composable
fun rememberSecondTick(): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val displayOn = rememberDisplayOn()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycle, displayOn) {
        if (!displayOn) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(SECOND_MS - now % SECOND_MS)
            }
        }
    }
    return now
}

/** Whether the app's display is fully on (not dozing in always-on, not off), followed as it changes. */
@Composable
private fun rememberDisplayOn(): Boolean {
    val context = LocalContext.current
    val displayId = LocalView.current.display?.displayId ?: Display.DEFAULT_DISPLAY
    val manager = remember(context) { context.getSystemService(DisplayManager::class.java) }
    var on by remember(displayId) { mutableStateOf(manager.isOn(displayId)) }
    DisposableEffect(manager, displayId) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = Unit
            override fun onDisplayRemoved(id: Int) = Unit
            override fun onDisplayChanged(id: Int) {
                if (id == displayId) on = manager.isOn(id)
            }
        }
        manager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { manager?.unregisterDisplayListener(listener) }
    }
    return on
}

/** On unless dozing or off; a display that can't be read counts as on (the timer then ticks, as before). */
private fun DisplayManager?.isOn(displayId: Int): Boolean =
    this?.getDisplay(displayId)?.state?.let { it != Display.STATE_OFF && it != Display.STATE_DOZE && it != Display.STATE_DOZE_SUSPEND } ?: true

private fun glanceOf(inputs: TileUpdates.Inputs, now: Instant): TileGlance =
    TileGlance(inputs.state, inputs.pending, inputs.reachable, now, ZoneId.systemDefault(), inputs.settled)

private val NOTE_INSET: Dp = 24.dp
private val DOTS_CLEARANCE: Dp = 20.dp
private val MARK_SIZE: Dp = 16.dp
private const val SECOND_MS = 1_000L
