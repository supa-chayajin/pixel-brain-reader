package cloud.wafflecommons.pixelbrainreader.data.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** [MovedPaths] (15.0's MV, R36): a path after a move. */
class MovedPathsTest {

    @Test
    fun `the moved path and what is under it follow, nothing else`() {
        assertEquals("30_Areas/Plan.md", MovedPaths.follow("00_Inbox/Plan.md", "00_Inbox/Plan.md", "30_Areas/Plan.md"))
        assertEquals("40_Archives/App/notes/a.md", MovedPaths.follow("20_Projects/App/notes/a.md", "20_Projects/App", "40_Archives/App"))
        assertEquals("40_Archives/App", MovedPaths.follow("20_Projects/App", "20_Projects/App", "40_Archives/App"))
        // A sibling whose name starts the same isn't under the folder.
        assertEquals("20_Projects/App2/a.md", MovedPaths.follow("20_Projects/App2/a.md", "20_Projects/App", "40_Archives/App"))
        // A folder holding the moved one stays.
        assertEquals("20_Projects", MovedPaths.follow("20_Projects", "20_Projects/App", "40_Archives/App"))
        // A trailing slash typed in a setting is kept.
        assertEquals("25_Work/", MovedPaths.follow("21_Work/", "21_Work", "25_Work"))
    }

    @Test
    fun `a list follows in its order, each once, and is kept as it is when nothing moved`() {
        assertEquals(
            listOf("30_Areas/Plan.md", "40_Archives/Old.md"),
            MovedPaths.followAll(listOf("00_Inbox/Plan.md", "40_Archives/Old.md", "30_Areas/Plan.md"), "00_Inbox/Plan.md", "30_Areas/Plan.md")
        )
        val untouched = listOf("a.md", "a.md")
        assertSame(untouched, MovedPaths.followAll(untouched, "b.md", "c.md"))
    }

    @Test
    fun `keys follow, the moved one winning over a stale entry at its new path`() {
        val reviews = mapOf("00_Inbox/Plan.md" to 2L, "30_Areas/Plan.md" to 1L, "30_Areas/Other.md" to 3L)

        assertEquals(
            mapOf("30_Areas/Plan.md" to 2L, "30_Areas/Other.md" to 3L),
            MovedPaths.followKeys(reviews, "00_Inbox/Plan.md", "30_Areas/Plan.md")
        )
        assertSame(reviews, MovedPaths.followKeys(reviews, "x.md", "y.md"))
    }
}
