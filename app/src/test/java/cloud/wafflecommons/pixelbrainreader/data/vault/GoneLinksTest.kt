package cloud.wafflecommons.pixelbrainreader.data.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [GoneLinks] (15.0's MV, the owner's R32 and R36): where a link to a gone path leads now. */
class GoneLinksTest {

    private val noMoves: (String) -> String? = { null }

    @Test
    fun `git's history wins over a note of the same name`() {
        val paths = listOf("30_Areas/Roadmap.md", "40_Archives/Plan.md")
        val moves = mapOf("00_Inbox/Plan.md" to "30_Areas/Roadmap.md")

        assertEquals("30_Areas/Roadmap.md", GoneLinks.resolve("00_Inbox/Plan", paths) { moves[it] })
        assertEquals("30_Areas/Roadmap.md", GoneLinks.resolve("00_Inbox/Plan.md", paths) { moves[it] })
    }

    @Test
    fun `a move to a path no longer listed falls back to the name`() {
        val paths = listOf("40_Archives/Plan.md")

        assertEquals("40_Archives/Plan.md", GoneLinks.resolve("00_Inbox/Plan", paths) { "30_Areas/Roadmap.md" })
    }

    @Test
    fun `without a move, the only entry of the same name, case ignored`() {
        assertEquals("30_Areas/plan.md", GoneLinks.resolve("00_Inbox/Plan", listOf("30_Areas/plan.md", "30_Areas/Other.md"), noMoves))
        // A picture keeps its own extension.
        assertEquals("assets/2026/photo.png", GoneLinks.resolve("assets/photo.png", listOf("assets/2026/photo.png"), noMoves))
        // A folder too: the only one of its name.
        assertEquals("40_Archives/App", GoneLinks.resolve("20_Projects/App", listOf("40_Archives/App", "40_Archives/App/README.md"), noMoves))
    }

    @Test
    fun `two entries of the same name, or none, lead nowhere`() {
        assertNull(GoneLinks.resolve("00_Inbox/Plan", listOf("30_Areas/Plan.md", "40_Archives/Plan.md"), noMoves))
        assertNull(GoneLinks.resolve("00_Inbox/Plan", listOf("30_Areas/Other.md"), noMoves))
        // A written .md asks for a note: a folder named Plan isn't one.
        assertNull(GoneLinks.resolve("00_Inbox/Plan.md", listOf("30_Areas/Plan"), noMoves))
    }

    @Test
    fun `a note beside a folder of its name is the one a gone link means`() {
        val paths = listOf("30_Games/Ring", "30_Games/Ring/Ring.md", "30_Games/Ring/Bosses")

        assertEquals("30_Games/Ring/Ring.md", GoneLinks.resolve("20_Old/Ring", paths, noMoves))
        // Two notes of that name still lead nowhere.
        assertNull(GoneLinks.resolve("20_Old/Ring", paths + "40_Archives/Ring.md", noMoves))
    }
}
