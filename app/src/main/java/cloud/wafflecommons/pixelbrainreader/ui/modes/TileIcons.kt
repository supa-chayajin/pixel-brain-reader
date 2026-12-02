package cloud.wafflecommons.pixelbrainreader.ui.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.util.Log
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.createBitmap
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import kotlin.math.roundToInt

/**
 * The Mode tile's icon (13.6, E2): the vector the app shows for the mode ([ModeIcons]), drawn white
 * on clear at 24 dp, the size of the tile's own drawables. The system tints it by its alpha for the
 * tile's states, as it does those drawables. Auto-mirrored icons draw unmirrored (a tile has no
 * layout direction).
 */
object TileIcons {
    const val SIZE_DP = 24
    private const val TAG = "TileIcons"

    /** The mode's chosen icon; an unknown key falls back to the mode's default, as everywhere. */
    fun vectorFor(visibility: Visibility): ImageVector = ModeIcons.of(visibility.appearance, visibility.mode)

    fun sizePx(density: Float): Int = (SIZE_DP * density).roundToInt().coerceAtLeast(1)

    /** Every path of [vector], groups flattened (Material icons carry no group transform or clip; TileIconsTest checks). */
    fun flatPaths(vector: ImageVector): List<VectorPath> {
        val paths = mutableListOf<VectorPath>()
        fun walk(group: VectorGroup) {
            for (node in group) {
                when (node) {
                    is VectorPath -> paths.add(node)
                    is VectorGroup -> walk(node)
                }
            }
        }
        walk(vector.root)
        return paths
    }

    /** [vector] filled white on a clear [sizePx] square, each path at its own fill alpha. */
    fun bitmap(vector: ImageVector, sizePx: Int): Bitmap {
        val bitmap = createBitmap(sizePx, sizePx)
        val canvas = Canvas(bitmap)
        canvas.scale(sizePx / vector.viewportWidth, sizePx / vector.viewportHeight)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }
        flatPaths(vector).filter { it.fill != null }.forEach { node ->
            val path = node.pathData.toPath().asAndroidPath()
            path.fillType = if (node.pathFillType == PathFillType.EvenOdd) {
                android.graphics.Path.FillType.EVEN_ODD
            } else {
                android.graphics.Path.FillType.WINDING
            }
            paint.alpha = (node.fillAlpha * 255).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, paint)
        }
        return bitmap
    }

    /** Null when drawing fails: the tile keeps its own drawable for the mode. */
    fun iconFor(context: Context, visibility: Visibility): Icon? = try {
        Icon.createWithBitmap(bitmap(vectorFor(visibility), sizePx(context.resources.displayMetrics.density)))
    } catch (e: Exception) {
        Log.w(TAG, "Mode tile icon not drawn: ${e.javaClass.simpleName}")
        null
    }
}
