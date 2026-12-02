package cloud.wafflecommons.pixelbrainreader.widget

import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingWidgetLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Now playing widget's two sizes (13.6, GV4). */
class NowPlayingWidgetLayoutTest {

    @Test
    fun `249 dp is compact and 250 dp is wide`() {
        assertFalse(NowPlayingWidgetLayout.wide(NowPlayingWidgetLayout.COMPACT_WIDTH_DP))
        assertFalse(NowPlayingWidgetLayout.wide(249f))
        assertTrue(NowPlayingWidgetLayout.wide(250f))
        assertTrue(NowPlayingWidgetLayout.wide(NowPlayingWidgetLayout.WIDE_WIDTH_DP))
    }
}
