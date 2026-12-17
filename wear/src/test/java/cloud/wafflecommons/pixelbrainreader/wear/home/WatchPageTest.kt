package cloud.wafflecommons.pixelbrainreader.wear.home

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchPageTest {

    @Test
    fun `the pages in the owner's order, Today first`() {
        assertEquals(listOf(WatchPage.TODAY, WatchPage.MOOD, WatchPage.SESSION), WatchPage.entries)
    }

    @Test
    fun `an intent's action names its page, anything else opens on Today`() {
        assertEquals(WatchPage.SESSION, WatchPage.of(WatchPage.ACTION_SESSION))
        assertEquals(WatchPage.TODAY, WatchPage.of(WatchPage.ACTION_TODAY))
        assertEquals(WatchPage.TODAY, WatchPage.of(null))
        assertEquals(WatchPage.TODAY, WatchPage.of("android.intent.action.MAIN"))
    }
}
