package cloud.wafflecommons.pixelbrainreader.wear.tile

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.row
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.ButtonColors
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textButton
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.modifiers.padding
import androidx.wear.protolayout.types.LayoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodActivity
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.milliseconds

/**
 * The Mood tile (v14, WO3; the owner's Q32 and Q33): the five faces in rounded boxes and today's last
 * check-in, in the watch's own colours. A face opens the Mood screen with it, which logs it at once
 * and then asks the rest. On a read-only phone the faces show and offer nothing.
 *
 * A request only reads the stored state (the phone sends it when it changes, and the watch asks the
 * tile to update then); it also sends what the outbox holds, and says hello while no state is held.
 */
class MoodTileService : Material3TileService() {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val graph = (application as WearApp).graph
        graph.scope.launch { graph.link.onGlanceRequest() }
        val now = ZonedDateTime.now()
        val look = MoodTileLook.of(graph.states.current(), now.toLocalDate())
        val untilMidnight = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis()
        // Fresh until midnight: a check-in of yesterday is no longer today's last.
        return tile(timeline = timeline(timelineEntry(layout(look))), freshness = untilMidnight.coerceAtLeast(MIN_FRESHNESS_MS).milliseconds)
    }

    private fun MaterialScope.layout(look: MoodTileLook): LayoutElement {
        val size = (deviceConfiguration.screenWidthDp * FACE_SHARE).coerceIn(MIN_FACE_DP, MAX_FACE_DP)
        val faces = look.faces.map { face(it, size, if (look.tappable) faceClick(it.score) else null) }
        val grid = column(
            row(faces[0], spacer(width = dp(GAP_DP)), faces[1], spacer(width = dp(GAP_DP)), faces[2]),
            spacer(height = dp(GAP_DP)),
            row(faces[3], spacer(width = dp(GAP_DP)), faces[4])
        )
        val lines = look.bottom
        val bottomSlot: (MaterialScope.() -> LayoutElement)? =
            if (lines.isEmpty()) null else ({ bottomPill(lines, look.bottomDescription.orEmpty(), highlighted = look.tappable) })
        return primaryLayout(
            titleSlot = { text(LayoutString(MoodTileLook.TITLE)) },
            mainSlot = { grid },
            bottomSlot = bottomSlot
        )
    }

    /** One face in its round tonal box: a button when it can be tapped, a plain box otherwise. */
    private fun MaterialScope.face(face: MoodTileLook.Face, size: Float, click: Clickable?): LayoutElement {
        // About half the circle, as an icon on its shape; fixed, since the circle already follows the screen.
        val label: MaterialScope.() -> LayoutElement = {
            text(LayoutString(face.face), typography = Typography.DISPLAY_SMALL, scalable = false)
        }
        val described = LayoutModifier.contentDescription(face.description)
        return if (click != null) {
            textButton(
                onClick = click,
                labelContent = label,
                modifier = described,
                width = dp(size),
                height = dp(size),
                shape = shapes.full,
                colors = ButtonColors(containerColor = colorScheme.surfaceContainer, labelColor = colorScheme.onSurface)
            )
        } else {
            box(label(), width = dp(size), height = dp(size), modifier = described.background(colorScheme.surfaceContainer).clip(shapes.full))
        }
    }

    /** Today's last check-in on a pill in the accent's container, a line each (or the read-only notice, quieter). */
    private fun MaterialScope.bottomPill(lines: List<String>, description: String, highlighted: Boolean): LayoutElement {
        val container = if (highlighted) colorScheme.primaryContainer else colorScheme.surfaceContainer
        val content = if (highlighted) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant
        val texts = lines.map { text(LayoutString(it), typography = Typography.LABEL_SMALL, color = content, maxLines = 1) }
        return box(
            if (texts.size == 1) texts.first() else column(*texts.toTypedArray()),
            modifier = LayoutModifier.contentDescription(description).background(container).clip(shapes.full)
                .padding(PILL_PADDING_H_DP, PILL_PADDING_V_DP)
        )
    }

    /**
     * A face's tap: the Mood screen with it, through this app's own PendingIntent (the screen isn't
     * exported, so no other app can log a check-in through it). A renderer that can't fire one opens
     * the app on its face page instead. The tile service always builds its scope with the request's
     * layout scope, which carries the PendingIntents to the renderer.
     */
    private fun MaterialScope.faceClick(score: Int): Clickable =
        protoLayoutScope.clickable(MoodActivity.faceIntent(this@MoodTileService, score), "face_$score", launchApp())

    private fun launchApp(): ActionBuilders.LaunchAction =
        ActionBuilders.launchAction(ComponentName(this, MainActivity::class.java))

    private companion object {
        const val FACE_SHARE = 0.22f
        const val MIN_FACE_DP = 38f
        const val MAX_FACE_DP = 52f
        const val GAP_DP = 6f
        const val PILL_PADDING_H_DP = 10f
        const val PILL_PADDING_V_DP = 4f

        /** Never ask again sooner than this, a few seconds before midnight included. */
        const val MIN_FRESHNESS_MS = 60_000L
    }
}
