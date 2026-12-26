package cloud.wafflecommons.pixelbrainreader.wear.tile

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.row
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.PrimaryLayoutMargins.Companion.customizedPrimaryLayoutMargin
import androidx.wear.protolayout.material3.ProgressIndicatorColors
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.circularProgressIndicator
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.LayoutString
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodActivity
import java.time.Instant

/**
 * The Today tile (14.1, WO3b; 15.0, the owner's look of 2026-12-26): the forecast and the date, the
 * day's figures in two rows of boxes, what comes next on a card (a tap ticks a task), the phone-away
 * line. A box opens the app, the mood's opens the faces. What [TodayTileLook] decides, drawn.
 */
class TodayTileService : GlanceTileService() {

    override val tile = WatchTile.TODAY

    override fun changesAfter(glance: TileGlance): List<Instant> = TodayTileLook.changesAfter(glance)

    override fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement {
        val look = TodayTileLook.of(glance)
        val next = look.next
            // Before today's state.
            ?: return primaryLayout(
                titleSlot = { dayTitle(look) },
                mainSlot = { column(*listOfNotNull(caption(look.notice.orEmpty(), colorScheme.onSurface), look.away?.let { caption(it) }).toTypedArray()) }
            )
        val last = look.away?.let(TileGlance::stacked) ?: look.notice
        val sizes = TodayTileSizes.of(
            deviceConfiguration.screenWidthDp, deviceConfiguration.screenHeightDp, deviceConfiguration.fontScale,
            rows = look.rows.size, lastLines = last?.lines()?.size ?: 0
        )
        return primaryLayout(
            titleSlot = { dayTitle(look) },
            mainSlot = {
                val gap = spacer(height = dp(TodayTileSizes.GAP))
                val parts = look.rows.take(sizes.rows).flatMap { listOf(figures(it, sizes, nonce), gap) } +
                    nextCard(next, sizes, nonce) + last?.let { listOf(gap, lastLine(it)) }.orEmpty()
                column(*parts.toTypedArray(), width = expand(), height = expand())
            },
            margins = customizedPrimaryLayoutMargin(SIDE_MARGIN, SIDE_MARGIN, sizes.bottom / deviceConfiguration.screenHeightDp)
        )
    }

    /** "Phone away · 14:20": in the main slot, since the library's bottom one is half the screen wide and wrapped it. */
    private fun MaterialScope.lastLine(line: String): LayoutElement =
        box(caption(line), width = expand(), modifier = LayoutModifier.contentDescription(line.replace('\n', ' ')))

    /** "🌧️ 10°", then the date, quieter beside it. */
    private fun MaterialScope.dayTitle(look: TodayTileLook): LayoutElement {
        val weather = look.weather ?: return title(look.date)
        return row(title(weather), spacer(width = dp(TITLE_GAP_DP)), text(LayoutString(look.date), color = colorScheme.onSurfaceVariant))
    }

    /** A row's boxes; its counts all in rings, or none when one of them doesn't fit in its own ("10/12"). */
    private fun MaterialScope.figures(row: List<TodayTileLook.Figure>, sizes: TodayTileSizes, nonce: String): LayoutElement {
        val ringed = row.filterIsInstance<TodayTileLook.Count>().all { sizes.ringText(it.text.length) != null }
        return buttonGroup(height = expand()) { row.forEach { figure -> buttonGroupItem { figure(figure, sizes, ringed, nonce) } } }
    }

    /** A figure in its box: the value over its label, the mark beside it while a tap on it waits. */
    private fun MaterialScope.figure(figure: TodayTileLook.Figure, sizes: TodayTileSizes, ringed: Boolean, nonce: String): LayoutElement {
        val value = when (figure) {
            is TodayTileLook.Count -> if (ringed) ring(figure, sizes) else number(figure.text, colorScheme.onSurface, sizes)
            is TodayTileLook.Number -> number(
                figure.value,
                when (figure.tone) {
                    TodayTileLook.Tone.PLAIN -> colorScheme.onSurface
                    TodayTileLook.Tone.WARM -> colorScheme.tertiary
                    TodayTileLook.Tone.QUIET -> colorScheme.onSurfaceVariant
                },
                sizes
            )
            is TodayTileLook.Mood -> text(
                LayoutString(figure.face), typography = if (sizes.box < LARGE_FACE_BOX_DP) Typography.TITLE_MEDIUM else Typography.TITLE_LARGE,
                color = colorScheme.onSurface, scalable = false
            )
        }
        val marked = (figure as? TodayTileLook.Count)?.marked == true || (figure as? TodayTileLook.Mood)?.marked == true
        val label = text(LayoutString(figure.label), typography = Typography.LABEL_SMALL, color = colorScheme.onSurfaceVariant, maxLines = 1)
        val click = if (figure is TodayTileLook.Mood && figure.tappable) facesClick(nonce) else openApp("today_${figure.label}_$nonce")
        return box(
            column(value, labelled(label, marked)),
            width = expand(),
            height = expand(),
            modifier = LayoutModifier.contentDescription(figure.description).background(colorScheme.surfaceContainer).clip(shapes.large).clickable(click)
        )
    }

    /** "3/7" in its ring. */
    private fun MaterialScope.ring(count: TodayTileLook.Count, sizes: TodayTileSizes): LayoutElement = box(
        circularProgressIndicator(
            staticProgress = count.progress,
            strokeWidth = TodayTileSizes.RING_STROKE,
            colors = ProgressIndicatorColors(indicatorColor = colorScheme.primary, trackColor = colorScheme.surfaceContainerHigh),
            size = dp(sizes.ring)
        ),
        text(
            LayoutString(count.text),
            typography = when (sizes.ringText(count.text.length)) {
                14f -> Typography.TITLE_SMALL
                13f -> Typography.LABEL_SMALL
                12f -> Typography.BODY_SMALL
                else -> Typography.BODY_EXTRA_SMALL
            },
            color = colorScheme.onSurface, scalable = false
        )
    )

    private fun MaterialScope.number(value: String, color: LayoutColor, sizes: TodayTileSizes): LayoutElement =
        text(LayoutString(value), typography = if (sizes.alone) Typography.TITLE_MEDIUM else Typography.TITLE_SMALL, color = color, maxLines = 1)

    /** What comes next: a task's tick, its time and its words; a tap ticks it (an event, or nothing to tick: a plain card that opens the app). */
    private fun MaterialScope.nextCard(next: TodayTileLook.Next, sizes: TodayTileSizes, nonce: String): LayoutElement {
        val words = column(
            text(LayoutString(next.caption), typography = Typography.LABEL_SMALL, color = colorScheme.onSecondaryContainer),
            text(LayoutString(next.label), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSecondaryContainer, maxLines = 1)
        )
        val tap = next.tap
        val content = if (tap != null) {
            row(drawable(R.drawable.ic_tile_task_open, "tile_task_open", TICK_DP, colorScheme.onSecondaryContainer), spacer(width = dp(TICK_GAP_DP)), words)
        } else {
            words
        }
        val description = if (tap != null) "${next.caption}: ${next.label}. Tap to tick it" else "${next.caption}: ${next.label}"
        val card = pill(content, colorScheme.secondaryContainer, tap?.let { tapClick(it, nonce) } ?: openApp("today_next_$nonce"), description, height = sizes.cardHeight)
        return box(card, width = dp(sizes.cardWidth))
    }

    /** The Mood screen on its faces, through this app's own PendingIntent (it isn't exported); a renderer that can't fire one opens the app. */
    private fun MaterialScope.facesClick(nonce: String): Clickable = protoLayoutScope.clickable(
        MoodActivity.facesIntent(this@TodayTileService),
        "today_mood_$nonce",
        ActionBuilders.launchAction(ComponentName(this@TodayTileService, MainActivity::class.java))
    )

    private companion object {
        const val TITLE_GAP_DP = 6f
        const val TICK_DP = 20f
        const val TICK_GAP_DP = 6f

        /** The boxes' sides, as a share of the screen's width. */
        const val SIDE_MARGIN = 0.085f

        /** What the face's largest size needs with its time under it. */
        const val LARGE_FACE_BOX_DP = 36f
    }
}
