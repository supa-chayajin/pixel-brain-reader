package cloud.wafflecommons.pixelbrainreader.widget.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/**
 * The Mood widget's measures (15.0, the owner's look of 2026-12-26), from the room the launcher gives
 * it. One row high (4×1) the [pill] fills it; in a taller room (a widget placed before 15.0 keeps its
 * two rows until it is resized) the pill stays one row high, in the middle. Each [shape] takes what a
 * fifth of the width and the pill's height leave it, its [face] half of that, raised by [lift] since an
 * emoji sits low in its line of text. Pure.
 */
data class MoodWidgetLayout(val pill: Dp, val shape: Dp, val face: Dp) {

    /** The room under the face that puts it in the middle of its shape. */
    val lift: Dp get() = face * LIFT_SHARE

    companion object {
        /** Beside the first and the last face, where the pill's round ends begin. */
        val EDGE = 8.dp

        private val MAX_PILL = 112.dp
        private val GAP = 6.dp
        private val MIN_SHAPE = 24.dp
        private val MAX_SHAPE = 76.dp

        /** A shape's share of the pill's height, and a face's of its shape: 90 dp of pill, 64 of shape, 32 of face. */
        private const val SHAPE_SHARE = 0.71f
        private const val FACE_SHARE = 0.5f
        private const val LIFT_SHARE = 0.1f

        fun of(width: Dp, height: Dp, faces: Int): MoodWidgetLayout {
            val pill = height.coerceAtMost(MAX_PILL)
            val cell = (width - EDGE * 2) / faces.coerceAtLeast(1)
            val shape = min(cell - GAP, pill * SHAPE_SHARE).coerceIn(MIN_SHAPE, MAX_SHAPE)
            return MoodWidgetLayout(pill, shape, shape * FACE_SHARE)
        }
    }
}
