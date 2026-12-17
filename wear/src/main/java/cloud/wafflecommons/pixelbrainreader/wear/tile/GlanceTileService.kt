package cloud.wafflecommons.pixelbrainreader.wear.tile

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.TypeBuilders.StringLayoutConstraint
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicInstant
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicInt32
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicString
import androidx.wear.protolayout.layout.androidImageResource
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.imageResource
import androidx.wear.protolayout.layout.row
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.icon
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.modifiers.loadAction
import androidx.wear.protolayout.modifiers.padding
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.LayoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import cloud.wafflecommons.pixelbrainreader.wear.WearGraph
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Queued
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds

/**
 * The four 14.1 tiles' frame (WO3b): a request first acts on the tap it names (once, [TapLedger]),
 * queueing the action without waiting for the phone, then draws the look the tap leaves from the
 * state with what waits applied (Q48), as a timeline whose entries change at the moments the look
 * changes by itself, fresh until the watch's midnight. Like the Mood tile, a request also sends what
 * the outbox holds.
 */
abstract class GlanceTileService : Material3TileService() {

    /** Which tile this is: its taps are claimed under its name. */
    protected abstract val tile: WatchTile

    /** The look at [glance]'s moment, drawn; [nonce] names this layout's taps. */
    protected abstract fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement

    /** When the look changes by itself after [glance]'s moment (a session's end, a meeting's start). */
    protected open fun changesAfter(glance: TileGlance): List<Instant> = emptyList()

    final override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val graph = (application as WearApp).graph
        if (schemaLogged.compareAndSet(false, true)) {
            // Once a process: the dynamic timer needs a renderer of schema 1.2 or later.
            val version = requestParams.deviceConfiguration.rendererSchemaVersion
            Log.i(TAG, "Tile renderer schema ${version.major}.${version.minor}")
        }
        graph.scope.launch { graph.link.onGlanceRequest() }
        val tapped = act(graph, requestParams.currentState.lastClickableId)
        if (tapped) {
            graph.scope.launch { graph.link.flush(fresh = true) }
            graph.scope.launch { graph.sessions.refresh() }
        }
        val inputs = graph.tileInputs()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val glance = TileGlance(inputs.state, inputs.pending, inputs.reachable, now, zone, inputs.settled)
        val nonce = java.lang.Long.toString(now.toEpochMilli(), Character.MAX_RADIX)
        val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        val moments = (changesAfter(glance) + listOfNotNull(glance.awayChange()))
            .filter { it.isAfter(now) && it.isBefore(midnight) }
            .distinct()
            .sorted()
            .take(MAX_ENTRIES - 1)
        val starts = listOf(now) + moments
        // Each look until the next change; the last one without validity: the renderer shows the entry
        // with the shortest validity holding the time, and one without is the default (an empty
        // interval, or one ending at Long.MAX_VALUE, reads as never valid).
        val entries = starts.mapIndexed { i, start ->
            val layout = layout(glance.at(start), nonce)
            val end = starts.getOrNull(i + 1) ?: return@mapIndexed timelineEntry(layout)
            val interval = TimelineBuilders.TimeInterval.Builder()
                .setStartMillis(if (i == 0) 0L else start.toEpochMilli())
                .setEndMillis(end.toEpochMilli())
                .build()
            timelineEntry(layout, interval)
        }
        // Fresh until midnight: a day's counts are no longer today's after it.
        val fresh = Duration.between(now, midnight).toMillis().coerceAtLeast(MIN_FRESHNESS_MS)
        return tile(timeline = timeline(*entries.toTypedArray()), freshness = fresh.milliseconds)
    }

    /** Acts on the tap [id] names, once, when it still applies to what the tile showed; true when an action was queued. */
    private suspend fun act(graph: WearGraph, id: String?): Boolean {
        val tap = TileTaps.parse(id) ?: return false
        if (id == null || !graph.tapLedger.claim(tile.name, id)) return false
        val inputs = graph.tileInputs()
        val view = inputs.state?.let { PendingView.of(it, inputs.pending) } ?: return false
        val action = TileTaps.action(tap, view, inputs.pending, UUID.randomUUID().toString(), System.currentTimeMillis()) ?: return false
        return graph.link.queue(action) == Queued.KEPT
    }

    // The pieces the four tiles share.

    /** An in-place tap: the tile is asked again, naming it. */
    protected fun tapClick(tap: Tap, nonce: String): Clickable = clickable(action = loadAction(), id = TileTaps.id(tap, nonce))

    /** Opens the watch app (its first page). */
    protected fun openApp(id: String): Clickable =
        clickable(action = ActionBuilders.launchAction(ComponentName(this, MainActivity::class.java)), id = id)

    /** The tile's title. */
    protected fun MaterialScope.title(title: String): LayoutElement = text(LayoutString(title))

    /** A small quiet line: the phone-away line, a notice. */
    protected fun MaterialScope.caption(line: String, color: LayoutColor = colorScheme.onSurfaceVariant): LayoutElement =
        text(LayoutString(line), typography = Typography.LABEL_SMALL, color = color, maxLines = 2)

    /** The away line in a bottom slot: the waiting count on its own line ([TileGlance.stacked]). */
    protected fun MaterialScope.awayCaption(line: String): LayoutElement = caption(TileGlance.stacked(line))

    /** Q48's mark: this waits for the phone. */
    protected fun MaterialScope.waitingMark(color: LayoutColor = colorScheme.primary, size: Float = MARK_DP): LayoutElement =
        icon(imageResource(androidImageResource(R.drawable.ic_tile_waiting)), protoLayoutResourceId = "tile_waiting", width = dp(size), height = dp(size), tintColor = color)

    /** One of the watch's own drawables as an icon, tinted. */
    protected fun MaterialScope.drawable(resource: Int, name: String, size: Float, color: LayoutColor): LayoutElement =
        icon(imageResource(androidImageResource(resource)), protoLayoutResourceId = name, width = dp(size), height = dp(size), tintColor = color)

    /** [label] followed by the waiting mark when [marked]. */
    protected fun MaterialScope.labelled(label: LayoutElement, marked: Boolean, color: LayoutColor = colorScheme.primary): LayoutElement =
        if (marked) row(label, spacer(width = dp(MARK_GAP_DP)), waitingMark(color)) else label

    /** A rounded card in [container], its [content] padded, tapped through [click]. */
    protected fun MaterialScope.pill(
        content: LayoutElement,
        container: LayoutColor,
        click: Clickable?,
        description: String,
        height: Float = PILL_DP
    ): LayoutElement {
        var modifier = LayoutModifier.contentDescription(description).background(container).clip(shapes.full)
            .padding(PILL_PADDING_H_DP, 0f)
        if (click != null) modifier = modifier.clickable(click)
        return box(content, width = expand(), height = dp(height), modifier = modifier)
    }

    /** A column of [lines] (each a short text) centred, for a box's content. */
    protected fun stack(vararg lines: LayoutElement): LayoutElement = column(*lines)

    /** "0:48" counting down to [endsAt] (rounded up, so the last minute reads 0:01), else up from [startedAt]. */
    protected fun timer(staticText: String, endsAt: Long? = null, startedAt: Long? = null): LayoutString {
        val now = DynamicInstant.platformTimeWithSecondsPrecision()
        val duration = if (endsAt != null) {
            now.durationUntil(DynamicInstant.withSecondsPrecision(Instant.ofEpochMilli(endsAt + ROUND_UP_MS)))
        } else {
            DynamicInstant.withSecondsPrecision(Instant.ofEpochMilli(startedAt ?: 0L)).durationUntil(now)
        }
        val minutes = duration.minutesPart.format(DynamicInt32.IntFormatter.Builder().setMinIntegerDigits(2).build())
        val text = duration.toIntHours().format().concat(DynamicString.constant(":")).concat(minutes)
        return LayoutString(staticText, text, StringLayoutConstraint.Builder(TIMER_PATTERN).build())
    }

    companion object {
        private const val TAG = "GlanceTile"
        private val schemaLogged = AtomicBoolean(false)

        /** A tile's timeline entries at most: the first and its changes before midnight. */
        const val MAX_ENTRIES = 12

        const val MIN_FRESHNESS_MS = 60_000L
        const val MARK_DP = 14f
        const val MARK_GAP_DP = 4f
        const val PILL_DP = 44f
        const val PILL_PADDING_H_DP = 14f
        /** Added to a count-down's end, in the dynamic timer's whole seconds: a minute begun shows whole. */
        const val ROUND_UP_MS = 59_000L
        private const val MINUTE_MS = 60_000L
        const val TIMER_PATTERN = "00:00"

        /**
         * "0:48" for [millis], whole minutes (rounded up for a count-down: any part of a minute counts,
         * as the dynamic timer's whole seconds plus [ROUND_UP_MS] do).
         */
        fun timerText(millis: Long, roundUp: Boolean): String {
            val minutes = ((millis.coerceAtLeast(0L) + if (roundUp) MINUTE_MS - 1 else 0L) / MINUTE_MS)
            return "${minutes / 60}:" + (minutes % 60).toString().padStart(2, '0')
        }
    }
}

/**
 * The last tap each tile acted on (14.1, WO3b): the system may name a tapped id again on a later
 * request, after a restart included, and a tap acts once. Kept on the watch (a plain preferences
 * file: the watch app has no DataStore, #9).
 */
class TapLedger(context: Context) {
    private val prefs = context.getSharedPreferences("tile_taps", Context.MODE_PRIVATE)

    /** True the first time [id] is claimed for [tile]; false when that tile already acted on it. */
    suspend fun claim(tile: String, id: String): Boolean = withContext(Dispatchers.IO) {
        synchronized(this@TapLedger) {
            if (prefs.getString(tile, null) == id) return@withContext false
            val kept = prefs.edit().putString(tile, id).commit()
            if (!kept) Log.w(TAG, "A tile's tap couldn't be remembered")
            true
        }
    }

    private companion object {
        const val TAG = "TapLedger"
    }
}
