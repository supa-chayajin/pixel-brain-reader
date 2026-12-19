package cloud.wafflecommons.pixelbrainreader.data.brainmap

import kotlin.math.max
import kotlin.math.min

/** Map to screen on the brain map: screen = map × [scale] + offset. */
data class MapTransform(val scale: Float, val offsetX: Float, val offsetY: Float) {

    fun x(mapX: Float): Float = mapX * scale + offsetX
    fun y(mapY: Float): Float = mapY * scale + offsetY

    /** Zoomed by [factor] around the screen point ([cx], [cy]), which keeps its place on the map. */
    fun zoomedAt(factor: Float, cx: Float, cy: Float, minScale: Float, maxScale: Float): MapTransform {
        val next = (scale * factor).coerceIn(minScale, maxScale)
        val applied = next / scale
        return MapTransform(next, cx - (cx - offsetX) * applied, cy - (cy - offsetY) * applied)
    }

    fun panned(dx: Float, dy: Float): MapTransform = copy(offsetX = offsetX + dx, offsetY = offsetY + dy)

    /**
     * The same view on a screen resized from [fromWidth] × [fromHeight] to [toWidth] × [toHeight] (a
     * turn, a fold, the keyboard): the map point at the middle stays at the middle and the zoom
     * follows the width, so the same breadth of map shows. The keyboard only moves the middle, and a
     * turn there and back gives the view back exactly. Keeping the zoom cropped the map when a
     * phone-wide pane became a tablet's list pane.
     */
    fun resized(fromWidth: Float, fromHeight: Float, toWidth: Float, toHeight: Float): MapTransform {
        if (fromWidth <= 0f || toWidth <= 0f) return this
        if (fromWidth == toWidth && fromHeight == toHeight) return this
        val next = scale * (toWidth / fromWidth)
        val midX = (fromWidth / 2 - offsetX) / scale
        val midY = (fromHeight / 2 - offsetY) / scale
        return MapTransform(next, toWidth / 2 - midX * next, toHeight / 2 - midY * next)
    }
}

/** The brain map's geometry, pure: framing the notes and finding the one under a finger. */
object MapViewport {

    /** How far in a framing may zoom past the whole map's (one note found by the search). */
    const val MAX_ZOOM = 8f

    /** How far out the map may go: a quarter of the whole map's framing. */
    const val MIN_ZOOM = 0.25f

    /**
     * The transform that shows the notes [indices] of [xy] (x at 2i, y at 2i + 1) inside a
     * [width] × [height] screen with [padding] on each side, at most [maxScale]. One note alone is
     * centred at [maxScale] (or 1).
     */
    fun fit(xy: FloatArray, indices: List<Int>, width: Float, height: Float, padding: Float, maxScale: Float? = null): MapTransform {
        if (indices.isEmpty() || width <= 0f || height <= 0f) return MapTransform(1f, width / 2, height / 2)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in indices) {
            minX = min(minX, xy[2 * i])
            maxX = max(maxX, xy[2 * i])
            minY = min(minY, xy[2 * i + 1])
            maxY = max(maxY, xy[2 * i + 1])
        }
        val roomX = max(1f, width - 2 * padding)
        val roomY = max(1f, height - 2 * padding)
        val spanX = maxX - minX
        val spanY = maxY - minY
        val fitted = when {
            spanX <= 0f && spanY <= 0f -> maxScale ?: 1f
            spanX <= 0f -> roomY / spanY
            spanY <= 0f -> roomX / spanX
            else -> min(roomX / spanX, roomY / spanY)
        }.takeIf { it.isFinite() && it > 0f } ?: 1f
        val scale = if (maxScale != null) min(fitted, maxScale) else fitted
        val cx = (minX + maxX) / 2
        val cy = (minY + maxY) / 2
        return MapTransform(scale, width / 2 - cx * scale, height / 2 - cy * scale)
    }

    /**
     * [transform] as it is while note [i] shows inside the [width] × [height] screen with [margin] to
     * spare; else moved, never zoomed, to bring it to the middle on each axis where it was out (a held
     * note the card would cover).
     */
    fun revealed(xy: FloatArray, i: Int, transform: MapTransform, width: Float, height: Float, margin: Float): MapTransform {
        val x = transform.x(xy[2 * i])
        val y = transform.y(xy[2 * i + 1])
        val dx = if (x < margin || x > width - margin) width / 2 - x else 0f
        val dy = if (y < margin || y > height - margin) height / 2 - y else 0f
        return if (dx == 0f && dy == 0f) transform else transform.panned(dx, dy)
    }

    /** The note of [indices] drawn nearest the screen point ([x], [y]) within [radius] pixels, or null. */
    fun nearest(xy: FloatArray, indices: List<Int>, transform: MapTransform, x: Float, y: Float, radius: Float): Int? {
        var best: Int? = null
        var bestDistance = radius * radius
        for (i in indices) {
            val dx = transform.x(xy[2 * i]) - x
            val dy = transform.y(xy[2 * i + 1]) - y
            val d = dx * dx + dy * dy
            if (d <= bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best
    }
}
