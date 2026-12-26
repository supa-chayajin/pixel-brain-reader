package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import org.junit.Assert.assertEquals
import org.junit.Test

/** The editor's colours: what it takes for code, and what it leaves alone inside it. */
class MarkdownVisualTransformationTest {

    private val colours = MarkdownVisualTransformation(Color.Black, Color.Blue, Color.LightGray)

    private fun styled(text: String) = colours.filter(AnnotatedString(text)).text

    /** The pieces of [text] written as code, in order. */
    private fun code(text: String) = styled(text).let { s ->
        s.spanStyles.filter { it.item.fontFamily == FontFamily.Monospace }.sortedBy { it.start }.map { s.text.substring(it.start, it.end) }
    }

    private fun headings(text: String) = styled(text).let { s ->
        s.spanStyles.filter { it.item.fontSize != TextUnit.Unspecified }.map { s.text.substring(it.start, it.end) }
    }

    @Test
    fun `the text between two code blocks isn't code`() {
        val first = "```mermaid\nflowchart TD\n  A --> B\n```"
        val second = "~~~kotlin\nval a = `b`\n~~~"
        assertEquals(listOf(first, "`and this`", second), code("Before.\n\n$first\n\nThe text goes on, `and this` too.\n\n$second\n\nAfter."))
    }

    @Test
    fun `nothing inside a code block is markdown`() {
        val script = "```bash\n# a comment\n- **not** a [[link]]\n```"
        assertEquals(listOf("A title"), headings("# A title\n\n$script"))
        assertEquals(listOf(FontFamily.Monospace), styled(script).spanStyles.map { it.item.fontFamily })
    }

    @Test
    fun `a block being written runs to the end, a lone backtick to nowhere`() {
        assertEquals(listOf("```\nval a = 1\n"), code("Text\n```\nval a = 1\n"))
        assertEquals(emptyList<String>(), code("one ` here\nanother ` there"))
        assertEquals(emptyList<String>(), code(""))
    }
}
