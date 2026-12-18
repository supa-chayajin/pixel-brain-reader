package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove
import org.junit.Assert.assertEquals
import org.junit.Test

class PulledMovesTest {

    @Test
    fun `only renames count, the hidden folders left out`() {
        val changes = listOf(
            ChangedPath("20_Projects/App/Notes.md", "rename", "00_Inbox/Notes.md"),
            ChangedPath("00_Inbox/New.md", "add"),
            ChangedPath(".obsidian/workspace.json", "rename", ".obsidian/old.json"),
            ChangedPath("30_Areas/Gone.md", "delete")
        )
        assertEquals(listOf(PathMove("00_Inbox/Notes.md", "20_Projects/App/Notes.md")), PulledMoves.files(changes))
    }

    @Test
    fun `a folder moved whole is followed once, before the files it carries`() {
        val files = listOf(
            PathMove("20_Projects/App/README.md", "90_Archives/App/README.md"),
            PathMove("20_Projects/App/Notes/Plan.md", "90_Archives/App/Notes/Plan.md")
        )
        // 20_Projects keeps its other projects; 20_Projects/App is gone.
        val moves = PulledMoves.toFollow(files) { it == "20_Projects" }

        assertEquals(listOf(PathMove("20_Projects/App", "90_Archives/App")), moves)
    }

    @Test
    fun `a renamed folder is followed whole, a note filed elsewhere as a file`() {
        val files = listOf(
            PathMove("20_Projects/App/README.md", "20_Projects/Garden/README.md"),
            PathMove("00_Inbox/Idea.md", "20_Projects/Garden/Idea.md")
        )
        val moves = PulledMoves.toFollow(files) { it == "00_Inbox" || it == "20_Projects" }

        assertEquals(
            listOf(PathMove("20_Projects/App", "20_Projects/Garden"), PathMove("00_Inbox/Idea.md", "20_Projects/Garden/Idea.md")),
            moves
        )
    }

    @Test
    fun `a folder that still holds a file moved nothing whole`() {
        val files = listOf(PathMove("30_Areas/Home/Plan.md", "30_Areas/Home/Archive/Plan.md"))

        assertEquals(files, PulledMoves.toFollow(files) { true })
    }

    @Test
    fun `a folder moved into another one is followed whole`() {
        val files = listOf(PathMove("Recipes/Soup.md", "30_Areas/Recipes/Soup.md"))

        assertEquals(listOf(PathMove("Recipes", "30_Areas/Recipes")), PulledMoves.toFollow(files) { it != "Recipes" })
    }

    @Test
    fun `a rename inside one folder pairs no folder`() {
        assertEquals(emptyList<PathMove>(), PulledMoves.folderPairs(PathMove("00_Inbox/a.md", "00_Inbox/b.md")))
        assertEquals(emptyList<PathMove>(), PulledMoves.folderPairs(PathMove("a.md", "00_Inbox/a.md")))
    }

    @Test
    fun `the pairs go up while the folders' names agree`() {
        assertEquals(
            listOf(
                PathMove("20_Projects", "90_Archives"),
                PathMove("20_Projects/App", "90_Archives/App"),
                PathMove("20_Projects/App/Notes", "90_Archives/App/Notes")
            ),
            PulledMoves.folderPairs(PathMove("20_Projects/App/Notes/Plan.md", "90_Archives/App/Notes/Plan.md"))
        )
    }
}
