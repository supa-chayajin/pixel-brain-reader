package cloud.wafflecommons.pixelbrainreader.wear.tile

import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.row
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.ProgressIndicatorColors
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.circularProgressIndicator
import androidx.wear.protolayout.material3.ButtonDefaults.filledButtonColors
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.LayoutString
import cloud.wafflecommons.pixelbrainreader.wear.R

/**
 * The Today tile (14.1, WO3b; the owner's Q32 and Q86): today's tasks and habits with their rings, the
 * next task (a tap on its card ticks it), the mode on the edge button (a tap moves to the next mode),
 * the phone-away line. What [TodayTileLook] decides, drawn.
 */
class TodayTileService : GlanceTileService() {

    override val tile = WatchTile.TODAY

    override fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement {
        val look = TodayTileLook.of(glance)
        val tasks = look.tasks
        val habits = look.habits
        val next = look.next
        if (tasks == null || habits == null || next == null) {
            return primaryLayout(
                titleSlot = { title(TodayTileLook.TITLE) },
                mainSlot = { column(*listOfNotNull(caption(look.notice.orEmpty(), colorScheme.onSurface), look.away?.let { caption(it) }).toTypedArray()) }
            )
        }
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf<LayoutElement>(
                buttonGroup(height = expand()) {
                    buttonGroupItem { count(tasks, nonce) }
                    buttonGroupItem { count(habits, nonce) }
                },
                spacer(height = dp(GAP_DP)),
                nextCard(next, nonce)
            )
            look.away?.let { parts += caption(it) }
            column(*parts.toTypedArray(), width = expand(), height = expand())
        }
        val mode = look.mode
        return primaryLayout(
            titleSlot = { title(TodayTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = when {
                mode != null -> ({ modeButton(mode, nonce) })
                look.notice != null -> ({ caption(look.notice) })
                else -> null
            }
        )
    }

    /** A count in its box: the ring, "3/7" inside, its label under it (and the mark while a tap on it waits); a tap opens the app. */
    private fun MaterialScope.count(count: TodayTileLook.Count, nonce: String): LayoutElement {
        val ring = box(
            circularProgressIndicator(
                staticProgress = count.progress,
                strokeWidth = RING_STROKE_DP,
                colors = ProgressIndicatorColors(indicatorColor = colorScheme.primary, trackColor = colorScheme.surfaceContainerHigh),
                size = dp(RING_DP)
            ),
            text(LayoutString(count.text), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSurface)
        )
        val label = text(LayoutString(count.label), typography = Typography.LABEL_SMALL, color = colorScheme.onSurfaceVariant)
        return box(
            column(ring, spacer(height = dp(2f)), labelled(label, count.marked)),
            width = expand(),
            height = expand(),
            modifier = LayoutModifier.contentDescription(count.description).background(colorScheme.surfaceContainer)
                .clip(shapes.large).clickable(openApp("today_${count.label}_$nonce"))
        )
    }

    /** The next task's card: its tick, "Next" and the task; a tap ticks it (nothing to tick: a plain card). */
    private fun MaterialScope.nextCard(next: TodayTileLook.Next, nonce: String): LayoutElement {
        val words = column(
            text(LayoutString(next.caption), typography = Typography.LABEL_SMALL, color = colorScheme.onSecondaryContainer),
            text(LayoutString(next.label), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSecondaryContainer, maxLines = 1)
        )
        val tap = next.tap
        val content = if (tap != null) {
            row(drawable(R.drawable.ic_tile_task_open, "tile_task_open", TICK_DP, colorScheme.onSecondaryContainer), spacer(width = dp(8f)), words)
        } else {
            words
        }
        val description = if (tap != null) "${next.caption}: ${next.label}. Tap to tick it" else "${next.caption}: ${next.label}"
        return pill(content, colorScheme.secondaryContainer, tap?.let { tapClick(it, nonce) } ?: openApp("today_next_$nonce"), description)
    }

    /** The edge button: the mode's icon and name, the cycle sign, the mark while a change waits. */
    private fun MaterialScope.modeButton(mode: TodayTileLook.Mode, nonce: String): LayoutElement {
        val colors = filledButtonColors()
        val tap = mode.tap
        return textEdgeButton(
            onClick = if (tap != null) tapClick(tap, nonce) else openApp("today_mode_$nonce"),
            colors = colors,
            modifier = LayoutModifier.contentDescription(mode.description)
        ) {
            val parts = mutableListOf<LayoutElement>()
            ModeIconRes.of(mode.icon)?.let { icon ->
                parts += drawable(icon, "mode_${mode.icon}", MODE_ICON_DP, colors.labelColor)
                parts += spacer(width = dp(4f))
            }
            parts += text(LayoutString(mode.label), color = colors.labelColor)
            parts += spacer(width = dp(4f))
            parts += drawable(R.drawable.ic_tile_cycle, "tile_cycle", CYCLE_DP, colors.labelColor)
            if (mode.marked) {
                parts += spacer(width = dp(4f))
                parts += waitingMark(colors.labelColor, CYCLE_DP)
            }
            row(*parts.toTypedArray())
        }
    }

    private companion object {
        const val GAP_DP = 6f
        const val RING_DP = 34f
        const val RING_STROKE_DP = 4f
        const val TICK_DP = 22f
        const val MODE_ICON_DP = 18f
        const val CYCLE_DP = 16f
    }
}
