package cloud.wafflecommons.pixelbrainreader

import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeIcons
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeTileButtons
import cloud.wafflecommons.pixelbrainreader.ui.modes.TileIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The modes' icons on a device (13.6, E2): each one a mode can wear draws white on clear, the way the widgets
 * tint it, and its button (15.1's QT) draws around it, past the room Android gives a tile's icon. No tile,
 * no app state is touched. Emulator only.
 */
@RunWith(AndroidJUnit4::class)
class ModeTileIconDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val size = TileIcons.sizePx(context.resources.displayMetrics.density)

    @Test
    fun everyIconAModeCanWearDrawsWhiteOnClear() {
        ModeIcons.all.forEach { (key, vector) ->
            val bitmap = TileIcons.bitmap(vector, size)
            assertEquals(key, size, bitmap.width)
            assertEquals(key, size, bitmap.height)
            val pixels = IntArray(size * size)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            val opaque = pixels.filter { Color.alpha(it) == 0xFF }
            // A shape, not a dot: more than a row of solid pixels, and clear around it.
            assertTrue("$key: ${opaque.size} solid pixels", opaque.size > size)
            assertTrue(key, pixels.any { Color.alpha(it) == 0 })
            assertTrue(key, opaque.all { it == Color.WHITE })
            bitmap.recycle()
        }
    }

    @Test
    fun everyModesButtonDrawsItsIconAndGoesPastItsRoom() {
        ModeTileButtons.byKey.forEach { (key, id) ->
            // The room Android gives a tile's icon, in the middle of a picture twice as wide.
            val picture = createBitmap(size * 2, size * 2)
            val button = checkNotNull(context.getDrawable(id)) { key }
            button.setBounds(size / 2, size / 2, size / 2 + size, size / 2 + size)
            button.draw(Canvas(picture))
            val pixels = IntArray(size * size * 4)
            picture.getPixels(pixels, 0, size * 2, 0, 0, size * 2, size * 2)
            assertTrue("$key: no icon", pixels.count { Color.alpha(it) == 0xFF } > size)
            assertTrue("$key: no button beside its room", Color.alpha(picture.getPixel(size / 4, size)) in 1..0x80)
            assertEquals("$key: clear in the corner, the button is round", 0, Color.alpha(picture.getPixel(0, 0)))
            picture.recycle()
        }
    }
}
