package cloud.wafflecommons.pixelbrainreader.ui.brainmap

import androidx.compose.ui.graphics.Color
import cloud.wafflecommons.pixelbrainreader.data.brainmap.BrainMap
import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapNote
import cloud.wafflecommons.pixelbrainreader.data.brainmap.ShownMaps
import cloud.wafflecommons.pixelbrainreader.ui.brainmap.BrainMapState.Phase
import cloud.wafflecommons.pixelbrainreader.ui.lifestats.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BrainMapStateTest {

    private val map = BrainMap(
        count = 2, groups = 1,
        notes = listOf(MapNote("30_Areas/A.md", 0f, 0f, 0), MapNote("00_Inbox/B.md", 1f, 1f, 0))
    )

    @Test
    fun `the pane waits for its first map, then says why one can't be drawn`() {
        assertEquals(Phase.LOADING, BrainMapState.of(null, null, drawing = true, failed = false).phase)
        assertEquals(Phase.LOADING, BrainMapState.of(null, null, drawing = false, failed = false).phase)
        assertEquals(Phase.FAILED, BrainMapState.of(null, null, drawing = false, failed = true).phase)
        assertEquals(Phase.NOTHING_INDEXED, BrainMapState.of(BrainMap(), null, drawing = false, failed = false).phase)
        assertEquals(Phase.NO_NOTES, BrainMapState.of(BrainMap(count = 40), null, drawing = false, failed = false).phase)
        assertEquals(Phase.LOADING, BrainMapState.of(map, null, drawing = false, failed = false).phase)
    }

    @Test
    fun `a map with notes shown is ready, one with all of them hidden says so`() {
        val all = ShownMaps.of(map, { true }, emptySet(), emptySet())
        val none = ShownMaps.of(map, { true }, setOf("30_Areas", "00_Inbox"), emptySet())

        val ready = BrainMapState.of(map, all, drawing = true, failed = true)
        assertEquals(Phase.READY, ready.phase)
        assertTrue(ready.drawing)
        assertEquals(false, ready.foldersOff)
        val hidden = BrainMapState.of(map, none, drawing = false, failed = false)
        assertEquals(Phase.ALL_HIDDEN, hidden.phase)
        assertTrue(hidden.foldersOff)
    }

    @Test
    fun `the groups' colours fan out from the theme's primary, readable on the map`() {
        val primary = Color(0xFF3F6CB5)
        for (background in listOf(Color(0xFFFDFBFF), Color(0xFF111318))) {
            val colors = MapColors.groups(primary, background, 12)

            assertEquals(12, colors.size)
            assertEquals(12, colors.toSet().size)
            colors.forEach { assertTrue(contrast(it, background) >= 2.95f) }
        }
        val (hue, _) = MapColors.hueAndSaturation(primary)
        val (first, _) = MapColors.hueAndSaturation(MapColors.groups(primary, Color(0xFFFDFBFF), 3)[0])
        assertTrue(abs(hue - first) < 6f)
    }

    @Test
    fun `a grey theme still gives the groups colours of their own`() {
        val colors = MapColors.groups(Color(0xFF777777), Color(0xFF111318), 4)

        assertEquals(4, colors.toSet().size)
    }

    @Test
    fun `hue and saturation read as HSL does`() {
        assertEquals(0f, MapColors.hueAndSaturation(Color.Red).first, 0.01f)
        assertEquals(120f, MapColors.hueAndSaturation(Color.Green).first, 0.01f)
        assertEquals(240f, MapColors.hueAndSaturation(Color.Blue).first, 0.01f)
        assertEquals(1f, MapColors.hueAndSaturation(Color.Blue).second, 0.01f)
        assertEquals(0f to 0f, MapColors.hueAndSaturation(Color.Gray))
    }
}
