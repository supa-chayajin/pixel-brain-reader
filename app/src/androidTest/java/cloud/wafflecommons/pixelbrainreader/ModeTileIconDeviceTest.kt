package cloud.wafflecommons.pixelbrainreader

import android.graphics.Color
import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeIcons
import cloud.wafflecommons.pixelbrainreader.ui.modes.TileIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Mode tile's icon on a device (13.6, E2): each icon a mode can wear draws white on clear at
 * the tile's size, the way the system tints a tile's icon by its alpha, and the tile gets a bitmap
 * icon for every mode. No tile, no app state is touched. Emulator only.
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
    fun theTileGetsABitmapIconInEveryMode() {
        ContextMode.entries.forEach { mode ->
            val icon = TileIcons.iconFor(context, Visibility(mode = mode))
            assertNotNull(mode.name, icon)
            assertEquals(mode.name, Icon.TYPE_BITMAP, icon!!.type)
        }
    }
}
