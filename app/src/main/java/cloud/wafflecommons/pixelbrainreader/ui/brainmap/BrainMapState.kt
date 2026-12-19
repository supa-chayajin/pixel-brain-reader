package cloud.wafflecommons.pixelbrainreader.ui.brainmap

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import cloud.wafflecommons.pixelbrainreader.data.brainmap.BrainMap
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ShownMap
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.readableOn
import kotlin.math.abs

/** What the brain map's pane shows (15.0's BM). */
data class BrainMapState(
    val phase: Phase = Phase.LOADING,
    /** A map is being drawn (again) behind the one shown. */
    val drawing: Boolean = false,
    val shown: ShownMap? = null,
    /** A folder chip is off. */
    val foldersOff: Boolean = false
) {
    enum class Phase { LOADING, NOTHING_INDEXED, NO_NOTES, ALL_HIDDEN, FAILED, READY }

    companion object {
        /** [shown] = [map] through the mode and the chips, worked out apart (it changes less often). */
        fun of(map: BrainMap?, shown: ShownMap?, drawing: Boolean, failed: Boolean): BrainMapState = when {
            map == null -> BrainMapState(if (failed && !drawing) Phase.FAILED else Phase.LOADING, drawing)
            map.notes.isEmpty() -> BrainMapState(if (map.count == 0) Phase.NOTHING_INDEXED else Phase.NO_NOTES, drawing)
            shown == null -> BrainMapState(Phase.LOADING, drawing)
            else -> BrainMapState(
                phase = if (shown.size == 0) Phase.ALL_HIDDEN else Phase.READY,
                drawing = drawing,
                shown = shown,
                foldersOff = shown.folders.any { !it.shown }
            )
        }
    }
}

/** What the map's view does when its drawing or the words typed change (15.0's BM). */
enum class MapReframe {
    /** The view stays as it is. */
    KEEP,

    /** The whole map is framed. */
    WHOLE,

    /** The notes the words found are framed. */
    MATCHES;

    companion object {
        /**
         * The words typed: none frames the whole map, others what they find, and words that find
         * nothing leave the view alone. A new drawing: the first is framed whole; a redraw, laid
         * over the last map from its places, keeps the view unless it still showed the whole map
         * untouched (while the indexer works, every return to the map redraws it, and a zoom was
         * lost each time: seen on the tablet, 19 December).
         */
        fun on(firstDrawing: Boolean, wordsChanged: Boolean, showsWhole: Boolean, searching: Boolean, found: Boolean): MapReframe = when {
            !firstDrawing && !wordsChanged && !showsWhole -> KEEP
            searching && found -> MATCHES
            !searching || !wordsChanged -> WHOLE
            else -> KEEP
        }
    }
}

/**
 * The groups' colours: hues fanned out from the theme's primary by the golden angle, at one
 * lightness for the theme, each nudged to 3:1 against the map's [background]. Never a fixed colour:
 * the wallpaper and the system's dark theme lead.
 */
internal object MapColors {

    private const val GOLDEN_ANGLE = 137.50777f

    fun groups(primary: Color, background: Color, count: Int): List<Color> {
        val (hue, saturation) = hueAndSaturation(primary)
        val lightness = if (background.luminance() < 0.5f) 0.72f else 0.42f
        val s = saturation.coerceIn(0.45f, 0.85f)
        return List(count.coerceAtLeast(1)) { i ->
            readableOn(Color.hsl((hue + i * GOLDEN_ANGLE) % 360f, s, lightness), background)
        }
    }

    /** [color]'s hue (0…360) and HSL saturation (0…1). */
    internal fun hueAndSaturation(color: Color): Pair<Float, Float> {
        val r = color.red
        val g = color.green
        val b = color.blue
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        if (d <= 0f) return 0f to 0f
        val l = (max + min) / 2
        val s = d / (1f - abs(2 * l - 1f))
        val h = when (max) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return ((h + 360f) % 360f) to s.coerceIn(0f, 1f)
    }
}
