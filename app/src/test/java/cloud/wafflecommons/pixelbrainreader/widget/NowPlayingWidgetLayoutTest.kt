package cloud.wafflecommons.pixelbrainreader.widget

import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingWidgetLayout
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingWidgetLayout.Shape
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Now playing widget's shapes (13.6, GV4; 13.7, NP: four shapes, taller sizes). */
class NowPlayingWidgetLayoutTest {

    @Test
    fun `the width and the height each pick their half of the shape`() {
        assertEquals(Shape.POSTER, NowPlayingWidgetLayout.shapeOf(110f, 110f))
        assertEquals(Shape.POSTER, NowPlayingWidgetLayout.shapeOf(249f, 179f))
        assertEquals(Shape.ALBUM, NowPlayingWidgetLayout.shapeOf(250f, 110f))
        assertEquals(Shape.ALBUM, NowPlayingWidgetLayout.shapeOf(420f, 179f))
        assertEquals(Shape.TOWER, NowPlayingWidgetLayout.shapeOf(110f, 180f))
        assertEquals(Shape.TOWER, NowPlayingWidgetLayout.shapeOf(249f, 420f))
        assertEquals(Shape.LARGE, NowPlayingWidgetLayout.shapeOf(250f, 180f))
        assertEquals(Shape.LARGE, NowPlayingWidgetLayout.shapeOf(420f, 420f))
    }

    @Test
    fun `each declared size is a shape of its own`() {
        val shapes = NowPlayingWidgetLayout.SIZES.map { (width, height) -> NowPlayingWidgetLayout.shapeOf(width, height) }
        assertEquals(Shape.entries.toList(), shapes)
    }
}
