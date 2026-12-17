package cloud.wafflecommons.pixelbrainreader.wear.tile

import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.types.LayoutString
import java.time.Instant

/**
 * The Work tile (14.1, WO3b; the owner's Q32 and Q86): the next meeting and the next action, in Work
 * mode only. What [WorkTileLook] decides, drawn; its timeline moves on at each meeting's start and at
 * the mode's end. Nothing acts in place: a tap opens the app.
 */
class WorkTileService : GlanceTileService() {

    override val tile = WatchTile.WORK

    override fun changesAfter(glance: TileGlance): List<Instant> = WorkTileLook.changesAfter(glance)

    override fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement {
        val look = WorkTileLook.of(glance)
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf<LayoutElement>()
            look.meeting?.let { meeting ->
                parts += box(
                    column(
                        text(LayoutString(meeting.time), typography = Typography.DISPLAY_SMALL, color = colorScheme.primary),
                        text(LayoutString(meeting.title), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSurface, maxLines = 1)
                    ),
                    width = expand(),
                    height = dp(MEETING_DP),
                    modifier = LayoutModifier.contentDescription(meeting.description).background(colorScheme.surfaceContainer)
                        .clip(shapes.large).clickable(openApp("work_meeting_$nonce"))
                )
            }
            look.next?.let { next ->
                if (parts.isNotEmpty()) parts += spacer(height = dp(GAP_DP))
                val words = column(
                    text(LayoutString("Next action"), typography = Typography.LABEL_SMALL, color = colorScheme.onSecondaryContainer),
                    text(LayoutString(next.text), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSecondaryContainer, maxLines = 1)
                )
                parts += pill(words, colorScheme.secondaryContainer, openApp("work_next_$nonce"), "Next action: ${next.text}")
            }
            look.notice?.let { parts += caption(it, colorScheme.onSurface) }
            column(*parts.toTypedArray(), width = expand())
        }
        return primaryLayout(
            titleSlot = { title(WorkTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = look.away?.let { line -> { awayCaption(line) } }
        )
    }

    private companion object {
        const val GAP_DP = 6f
        const val MEETING_DP = 64f
    }
}
