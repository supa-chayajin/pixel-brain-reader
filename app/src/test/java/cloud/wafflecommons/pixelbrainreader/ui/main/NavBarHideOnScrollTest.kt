package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's floating bar hides while a page scrolls down and comes back as it scrolls up (13.2). */
class NavBarHideOnScrollTest {

    private val bar = NavBarHideOnScroll(thresholdPx = 24f)

    @Test
    fun `a short scroll down keeps the bar`() {
        bar.onMoved(-10f)
        assertFalse(bar.hidden)
    }

    @Test
    fun `scrolling down past the threshold hides it and scrolling back up shows it`() {
        bar.onMoved(-10f)
        bar.onMoved(-20f)
        assertTrue(bar.hidden)
        bar.onMoved(10f)
        assertTrue("a change of direction starts the count again", bar.hidden)
        bar.onMoved(20f)
        assertFalse(bar.hidden)
    }

    @Test
    fun `a new page shows it at once`() {
        bar.onMoved(-40f)
        assertTrue(bar.hidden)
        bar.show()
        assertFalse(bar.hidden)
    }

    @Test
    fun `content that doesn't move changes nothing`() {
        bar.onMoved(-40f)
        bar.onMoved(0f)
        assertTrue(bar.hidden)
    }

    @Test
    fun `a pull down where nothing can scroll shows it (15_1's BB)`() {
        bar.onMoved(-40f)

        leftUnused(10f)
        assertTrue("a small pull isn't a scroll up", bar.hidden)
        leftUnused(20f)
        assertFalse(bar.hidden)
    }

    @Test
    fun `a push at the end of a page doesn't hide it`() {
        leftUnused(-40f)
        leftUnused(-40f)
        assertFalse(bar.hidden)
    }

    @Test
    fun `a pull that starts on the page and ends past its top counts whole`() {
        bar.onMoved(-40f)

        bar.onPostScroll(consumed = Offset(0f, 14f), available = Offset(0f, 12f), source = NestedScrollSource.UserInput)

        assertFalse(bar.hidden)
    }

    /** A finger moving [dy] on a page that has nothing to scroll that way. */
    private fun leftUnused(dy: Float) {
        bar.onPostScroll(consumed = Offset.Zero, available = Offset(0f, dy), source = NestedScrollSource.UserInput)
    }
}
