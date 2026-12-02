package cloud.wafflecommons.pixelbrainreader.ui.modes

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeStyle
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Mode tile's icon (13.6, E2): the vector the app shows for the mode, with the app's fallback,
 * at the tile's 24 dp. Each icon offered in Modes settings is a plain filled shape [TileIcons] can
 * draw: its 24-unit grid, filled paths, groups that move nothing and clip nothing.
 */
class TileIconsTest {

    private fun vector(key: String): ImageVector = ModeIcons.all.toMap().getValue(key)

    private fun visibility(mode: ContextMode, icon: String? = null) = Visibility(
        mode = mode,
        appearance = ModeAppearance(styles = icon?.let { mapOf(mode to ModeStyle(icon = it)) }.orEmpty())
    )

    @Test
    fun `the tile wears the icon chosen for the mode`() {
        assertSame(vector("games"), TileIcons.vectorFor(visibility(ContextMode.PERSONAL, icon = "games")))
        assertSame(vector("code"), TileIcons.vectorFor(visibility(ContextMode.WORK, icon = "code")))
    }

    @Test
    fun `an unknown or blank key falls back to the mode's own icon`() {
        assertSame(vector("bedtime"), TileIcons.vectorFor(visibility(ContextMode.OFF, icon = "a_newer_icon")))
        assertSame(vector("home"), TileIcons.vectorFor(visibility(ContextMode.PERSONAL, icon = " ")))
        assertSame(vector("work"), TileIcons.vectorFor(visibility(ContextMode.WORK)))
    }

    @Test
    fun `24 dp at the screen's density, never nothing`() {
        assertEquals(24, TileIcons.sizePx(1f))
        assertEquals(63, TileIcons.sizePx(2.625f))
        assertEquals(84, TileIcons.sizePx(3.5f))
        assertEquals(1, TileIcons.sizePx(0f))
    }

    @Test
    fun `every icon a mode can wear is a plain filled shape on a 24-unit grid`() {
        ModeIcons.all.forEach { (key, icon) ->
            assertEquals(key, 24f, icon.viewportWidth)
            assertEquals(key, 24f, icon.viewportHeight)
            val paths = TileIcons.flatPaths(icon)
            assertTrue(key, paths.isNotEmpty())
            paths.forEach { path ->
                assertNotNull(key, path.fill)
                assertTrue(key, path.pathData.isNotEmpty())
            }
            groups(icon.root).forEach { group ->
                assertEquals(key, 0f, group.rotation)
                assertEquals(key, 1f, group.scaleX)
                assertEquals(key, 1f, group.scaleY)
                assertEquals(key, 0f, group.translationX)
                assertEquals(key, 0f, group.translationY)
                assertTrue(key, group.clipPathData.isEmpty())
            }
        }
    }

    private fun groups(group: VectorGroup): List<VectorGroup> =
        listOf(group) + group.filterIsInstance<VectorGroup>().flatMap { groups(it) }
}
