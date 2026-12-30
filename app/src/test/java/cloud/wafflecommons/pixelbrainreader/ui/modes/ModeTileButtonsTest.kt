package cloud.wafflecommons.pixelbrainreader.ui.modes

import androidx.compose.ui.graphics.vector.PathParser
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeStyle
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The Mode tile's buttons (15.1's QT): one for each icon a mode can wear, with that icon in it. */
class ModeTileButtonsTest {

    private fun visibility(mode: ContextMode, icon: String? = null) = Visibility(
        mode = mode,
        appearance = ModeAppearance(styles = icon?.let { mapOf(mode to ModeStyle(icon = it)) }.orEmpty())
    )

    @Test
    fun `each button holds the icon the app shows`() {
        assertEquals("a new icon needs its button: ic_tile_mode_<key>.xml", ModeIcons.all.map { it.first }.toSet(), ModeTileButtons.byKey.keys)
        ModeIcons.all.forEach { (key, vector) ->
            assertEquals(key, R.drawable::class.java.getField("ic_tile_mode_$key").getInt(null), ModeTileButtons.byKey.getValue(key))
            val file = listOf("src/main/res/drawable", "app/src/main/res/drawable").map { File(it, "ic_tile_mode_$key.xml") }.first { it.isFile }
            val paths = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("path")
            val drawn = (0 until paths.length).map { PathParser().parsePathString((paths.item(it) as Element).getAttribute("android:pathData")).toNodes() }
            assertEquals(key, TileIcons.flatPaths(vector).map { it.pathData }, drawn)
        }
    }

    @Test
    fun `the tile wears the icon chosen for the mode, or the mode's own`() {
        assertEquals(R.drawable.ic_tile_mode_games, ModeTileButtons.of(visibility(ContextMode.PERSONAL, icon = "games")))
        assertEquals(R.drawable.ic_tile_mode_work, ModeTileButtons.of(visibility(ContextMode.WORK)))
        assertEquals("a newer icon", R.drawable.ic_tile_mode_bedtime, ModeTileButtons.of(visibility(ContextMode.OFF, icon = "a_newer_icon")))
    }
}
