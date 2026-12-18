package cloud.wafflecommons.pixelbrainreader.data.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 15.0's MV: a note's links follow the files a move takes elsewhere (the owner's R29). */
class LinkRewriteTest {

    private val vault = listOf(
        "00_Inbox/Plan.md",
        "20_Projects/App/Notes.md",
        "20_Projects/App/Design.md",
        "20_Projects/Other/Design.md",
        "30_Areas/Health.md",
        "assets/photo.png"
    )

    private fun rewrite(content: String, vararg moves: Pair<String, String>): String? {
        val list = moves.map { (from, to) -> PathMove(from, to) }
        val after = vault - list.map { it.from }.toSet() + list.map { it.to }
        return LinkRewrite.rewrite(content, list, vault, after)?.content
    }

    @Test
    fun `a path link names the new path, its alias, heading and block kept`() {
        val move = "00_Inbox/Plan.md" to "30_Areas/Plan.md"
        assertEquals("See [[30_Areas/Plan|the plan]].", rewrite("See [[00_Inbox/Plan|the plan]].", move))
        assertEquals("See [[30_Areas/Plan#Goals]] and [[30_Areas/Plan^b1]].", rewrite("See [[00_Inbox/Plan#Goals]] and [[00_Inbox/Plan^b1]].", move))
        assertEquals("![[30_Areas/Plan.md]]", rewrite("![[00_Inbox/Plan.md]]", move)) // .md only when written
    }

    @Test
    fun `a bare name survives a move and is left as written`() {
        assertNull(rewrite("See [[Plan]] and [[plan|it]].", "00_Inbox/Plan.md" to "30_Areas/Plan.md"))
    }

    @Test
    fun `a bare name follows a rename when the old name was the moved file's alone`() {
        val rename = "00_Inbox/Plan.md" to "00_Inbox/Roadmap.md"
        assertEquals("See [[Roadmap|the plan]] and ![[Roadmap#Goals]].", rewrite("See [[Plan|the plan]] and ![[Plan#Goals]].", rename))
        // Another file already has the new name: the full path, so the link finds the right one.
        val taken = LinkRewrite.rewrite(
            "See [[Plan]].",
            listOf(PathMove("00_Inbox/Plan.md", "00_Inbox/Health.md")),
            vault,
            vault - "00_Inbox/Plan.md" + "00_Inbox/Health.md"
        )
        assertEquals("See [[00_Inbox/Health]].", taken?.content)
        // A name two files shared: the link was ambiguous, it stays.
        assertNull(rewrite("See [[Design]].", "20_Projects/App/Design.md" to "20_Projects/App/Mockups.md"))
    }

    @Test
    fun `a suffix the new path still ends with stays, an ambiguous one too`() {
        assertNull(rewrite("[[App/Notes]]", "20_Projects/App/Notes.md" to "40_Archives/App/Notes.md"))
        assertEquals("[[30_Areas/Notes]]", rewrite("[[App/Notes]]", "20_Projects/App/Notes.md" to "30_Areas/Notes.md"))
        // A suffix two notes end with found neither alone: it stays.
        val twins = listOf("x/A/Note.md", "y/A/Note.md")
        assertNull(LinkRewrite.rewrite("[[A/Note]]", listOf(PathMove("x/A/Note.md", "z/Note.md")), twins, listOf("z/Note.md", "y/A/Note.md")))
    }

    @Test
    fun `embeds and markdown links follow, their encoding and fragment kept`() {
        assertEquals("![[pictures/photo.png]]", rewrite("![[assets/photo.png]]", "assets/photo.png" to "pictures/photo.png"))
        assertEquals("![[sunset.png]]", rewrite("![[photo.png]]", "assets/photo.png" to "assets/sunset.png"))
        assertEquals(
            "[the plan](30_Areas/My%20Plan.md#Goals)",
            rewrite("[the plan](00_Inbox/Plan.md#Goals)", "00_Inbox/Plan.md" to "30_Areas/My Plan.md")
        )
        assertEquals("[it](Roadmap.md)", rewrite("[it](./Plan.md)", "00_Inbox/Plan.md" to "00_Inbox/Roadmap.md"))
        assertNull(rewrite("[it](../00_Inbox/Plan.md) [web](https://x.org/Plan.md)", "00_Inbox/Plan.md" to "30_Areas/Plan.md"))
    }

    @Test
    fun `code is never touched, the frontmatter is`() {
        val move = "00_Inbox/Plan.md" to "30_Areas/Plan.md"
        val note = "---\nbuild: \"[[00_Inbox/Plan]]\"\n---\n```\n[[00_Inbox/Plan]]\n```\n~~~md\n[[00_Inbox/Plan]]\n~~~\n" +
            "`[[00_Inbox/Plan]]` then [[00_Inbox/Plan]]\n"
        val expected = "---\nbuild: \"[[30_Areas/Plan]]\"\n---\n```\n[[00_Inbox/Plan]]\n```\n~~~md\n[[00_Inbox/Plan]]\n~~~\n" +
            "`[[00_Inbox/Plan]]` then [[30_Areas/Plan]]\n"
        assertEquals(expected, rewrite(note, move))
    }

    @Test
    fun `a folder's move takes its notes, never a sibling folder sharing its name's start`() {
        val vaultWithSibling = vault + "20_Projects/Application/Notes.md"
        val moves = listOf(
            PathMove("20_Projects/App/Notes.md", "40_Archives/App/Notes.md"),
            PathMove("20_Projects/App/Design.md", "40_Archives/App/Design.md")
        )
        val after = vaultWithSibling - moves.map { it.from }.toSet() + moves.map { it.to }
        val result = LinkRewrite.rewrite(
            "[[20_Projects/App/Notes]] [[20_Projects/Application/Notes]] [[20_Projects/App/Design.md|d]]",
            moves, vaultWithSibling, after
        )
        assertEquals("[[40_Archives/App/Notes]] [[20_Projects/Application/Notes]] [[40_Archives/App/Design.md|d]]", result?.content)
        assertEquals(2, result?.links)
    }

    @Test
    fun `nothing to change gives nothing back, and the reverse undoes the rewrite`() {
        assertNull(rewrite("No links here. [[Health]]", "00_Inbox/Plan.md" to "30_Areas/Plan.md"))

        val moves = listOf(PathMove("00_Inbox/Plan.md", "30_Areas/Plan.md"))
        val after = vault - "00_Inbox/Plan.md" + "30_Areas/Plan.md"
        val original = "A [[00_Inbox/Plan|plan]] and [x](00_Inbox/Plan.md)\r\nsecond line"
        val moved = LinkRewrite.rewrite(original, moves, vault, after)!!.content
        assertEquals("A [[30_Areas/Plan|plan]] and [x](30_Areas/Plan.md)\r\nsecond line", moved)
        assertEquals(original, LinkRewrite.rewrite(moved, LinkRewrite.reversed(moves), after, vault)?.content)
    }
}
