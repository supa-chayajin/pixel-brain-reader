package cloud.wafflecommons.pixelbrainreader.wear.tile

import kotlin.math.max
import kotlin.math.sqrt

/**
 * The Today tile's sizes in dp (15.0). Nothing is measured on a tile, so they are worked out from the round
 * screen, the owner's font size and what there is to show: the rows of boxes share what the title, the card
 * and the last line leave. Pure, for the tests.
 */
data class TodayTileSizes(
    /** How many rows of boxes fit; the last ones go when a box couldn't hold its two lines. */
    val rows: Int,
    /** A box's height. */
    val box: Float,
    /** A count's ring across; 0 when a box can't hold one. */
    val ring: Float,
    val cardWidth: Float,
    val cardHeight: Float,
    /** Under the last thing drawn. */
    val bottom: Float
) {
    /** One row has the place of two: its figures are larger. */
    val alone: Boolean get() = rows == 1

    /** The size of a count's [chars] inside the ring ("3/7" is 3), the largest that doesn't touch it; null when none fits. */
    fun ringText(chars: Int): Float? {
        val inside = ring / 2 - RING_STROKE - RING_CLEAR
        if (inside <= 0f) return null
        return RING_TEXTS.filter { alone || it <= LABEL_TEXT }.firstOrNull { size ->
            val tall = size * CAPITAL / 2
            val wide = size * (DIGIT * (chars - 1) + SLASH) / 2
            tall * tall + wide * wide <= inside * inside
        }
    }

    companion object {
        /** Between the rows, the card and the last line. */
        const val GAP = 4f
        const val RING_STROKE = 3.5f

        /** [rows] of boxes wanted over the card, and [lastLines] lines under it. */
        fun of(width: Int, height: Int, fontScale: Float, rows: Int, lastLines: Int): TodayTileSizes {
            val small = height < LARGE_SCREEN
            val line = LINE * fontScale
            val card = max(if (small) SMALL_CARD else CARD, 2 * line)
            val bottom = when {
                lastLines > 0 -> lastLineBottom(height, fontScale, lastLines)
                small -> SMALL_BOTTOM * height
                else -> BOTTOM * height
            }
            val under = bottom + if (lastLines > 0) lastLines * line + GAP else 0f
            val title = (if (small) SMALL_TITLE else TITLE) + line - LINE
            val left = height - title - card - under
            fun box(count: Int): Float = left / count - GAP

            val fitting = (rows downTo 1).firstOrNull { box(it) >= 2 * line } ?: rows.coerceAtMost(1)
            val box = if (fitting == 0) 0f else box(fitting)
            val ring = if (fitting == 1) {
                (box - RING_LABEL * fontScale - ALONE_ROOM).coerceAtMost(ALONE_RING)
            } else {
                (box - RING_LABEL * fontScale - RING_ROOM).coerceAtMost(RING)
            }
            return TodayTileSizes(
                rows = fitting,
                box = box,
                ring = if (ring < MIN_RING) 0f else ring,
                cardWidth = cardWidth(width, height, card, under),
                cardHeight = card,
                bottom = bottom
            )
        }

        /**
         * The card as wide as the round screen lets it be, [under] dp above the bottom: its ends are half
         * circles, inside the screen's while their centres are at most (its radius less theirs) from its centre.
         */
        private fun cardWidth(width: Int, height: Int, card: Float, under: Float): Float {
            val radius = height / 2f
            val end = card / 2
            val below = radius - under - end
            val half = sqrt(((radius - end) * (radius - end) - below * below).coerceAtLeast(0f)) + end
            return (2 * (half - CARD_EDGE)).coerceAtMost(CARD_SHARE * width)
        }

        /** The first of the last lines, the long one, as low as the round screen is wide enough for it. */
        private fun lastLineBottom(height: Int, fontScale: Float, lines: Int): Float {
            val radius = height / 2f
            val half = LAST_LINE_WIDTH * fontScale / 2
            val lowest = radius - sqrt(radius * radius - half * half)
            return max(lowest - LAST_LINE_FEET - (lines - 1) * LINE * fontScale, LAST_LINE_BOTTOM * height)
        }

        /** The library's own breakpoint between a 41 mm watch (204 dp) and a 45 mm one (228 dp). */
        private const val LARGE_SCREEN = 225

        /** A line of the labels and of the figures. */
        private const val LINE = 16f

        /** What `primaryLayout` keeps above: the app's icon, the title's line and their margins. */
        private const val TITLE = 55f
        private const val SMALL_TITLE = 50f

        private const val CARD = 40f
        private const val SMALL_CARD = 36f

        /** The card's widest, narrower than the boxes, and what stays between its ends and the screen's edge. */
        private const val CARD_SHARE = 0.76f
        private const val CARD_EDGE = 3f

        /** The margin under the card without a last line; the least one under a last line. */
        private const val BOTTOM = 0.135f
        private const val SMALL_BOTTOM = 0.1f
        private const val LAST_LINE_BOTTOM = 0.06f

        /** "Phone away · 14:20" at the usual font, and what its line keeps empty under the letters. */
        private const val LAST_LINE_WIDTH = 112f
        private const val LAST_LINE_FEET = 1.5f

        /** Under this a ring says less than its figure alone. A row alone holds a wider one. */
        private const val MIN_RING = 27f
        private const val RING = 34f
        private const val ALONE_RING = 46f

        /** The label under a ring, whose line may start a little inside the ring's, and what stays empty around both. */
        private const val RING_LABEL = 14f
        private const val RING_ROOM = 2f
        private const val ALONE_ROOM = 8f

        /** The library's text sizes a ring's count can take, and its letters' shares of them. */
        private val RING_TEXTS = listOf(14f, 13f, 12f, 10f)
        private const val LABEL_TEXT = 13f
        private const val RING_CLEAR = 1f
        private const val CAPITAL = 0.72f
        private const val DIGIT = 0.55f
        private const val SLASH = 0.36f
    }
}
