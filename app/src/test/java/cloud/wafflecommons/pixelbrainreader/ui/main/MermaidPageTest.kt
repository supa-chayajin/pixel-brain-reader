package cloud.wafflecommons.pixelbrainreader.ui.main

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The offline Mermaid page: only the bundled script, the source as data that can't escape. */
class MermaidPageTest {

    @Test
    fun `the source is a script string that can't close the script element`() {
        val hostile = "graph TD\nA[\"quote\"] --> B</script><script>alert(1)</script> end"
        val js = MermaidPage.jsString(hostile)
        assertFalse(js.contains("</script>"))
        assertFalse(js.contains(" "))
        assertTrue(js.startsWith("\"") && js.endsWith("\""))
        assertTrue(js.contains("\\\"quote\\\""))
        assertTrue(js.contains("\\n"))
    }

    private val style = MermaidStyle(page = "#101010", text = "#eeeeee", config = """{"securityLevel":"strict"}""")

    @Test
    fun `both pages load the bundled script and nothing else`() {
        listOf(MermaidPage.html("graph TD\nA-->B", style), MermaidPage.PAINTER).forEach { page ->
            assertTrue(page.contains("<script src=\"mermaid.min.js\"></script>"))
            assertEquals(1, Regex("<script src=").findAll(page).count())
            assertFalse(page.contains("http://") || page.contains("https://"))
            // Both check their words once drawn.
            assertEquals(1, Regex("function legible\\(").findAll(page).count())
            assertEquals(1, Regex("(?<!function )legible\\(").findAll(page).count())
        }
        assertEquals("file:///android_asset/mermaid/mermaid.min.js", MermaidPage.SCRIPT_URL)
    }

    @Test
    fun `the full-screen page has the note's colours and Mermaid's settings`() {
        val page = MermaidPage.html("graph TD\nA-->B", style)
        assertTrue(page.contains("background:#101010;color:#eeeeee"))
        assertTrue(page.contains("""mermaid.initialize({"securityLevel":"strict"})"""))
    }

    @Test
    fun `asking for a drawing keeps the source inside its string`() {
        val hostile = "graph TD\nA[\"x\"] --> B\"); alert(1); (\"</script>"
        val call = MermaidPage.draw(7, MermaidRequest(hostile, style, width = 600, sharpness = 2.5f))
        val literal = MermaidPage.jsString(hostile)
        assertTrue(call.startsWith("draw(7, $literal, {\"securityLevel\":\"strict\"}, 600, 2.5, "))
        assertEquals(hostile, Json.decodeFromString<String>(literal))
        assertEquals("take(7)", MermaidPage.take(7))
    }

    @Test
    fun `the viewer loads the page and the bundled script, nothing else`() {
        assertTrue(MermaidPage.allows("data:text/html;charset=utf-8;base64,PGh0bWw+"))
        assertTrue(MermaidPage.allows("file:///android_asset/mermaid/mermaid.min.js"))
        assertFalse(MermaidPage.allows("https://cdn.jsdelivr.net/npm/mermaid/dist/mermaid.min.js"))
        assertFalse(MermaidPage.allows("file:///android_asset/sentences_encoder.tflite"))
        assertFalse(MermaidPage.allows("file:///data/data/cloud.wafflecommons.pixelbrainreader/files/vault/x.md"))
        assertFalse(MermaidPage.allows("content://media/external/images/1"))
    }

    @Test
    fun `a diagram's kind is its first word, comments and directives aside`() {
        assertEquals("flowchart", MermaidPage.kindOf("%% a comment\n\nflowchart LR\n  A --> B"))
        assertEquals("sequenceDiagram", MermaidPage.kindOf("sequenceDiagram\n  A->>B: hi"))
        assertEquals("diagram", MermaidPage.kindOf("   \n"))
        assertEquals("gantt", MermaidPage.kindOf("\n---\ntitle: A plan\nconfig:\n  theme: dark\n---\n%%{init: {}}%%\ngantt\n  Code: 3d"))
    }

    @Test
    fun `a diagram is named for its reader, with its title when it has one`() {
        assertEquals("Flowchart", MermaidPage.describe("graph TD\n  title --> next"))
        assertEquals("State diagram", MermaidPage.describe("stateDiagram-v2\n  [*] --> Draft"))
        assertEquals("Bar and line chart: Notes a month", MermaidPage.describe("xychart-beta\n  title \"Notes a month\"\n  bar [1, 2]"))
        assertEquals("Pie chart: Time spent", MermaidPage.describe("pie showData title Time spent\n  \"Reading\" : 45"))
        assertEquals("Sequence diagram: A sync", MermaidPage.describe("---\ntitle: A sync\n---\nsequenceDiagram\n  A->>B: hi"))
        assertEquals("Flowchart: The way in", MermaidPage.describe("flowchart LR\n  accTitle: The way in\n  A --> B"))
        assertEquals("Git graph", MermaidPage.describe("gitGraph:\n  commit"))
        assertEquals("C4 diagram", MermaidPage.describe("C4Context\n  Person(a, \"A\")"))
        assertEquals("Diagram", MermaidPage.describe("something new"))
    }

    @Test
    fun `a chart that fills its page takes the note's width, in steps`() {
        assertEquals(480, MermaidPage.widthFor("gantt\n  Code: 3d", 379f))
        assertEquals(680, MermaidPage.widthFor("gantt\n  Code: 3d", 688f))
        assertEquals(680, MermaidPage.widthFor("xychart-beta\n  bar [1]", 701.5f))
        assertEquals(MermaidPage.widthFor("flowchart LR", 379f), MermaidPage.widthFor("flowchart LR", 688f))
    }

    @Test
    fun `a wide diagram shrinks while its words can be read, then scrolls`() {
        assertEquals(1f, MermaidFit.scale(width = 300f, room = 379f))
        assertEquals(0.8f, MermaidFit.scale(width = 500f, room = 400f))
        assertEquals(0.5f, MermaidFit.scale(width = 800f, room = 400f))
        assertEquals(0.75f, MermaidFit.scale(width = 801f, room = 400f))
    }
}
