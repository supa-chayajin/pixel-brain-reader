package cloud.wafflecommons.pixelbrainreader.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 15.0's MV: a moved note keeps its life; deletes, reused paths and out-of-order times. */
class FileHistoryBuilderTest {

    @Test
    fun `a rename carries the note's life to its new path`() {
        val history = FileHistoryBuilder().apply {
            add("00_Inbox/Idea.md", 1_000)
            modify("00_Inbox/Idea.md", 2_000)
            rename("00_Inbox/Idea.md", "30_Areas/Idea.md", 3_000, bodyChanged = false)
        }.build()

        assertEquals(1_000L, history.firstSeen["30_Areas/Idea.md"])
        assertEquals(2_000L, history.lastChanged["30_Areas/Idea.md"]) // a plain move is no edit
        assertEquals(3, history.changes["30_Areas/Idea.md"]) // the move is one commit of its life
        assertEquals(FileMove("00_Inbox/Idea.md", 3_000), history.moved["30_Areas/Idea.md"])
        assertFalse("00_Inbox/Idea.md" in history.lastChanged)
        assertFalse("00_Inbox/Idea.md" in history.firstSeen)
    }

    @Test
    fun `a move that changes the body is an edit`() {
        val history = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            rename("a.md", "b.md", 3_000, bodyChanged = true)
        }.build()

        assertEquals(3_000L, history.lastChanged["b.md"])
        assertEquals(1_000L, history.firstSeen["b.md"])
    }

    @Test
    fun `only the body counts, never the frontmatter alone`() {
        val before = "---\nstatus: inbox\ntags: [idea]\n---\n# Idea\n\nThe text.\n"
        assertFalse(FileHistoryBuilder.bodyChanged(before, "---\nstatus: filed\ntags: [idea, work]\n---\n# Idea\n\nThe text.\n"))
        assertTrue(FileHistoryBuilder.bodyChanged(before, "---\nstatus: inbox\ntags: [idea]\n---\n# Idea\n\nThe text, edited.\n"))
        assertFalse(FileHistoryBuilder.bodyChanged("# No frontmatter\n", "# No frontmatter\n"))
        assertTrue(FileHistoryBuilder.bodyChanged("# No frontmatter\n", "# No frontmatter, edited\n"))
    }

    @Test
    fun `a deleted path that comes back starts a life of its own`() {
        val builder = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            modify("a.md", 2_000)
            delete("a.md", 3_000)
        }
        val gone = builder.build()
        assertEquals(3_000L, gone.lastChanged["a.md"]) // the delete stays its last change, as before 15.0
        assertTrue("a.md" in gone.deleted)

        builder.add("a.md", 5_000)
        val back = builder.build()
        assertEquals(5_000L, back.firstSeen["a.md"])
        assertEquals(1, back.changes["a.md"])
        assertFalse("a.md" in back.deleted)
    }

    @Test
    fun `a chain of moves is followed from any former path`() {
        val history = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            rename("a.md", "b.md", 2_000, bodyChanged = false)
            rename("b.md", "c/d.md", 3_000, bodyChanged = false)
        }.build()

        assertEquals(listOf("a.md", "b.md"), history.formerPaths["c/d.md"])
        assertEquals(FileMove("b.md", 3_000), history.moved["c/d.md"])
        assertEquals("c/d.md", history.movedTo("a.md"))
        assertEquals("c/d.md", history.movedTo("b.md"))
        assertEquals(3, history.changes["c/d.md"])
        assertNull(history.movedTo("c/d.md"))
    }

    @Test
    fun `a move onto a deleted path starts afresh, onto a live one keeps both lives`() {
        val ontoDeleted = FileHistoryBuilder().apply {
            add("old.md", 1_000)
            delete("old.md", 2_000)
            add("a.md", 3_000)
            rename("a.md", "old.md", 4_000, bodyChanged = false)
        }.build()
        assertEquals(3_000L, ontoDeleted.firstSeen["old.md"])
        assertEquals(2, ontoDeleted.changes["old.md"])
        assertFalse("old.md" in ontoDeleted.deleted)

        // A merge: one side edited the old path, the other moved it; both lives end under the new one.
        val merged = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            add("b.md", 2_000)
            rename("a.md", "b.md", 3_000, bodyChanged = false)
        }.build()
        assertEquals(1_000L, merged.firstSeen["b.md"])
        assertEquals(3, merged.changes["b.md"])
    }

    @Test
    fun `a move whose old path has no record starts at the move`() {
        // Its earlier life lies behind a shallow clone's boundary until the history arrives.
        val history = FileHistoryBuilder().apply { rename("a.md", "b.md", 5_000, bodyChanged = false) }.build()

        assertEquals(5_000L, history.firstSeen["b.md"])
        assertEquals(5_000L, history.lastChanged["b.md"])
        assertEquals(1, history.changes["b.md"])
        assertEquals("b.md", history.movedTo("a.md"))
    }

    @Test
    fun `the latest author time is the last change, whatever the order`() {
        // A rebase keeps author times: a commit written earlier can be applied later.
        val history = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            modify("a.md", 3_000)
            modify("a.md", 2_000)
        }.build()

        assertEquals(3_000L, history.lastChanged["a.md"])
        assertEquals(1_000L, history.firstSeen["a.md"])
        assertEquals(3, history.changes["a.md"])
    }

    @Test
    fun `nothing is followed to a file that is gone or claimed twice`() {
        val gone = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            rename("a.md", "b.md", 2_000, bodyChanged = false)
            delete("b.md", 3_000)
        }.build()
        assertNull(gone.movedTo("a.md"))

        val twice = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            rename("a.md", "b.md", 2_000, bodyChanged = false)
            add("a.md", 3_000)
            rename("a.md", "c.md", 4_000, bodyChanged = false)
        }.build()
        assertNull(twice.movedTo("a.md"))
    }

    @Test
    fun `a seed carries on, a copy is a new file`() {
        val seed = FileHistoryBuilder().apply {
            add("a.md", 1_000)
            rename("a.md", "b.md", 2_000, bodyChanged = false)
        }.build()

        val history = FileHistoryBuilder(seed).apply {
            modify("b.md", 4_000)
            copy("c.md", 5_000)
        }.build()

        assertEquals(1_000L, history.firstSeen["b.md"])
        assertEquals(4_000L, history.lastChanged["b.md"])
        assertEquals(3, history.changes["b.md"])
        assertEquals(listOf("a.md"), history.formerPaths["b.md"])
        assertEquals(5_000L, history.firstSeen["c.md"])
        assertNull(history.moved["c.md"])
    }

    @Test
    fun `an edit a merge brings in after the other side's move lands on the moved note`() {
        // Walked oldest first: a desktop moved a to b at 10 s, the phone edited a at 10.5 s, the merge kept b.
        val builder = FileHistoryBuilder()
        builder.add("a.md", 1_000)
        builder.rename("a.md", "b.md", 10_000, bodyChanged = false)
        builder.modify("a.md", 10_500)
        val history = builder.build()

        assertNull(history.lastChanged["a.md"])
        assertNull(history.firstSeen["a.md"])
        assertEquals(10_500L, history.lastChanged["b.md"])
        assertEquals(1_000L, history.firstSeen["b.md"])
        assertEquals(3, history.changes["b.md"])
        assertEquals("b.md", history.movedTo("a.md"))
    }

    @Test
    fun `a path with a record of its own keeps its edits, and two heirs claim none`() {
        val reused = FileHistoryBuilder()
        reused.add("a.md", 1_000)
        reused.rename("a.md", "b.md", 2_000, bodyChanged = false)
        reused.add("a.md", 3_000) // a new note at the old path
        reused.modify("a.md", 4_000)
        val history = reused.build()
        assertEquals(4_000L, history.lastChanged["a.md"])
        assertEquals(1_000L, history.lastChanged["b.md"]) // the move alone is no edit (R33)

        val split = FileHistoryBuilder(
            FileHistory(formerPaths = mapOf("b.md" to listOf("a.md"), "c.md" to listOf("a.md")))
        )
        split.modify("a.md", 5_000)
        assertEquals(5_000L, split.build().lastChanged["a.md"])
    }
}
