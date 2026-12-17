package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeIcons
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeIcons
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Today tile's edge button draws the mode's icon from the watch's own drawables (14.1, WO3b), named
 * by the keys the phone stores: an icon added to the phone's list fails here until the watch has it.
 */
class ModeIconsEquivalenceTest {

    @Test
    fun `the watch draws every icon a mode can wear, by the phone's keys`() {
        assertEquals(ModeIcons.all.map { it.first }, WatchModeIcons.KEYS)
    }
}
