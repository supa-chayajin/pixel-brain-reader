package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.contrast
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * How diagrams look (15.0): the device's own colours in Mermaid's words, the note's [page] behind
 * them. [config] is what Mermaid is started with, as JSON; a diagram that sets its own theme keeps it.
 * A wallpaper can make any accent light or dark in either theme: only a role and its "on" role are sure
 * to read together, and the page checks every word once drawn ([MermaidPage]).
 */
internal data class MermaidStyle(val page: String, val text: String, val config: String) {

    /** One of the scheme's accents: a box's fill, the words on it, its line. */
    private class Accent(val soft: Color, val onSoft: Color, val strong: Color) {
        /** Between the two: seen as a line on the page, as far as [onSoft] can be read on it. */
        val mid: Color = (6 downTo 1).map { lerp(soft, strong, it * STEP) }.firstOrNull { contrast(it, onSoft) >= READABLE } ?: soft
    }

    companion object {
        private const val FONT = "sans-serif"
        private const val CORNER = 10
        private const val SCALE_COLORS = 12
        private const val GIT_COLORS = 8
        private const val FEW_COLORS = 6
        private const val STEP = 0.05f

        /** WCAG's contrast for text. */
        private const val READABLE = 4.5f

        /** How far a pie's later slices go from their accent, once round the three. */
        private val SLICE_STEPS = listOf(0f, 0.3f, 0.6f, 0.8f)

        /** C4's shapes, each drawn as a box, a store or a queue. */
        private val C4_FORMS = listOf("", "_db", "_queue")

        fun of(scheme: ColorScheme, page: Color = scheme.surface): MermaidStyle {
            val accents = listOf(
                Accent(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary),
                Accent(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.tertiary),
                Accent(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondary)
            )
            // A pie's slices: twelve shades to tell apart, each one that the page's light or dark words can be read on.
            val slices = SLICE_STEPS.flatMap { step ->
                accents.map { accent ->
                    val far = if (contrast(accent.soft, accent.strong) >= contrast(accent.soft, page)) accent.strong else page
                    val shade = lerp(accent.soft, far, step)
                    (0..20).map { lerp(shade, page, it * STEP) }
                        .first { maxOf(contrast(it, page), contrast(it, scheme.onSurface)) >= READABLE || it == page }
                }
            }
            val config = buildJsonObject {
                put("startOnLoad", false)
                put("securityLevel", "strict")
                put("suppressErrorRendering", true)
                put("theme", "base")
                put("look", "classic")
                put("fontFamily", FONT)
                putJsonObject("themeVariables") {
                    fun color(vararg names: String, value: Color) = names.forEach { put(it, value.hex()) }
                    put("darkMode", page.luminance() < 0.5f)
                    put("fontFamily", FONT)
                    put("fontSize", "16px")
                    put("radius", CORNER)
                    put("strokeWidth", 1)
                    put("dropShadow", "none")
                    put("useGradient", false)
                    put("pieOpacity", "1")
                    color("background", "edgeLabelBackground", "altSectionBkgColor", "sequenceNumberColor", value = page)
                    color("pieStrokeColor", "pieOuterStrokeColor", "rowOdd", "attributeBackgroundColorOdd", value = page)
                    color("textColor", "titleColor", "signalColor", "signalTextColor", "loopTextColor", value = scheme.onSurface)
                    color("taskTextDarkColor", "taskTextOutsideColor", "commitLabelColor", value = scheme.onSurface)
                    color("pieTitleTextColor", "pieSectionTextColor", "pieLegendTextColor", value = scheme.onSurface)
                    color("quadrantTitleFill", "quadrantPointTextFill", "quadrantXAxisTextFill", "quadrantYAxisTextFill", value = scheme.onSurface)
                    color("lineColor", "vertLineColor", "archEdgeColor", "archEdgeArrowColor", value = scheme.onSurfaceVariant)
                    color("clusterBkg", "sectionBkgColor", "sectionBkgColor2", "rowEven", value = scheme.surfaceContainerHigh)
                    color("altBackground", "excludeBkgColor", value = scheme.surfaceContainerHigh)
                    color("attributeBackgroundColorEven", "commitLabelBackground", "quadrant3Fill", value = scheme.surfaceContainerHigh)
                    color("quadrant3TextFill", value = scheme.onSurface)
                    color("clusterBorder", "gridColor", "quadrantInternalBorderStrokeFill", value = scheme.outlineVariant)
                    color("actorLineColor", "doneTaskBorderColor", "quadrantExternalBorderStrokeFill", "archGroupBorderColor", value = scheme.outline)
                    color("doneTaskBkgColor", value = scheme.surfaceContainerHighest)
                    color("critBkgColor", value = scheme.errorContainer)
                    color("critBorderColor", "todayLineColor", value = scheme.error)
                    // Boxes, actors and tasks in the first accent; notes and what is under way in the
                    // second; labels and activations in the third.
                    color("primaryColor", "mainBkg", "actorBkg", "taskBkgColor", "quadrant1Fill", value = scheme.primaryContainer)
                    color("primaryTextColor", "nodeTextColor", "actorTextColor", "classText", value = scheme.onPrimaryContainer)
                    color("taskTextColor", "taskTextLightColor", "quadrant1TextFill", value = scheme.onPrimaryContainer)
                    color("primaryBorderColor", "nodeBorder", "actorBorder", "taskBorderColor", "quadrantPointFill", value = scheme.primary)
                    color("tertiaryColor", "noteBkgColor", "activeTaskBkgColor", "tagLabelBackground", value = scheme.tertiaryContainer)
                    color("quadrant4Fill", "faceColor", value = scheme.tertiaryContainer)
                    color("tertiaryTextColor", "noteTextColor", "tagLabelColor", "quadrant4TextFill", value = scheme.onTertiaryContainer)
                    color("tertiaryBorderColor", "noteBorderColor", "activeTaskBorderColor", "tagLabelBorder", value = scheme.tertiary)
                    color("secondaryColor", "labelBoxBkgColor", "activationBkgColor", "quadrant2Fill", value = scheme.secondaryContainer)
                    color("secondaryTextColor", "labelTextColor", "quadrant2TextFill", value = scheme.onSecondaryContainer)
                    color("secondaryBorderColor", "labelBoxBorderColor", "activationBorderColor", value = scheme.secondary)
                    // The kinds that count through colours take the accents in turn.
                    repeat(SCALE_COLORS) { i ->
                        val accent = accents[i % accents.size]
                        color("cScale$i", value = accent.mid)
                        color("cScaleLabel$i", value = accent.onSoft)
                        color("cScaleInv$i", "cScalePeer$i", value = accent.strong)
                        color("pie${i + 1}", value = slices[i])
                    }
                    repeat(GIT_COLORS) { i ->
                        val accent = accents[i % accents.size]
                        color("git$i", "venn${i + 1}", value = accent.strong)
                        color("gitInv$i", "fillType$i", value = accent.soft)
                        color("gitBranchLabel$i", value = page)
                    }
                    repeat(FEW_COLORS) { i -> color("actor$i", value = accents[i % accents.size].strong) }
                    putJsonObject("xyChart") {
                        fun chart(vararg names: String, value: Color) = names.forEach { put(it, value.hex()) }
                        chart("backgroundColor", value = page)
                        chart("titleColor", "xAxisLabelColor", "xAxisTitleColor", "yAxisLabelColor", "yAxisTitleColor", value = scheme.onSurface)
                        chart("xAxisTickColor", "xAxisLineColor", "yAxisTickColor", "yAxisLineColor", value = scheme.outline)
                        put("plotColorPalette", (accents.map { it.strong } + scheme.outline).joinToString(",") { it.hex() })
                    }
                    putJsonObject("packet") {
                        fun packet(vararg names: String, value: Color) = names.forEach { put(it, value.hex()) }
                        packet("startByteColor", "endByteColor", "titleColor", value = scheme.onSurface)
                        packet("blockFillColor", value = scheme.primaryContainer)
                        packet("labelColor", value = scheme.onPrimaryContainer)
                        packet("blockStrokeColor", value = scheme.primary)
                    }
                }
                // Rounded boxes, no shadows, and the lines Mermaid leaves in fixed colours.
                put(
                    "themeCSS",
                    ".node rect,.cluster rect,rect.actor,rect.note,.labelBox,.task{rx:${CORNER}px;ry:${CORNER}px}" +
                        ".node rect,.node polygon,.node path,.node circle,.cluster rect,rect.actor{filter:none!important}" +
                        ".grid .tick line{stroke:${scheme.outlineVariant.hex()}}" +
                        ".edgeLabel rect{fill:${page.hex()};opacity:1}" +
                        ".edgeLabel p,.edgeLabel span,.edgeLabel .label{background-color:${page.hex()}}" +
                        // A timeline's events, brightened past what their words can take.
                        ".eventWrapper{filter:none}" +
                        // A Kanban's columns, as the app's own boards.
                        ".sections .cluster rect{fill:${scheme.surfaceContainerHigh.hex()}!important;stroke:${scheme.outlineVariant.hex()}!important}" +
                        // A Sankey's nodes, the only ones with an x of their own.
                        accents.withIndex().joinToString("") { (i, a) -> ".node[x]:nth-child(3n+${i + 1}) rect{fill:${a.strong.hex()}}" } +
                        // C4's lines, and an architecture's icons: fixed colours in the script.
                        "[stroke=\"#444444\"]{stroke:${scheme.onSurfaceVariant.hex()}}" +
                        "svg rect[style*=\"#087ebf\"]{fill:${scheme.primaryContainer.hex()}!important}" +
                        "svg [style*=\"fill: #fff\"]{fill:${scheme.onPrimaryContainer.hex()}!important}" +
                        "svg [style*=\"stroke: #fff\"]{stroke:${scheme.onPrimaryContainer.hex()}!important}"
                )
                putJsonObject("sankey") { put("linkColor", scheme.outline.hex()) }
                putJsonObject("c4") {
                    val kinds = listOf("person", "system", "container", "component").zip(
                        accents.map { it.soft to it.strong } + (scheme.surfaceContainerHighest to scheme.outline)
                    )
                    for ((kind, colors) in kinds) for (form in C4_FORMS) {
                        put("$kind${form}_bg_color", colors.first.hex())
                        put("$kind${form}_border_color", colors.second.hex())
                        put("external_$kind${form}_bg_color", scheme.surfaceContainerHigh.hex())
                        put("external_$kind${form}_border_color", scheme.outline.hex())
                    }
                }
                // Narrower than Mermaid's own: three actors fit a phone.
                putJsonObject("sequence") {
                    put("diagramMarginX", 8)
                    put("actorMargin", 36)
                    put("width", 132)
                }
                putJsonObject("gantt") {
                    put("fontSize", 13)
                    put("sectionFontSize", 13)
                    put("barHeight", 26)
                    put("axisFormat", "%d %b")
                }
                putJsonObject("journey") {
                    put("titleFontFamily", FONT)
                    put("taskFontFamily", FONT)
                }
            }
            // In a page's script the JSON stands as code: no "<" may close it.
            return MermaidStyle(page.hex(), scheme.onSurface.hex(), config.toString().replace("<", "\\u003c"))
        }

        private fun Color.hex(): String = "#" + Integer.toHexString(toArgb() and 0xFFFFFF).padStart(6, '0')
    }
}
