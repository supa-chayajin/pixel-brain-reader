package cloud.wafflecommons.pixelbrainreader.wear.tile

import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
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
 * The Vitals tile (14.1, WO3b; the owner's Q32, Q49, Q86): last night's sleep and today's steps in their
 * boxes, the recovery verdict on its card. What [VitalsTileLook] decides, drawn. Nothing acts in place:
 * a tap opens the app.
 */
class VitalsTileService : GlanceTileService() {

    override val tile = WatchTile.VITALS

    override fun changesAfter(glance: TileGlance): List<Instant> = VitalsTileLook.changesAfter(glance)

    override fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement {
        val look = VitalsTileLook.of(glance)
        val notice = look.notice
        if (notice != null) {
            return primaryLayout(
                titleSlot = { title(VitalsTileLook.TITLE) },
                mainSlot = { caption(notice, colorScheme.onSurface) },
                bottomSlot = look.away?.let { line -> { awayCaption(line) } }
            )
        }
        val sleep = look.sleep ?: VitalsTileLook.NOT_MEASURED
        val steps = look.steps ?: VitalsTileLook.NOT_MEASURED
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf<LayoutElement>(
                buttonGroup(height = expand()) {
                    buttonGroupItem {
                        figure(sleep, listOf("sleep"), if (look.sleep != null) "Slept $sleep last night" else "Sleep not measured", nonce)
                    }
                    buttonGroupItem {
                        figure(steps, listOfNotNull("steps", look.stepsAt),
                            if (look.steps != null) "$steps steps" + (look.stepsAt?.let { ", read $it" } ?: "") else "Steps not read", nonce)
                    }
                }
            )
            look.recovery?.let { recovery ->
                parts += spacer(height = dp(GAP_DP))
                val words = column(
                    text(LayoutString("Recovery"), typography = Typography.LABEL_SMALL, color = colorScheme.onTertiaryContainer),
                    text(LayoutString(recovery), typography = Typography.LABEL_MEDIUM, color = colorScheme.onTertiaryContainer, maxLines = 1)
                )
                parts += pill(words, colorScheme.tertiaryContainer, openApp("vitals_recovery_$nonce"), "Recovery: $recovery")
            }
            column(*parts.toTypedArray(), width = expand(), height = expand())
        }
        return primaryLayout(
            titleSlot = { title(VitalsTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = look.away?.let { line -> { awayCaption(line) } }
        )
    }

    /** A figure in its box: the value, then its label lines; a tap opens the app. */
    private fun MaterialScope.figure(value: String, labels: List<String>, description: String, nonce: String): LayoutElement {
        val lines = listOf(text(LayoutString(value), typography = Typography.TITLE_MEDIUM, color = colorScheme.onSurface)) +
            labels.map { text(LayoutString(it), typography = Typography.LABEL_SMALL, color = colorScheme.onSurfaceVariant) }
        return box(
            column(*lines.toTypedArray()),
            width = expand(),
            height = expand(),
            modifier = LayoutModifier.contentDescription(description).background(colorScheme.surfaceContainer)
                .clip(shapes.large).clickable(openApp("vitals_${labels.first()}_$nonce"))
        )
    }

    private companion object {
        const val GAP_DP = 6f
    }
}
