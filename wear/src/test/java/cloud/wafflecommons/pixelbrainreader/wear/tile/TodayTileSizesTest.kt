package cloud.wafflecommons.pixelbrainreader.wear.tile

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Today tile on every watch it can meet: nothing cut by the round screen, nothing over anything else. */
class TodayTileSizesTest {

    /** A 41 mm watch, a 45 mm one, the emulator's. */
    private val screens = listOf(204, 228, 240)
    private val fonts = listOf(0.94f, 1f, 1.06f, 1.12f, 1.18f, 1.24f)

    private fun every(check: (Int, Float, Int, Int, TodayTileSizes) -> Unit) {
        for (screen in screens) for (font in fonts) for (rows in 0..2) for (lines in 0..2) {
            check(screen, font, rows, lines, TodayTileSizes.of(screen, screen, font, rows, lines))
        }
    }

    @Test
    fun `the card's ends stay inside the round screen`() = every { screen, font, _, lines, sizes ->
        val end = sizes.cardHeight / 2
        val under = sizes.bottom + if (lines > 0) lines * 16f * font + TodayTileSizes.GAP else 0f
        val below = screen / 2f - under - end
        val furthest = hypot(sizes.cardWidth / 2 - end, below) + end

        assertTrue("$screen dp, font $font, $lines lines: $furthest", furthest < screen / 2f)
    }

    @Test
    fun `the long last line's ends stay inside the round screen`() = every { screen, font, _, lines, sizes ->
        if (lines == 0) return@every
        val feet = screen / 2f - sizes.bottom - (lines - 1) * 16f * font - 1.5f

        assertTrue("$screen dp, font $font, $lines lines", hypot(112f * font / 2, feet) <= screen / 2f + 0.01f)
    }

    @Test
    fun `the rows, the card and the last lines share the height`() = every { screen, font, _, lines, sizes ->
        val title = (if (screen < 225) 50f else 55f) + 16f * (font - 1)
        val under = sizes.bottom + if (lines > 0) lines * 16f * font + TodayTileSizes.GAP else 0f
        val used = title + sizes.rows * (sizes.box + TodayTileSizes.GAP) + sizes.cardHeight + under

        assertTrue("$screen dp, font $font, $lines lines: $used", used <= screen + 0.01f)
    }

    @Test
    fun `a box holds its figure and its label, or its row goes`() = every { screen, font, rows, lines, sizes ->
        assertTrue(sizes.rows <= rows)
        if (rows > 0) assertTrue("$screen dp, font $font, $rows rows, $lines lines: ${sizes.box}", sizes.rows > 0 && sizes.box >= 2 * 16f * font)
    }

    @Test
    fun `both rows and their rings on the watches at the usual font`() {
        for (screen in screens) {
            val sizes = TodayTileSizes.of(screen, screen, 1f, rows = 2, lastLines = 0)

            assertEquals("$screen dp", 2, sizes.rows)
            assertTrue("$screen dp: ${sizes.ring}", sizes.ring >= 27f && sizes.ringText(3) != null)
        }
        assertEquals(2, TodayTileSizes.of(204, 204, 1f, rows = 2, lastLines = 1).rows)
        assertEquals(2, TodayTileSizes.of(228, 228, 1f, rows = 2, lastLines = 2).rows)
    }

    @Test
    fun `a 41 mm watch keeps one row over two lines`() {
        val sizes = TodayTileSizes.of(204, 204, 1f, rows = 2, lastLines = 2)

        assertEquals(1, sizes.rows)
        assertTrue(sizes.alone && sizes.ring > 34f)
    }

    @Test
    fun `a count is written as large as its ring lets it be, then without one`() {
        assertEquals(12f, TodayTileSizes.of(228, 228, 1f, rows = 2, lastLines = 1).ringText(3))
        val two = TodayTileSizes.of(240, 240, 1f, rows = 2, lastLines = 0)
        val one = TodayTileSizes.of(240, 240, 1f, rows = 1, lastLines = 0)

        assertEquals(13f, two.ringText(3))
        assertEquals(10f, two.ringText(4))
        assertNull(two.ringText(5))
        assertEquals(13f, one.ringText(5))
    }
}
