package cloud.wafflecommons.pixelbrainreader.widget

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.widget.ui.MoodWidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Mood widget's measures (15.0): one row, whatever room the launcher gives. */
class MoodWidgetLayoutTest {

    private fun of(width: Int, height: Int) = MoodWidgetLayout.of(width.dp, height.dp, faces = 5)

    @Test
    fun `one row high, the pill fills the row and the shapes take most of it`() {
        val fold = of(394, 90)
        assertEquals(90.dp, fold.pill)
        assertEquals(63.9f, fold.shape.value, 0.01f)
        assertEquals(fold.shape / 2, fold.face)
    }

    @Test
    fun `in two rows the pill stays one row high`() {
        assertEquals(112.dp, of(394, 195).pill)
        assertTrue(of(394, 195).shape > of(394, 90).shape)
    }

    @Test
    fun `the shapes always fit their cell and the pill, side by side with a gap`() {
        listOf(220, 250, 300, 360, 394, 500, 720).forEach { width ->
            listOf(40, 60, 76, 90, 112, 195, 240).forEach { height ->
                val layout = of(width, height)
                val cell: Dp = (width.dp - MoodWidgetLayout.EDGE * 2) / 5
                assertTrue("$width x $height: ${layout.shape} in a cell of $cell", layout.shape < cell)
                assertTrue("$width x $height: ${layout.shape} in a pill of ${layout.pill}", layout.shape < layout.pill)
                assertTrue("$width x $height: a pill of ${layout.pill}", layout.pill <= height.dp)
            }
        }
    }
}
