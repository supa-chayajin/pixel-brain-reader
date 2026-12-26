package cloud.wafflecommons.pixelbrainreader

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidDiagram
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidDrawing
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidEntryPoint
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidPage
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidRequest
import cloud.wafflecommons.pixelbrainreader.ui.main.MermaidStyle
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The notes' diagrams drawn for real (15.0): the bundled Mermaid in the app's hidden page, offline, as
 * pictures in the scheme's colours, then in their place in a note. No vault, no app state is touched.
 */
@RunWith(AndroidJUnit4::class)
class MermaidDiagramDeviceTest {

    @get:Rule
    val compose = createComposeRule()

    private val painter = EntryPointAccessors.fromApplication(
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext,
        MermaidEntryPoint::class.java
    ).mermaidPainter()

    @Test
    fun everyKindBecomesAPicture() {
        val style = MermaidStyle.of(lightColorScheme())
        val wrong = KINDS.mapNotNull { source ->
            val name = MermaidPage.nameOf(source)
            when (val drawing = draw(source, style)) {
                is MermaidDrawing.Problem -> "$name: ${drawing.reason}"
                is MermaidDrawing.Picture -> {
                    val ink = inkShare(drawing)
                    if (ink > 0.01f && drawing.width > 40f && drawing.height > 40f) null
                    else "$name: ${drawing.width} x ${drawing.height}, $ink drawn"
                }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun aDiagramTakesTheSchemesColoursAndIsKept() {
        val scheme = lightColorScheme(primaryContainer = Color(0xFF12C48B))
        val request = MermaidRequest(FLOWCHART, MermaidStyle.of(scheme), 600, 2f)
        val picture = runBlocking { painter.draw(request) } as MermaidDrawing.Picture
        assertTrue("the boxes aren't in the first accent", share(picture) { near(it, scheme.primaryContainer) } > 0.05f)
        assertNotNull("drawn again at each look", painter.ready(request))
    }

    /** The author coloured the box and not its words, which the light scheme makes dark. */
    @Test
    fun theWordsOfABoxColouredByHandCanBeRead() {
        val scheme = lightColorScheme()
        val source = "flowchart LR\n  A[Words on a dark box]\n  style A fill:#101418"
        val picture = runBlocking { painter.draw(MermaidRequest(source, MermaidStyle.of(scheme), 600, 2f)) } as MermaidDrawing.Picture
        assertTrue("the words aren't in the page's light colour", share(picture) { near(it, scheme.surface) } > 0.01f)
    }

    @Test
    fun aDiagramShowsInTheNoteAndATapOpensItFullScreen() {
        compose.setContent { SystemTheme { Box(Modifier.safeDrawingPadding()) { MermaidDiagram(FLOWCHART) } } }
        waitForDescription("Flowchart")
        compose.onNodeWithContentDescription("Flowchart").assertIsDisplayed().performClick()
        compose.onNodeWithText("Copy source").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Copy source").assertDoesNotExist()
    }

    @Test
    fun aDiagramTooWideForItsWordsScrollsSideways() {
        compose.setContent { SystemTheme { Box(Modifier.safeDrawingPadding().width(320.dp)) { MermaidDiagram(WIDE) } } }
        waitForDescription("Flowchart")
        val range = compose.onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertTrue("nothing to scroll: ${range.maxValue()}", range.maxValue() > 0f)
    }

    @Test
    fun aBlockMermaidCantReadShowsItsCodeAndWhy() {
        compose.setContent { SystemTheme { Box(Modifier.safeDrawingPadding()) { MermaidDiagram(BROKEN) } } }
        waitForText("This diagram can't be drawn. Parse error on line")
        // The reader formats its text off the main thread: the code comes a moment after the sentence.
        compose.waitUntil(PATIENCE_MS) {
            runCatching { onView(withText(containsString("A[Open --> B"))).check(matches(isDisplayed())) }.isSuccess
        }
    }

    @Test
    fun whileItsBlockIsWrittenTheLastDrawingStays() {
        var source by mutableStateOf(FLOWCHART)
        compose.setContent { SystemTheme { Box(Modifier.safeDrawingPadding()) { MermaidDiagram(source, live = true) } } }
        waitForDescription("Flowchart")
        source = BROKEN
        waitForText("This diagram can't be drawn.")
        compose.onNodeWithContentDescription("Flowchart").assertIsDisplayed()
        source = "sequenceDiagram\n  Phone->>Tablet: hello"
        waitForDescription("Sequence diagram")
        compose.onNodeWithText("This diagram can't be drawn.", substring = true).assertDoesNotExist()
    }

    /**
     * A note left before its diagram is drawn, the next one opened: the page still has the first drawing in
     * hand, and used to take the second one's place away (the review of 2026-12-26).
     */
    @Test
    fun aDrawingGivenUpHalfwayLeavesTheNextOneAlone() {
        val style = MermaidStyle.of(lightColorScheme())
        draw(FLOWCHART, style) // the page is open
        val spoiled = (0..240 step 40).mapNotNull { wait ->
            // A source of its own each time, or the answer kept from before comes back.
            val drawing = runBlocking {
                val left = launch(Dispatchers.Default) { painter.draw(MermaidRequest("$FLOWCHART\n  Z$wait --> Y$wait", style, 600, 2f)) }
                delay(wait.toLong())
                left.cancel()
                painter.draw(MermaidRequest("stateDiagram-v2\n  [*] --> S$wait\n  S$wait --> [*]", style, 600, 2f))
            }
            (drawing as? MermaidDrawing.Problem)?.let { "left after $wait ms: ${it.reason}" }
        }
        assertEquals(emptyList<String>(), spoiled)
    }

    /** A page that never answers would hold every diagram after it. */
    @Test
    fun aDiagramAskingForANetworkPictureGetsNoneAndHoldsNothingUp() {
        val style = MermaidStyle.of(lightColorScheme())
        val asked = draw("flowchart TD\n  A@{ img: \"https://example.invalid/a.png\", label: \"A picture\", w: 60, h: 60 }\n  A --> B", style)
        assertNotNull(asked)
        assertTrue(draw(FLOWCHART, style) is MermaidDrawing.Picture)
    }

    private fun draw(source: String, style: MermaidStyle): MermaidDrawing =
        runBlocking { painter.draw(MermaidRequest(source, style, MermaidPage.widthFor(source, 400f), 2f)) }

    private fun waitForDescription(text: String) =
        compose.waitUntil(PATIENCE_MS) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        compose.waitUntil(PATIENCE_MS) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun inkShare(picture: MermaidDrawing.Picture): Float = share(picture) { it.alpha > 0.5f }

    /** The share of [picture]'s pixels that [wanted] holds for, one in sixteen looked at. */
    private fun share(picture: MermaidDrawing.Picture, wanted: (Color) -> Boolean): Float {
        val bitmap = picture.image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        var seen = 0
        var kept = 0
        for (y in 0 until bitmap.height step 4) {
            for (x in 0 until bitmap.width step 4) {
                seen++
                if (wanted(Color(bitmap.getPixel(x, y)))) kept++
            }
        }
        return kept.toFloat() / seen
    }

    private fun near(a: Color, b: Color): Boolean =
        a.alpha > 0.9f && abs(a.red - b.red) < TOLERANCE && abs(a.green - b.green) < TOLERANCE && abs(a.blue - b.blue) < TOLERANCE

    private companion object {
        const val PATIENCE_MS = 60_000L
        const val TOLERANCE = 0.03f
        const val FLOWCHART = "flowchart TD\n  A[Open the note] --> B{A diagram?}\n  B -->|yes| C[Draw it once]\n  B -->|no| D[Show the text]"
        const val WIDE = "flowchart LR\n  A[Write a note] --> B[Save it here] --> C[Commit it] --> D[Push it] --> E[Pull it there] --> F[Read it]"
        const val BROKEN = "flowchart TD\n  A[Open --> B"

        val KINDS = listOf(
            FLOWCHART,
            WIDE,
            "sequenceDiagram\n  autonumber\n  Phone->>Git: push\n  Note over Git: two commits\n  loop every 15 min\n    Tablet->>Git: fetch\n  end\n  Git-->>Tablet: changes",
            "stateDiagram-v2\n  [*] --> Draft\n  Draft --> Review: ready\n  Review --> [*]",
            "classDiagram\n  class Note {\n    +String title\n    +read()\n  }\n  Note \"1\" --> \"*\" Diagram : holds",
            "erDiagram\n  NOTE ||--o{ TAG : has\n  NOTE {\n    string title\n  }",
            "gantt\n  title A small plan\n  dateFormat YYYY-MM-DD\n  section Build\n  Design :done, a, 2026-12-01, 3d\n  Code :active, b, after a, 5d",
            "pie title Time spent\n  \"Reading\" : 45\n  \"Writing\" : 30",
            "mindmap\n  root((Vault))\n    Journal\n      Mood\n    Projects",
            "timeline\n  title Releases\n  v14 : Watch\n  v15 : Tablet : Diagrams",
            "gitGraph\n  commit\n  branch feature\n  commit\n  checkout main\n  merge feature",
            "journey\n  title A morning\n  section Wake up\n    Coffee: 5: Me\n    News: 3: Me",
            "quadrantChart\n  title Ideas\n  x-axis Easy --> Hard\n  y-axis Small --> Big\n  A: [0.3, 0.6]",
            "xychart-beta\n  title \"Notes a month\"\n  x-axis [Jan, Feb, Mar]\n  y-axis \"Notes\" 0 --> 60\n  bar [20, 35, 50]",
            "kanban\n  Todo\n    [Write the plan]\n  Done\n    [Read]",
            "C4Context\n  title A small system\n  Person(reader, \"Reader\")\n  System(app, \"App\")\n  Rel(reader, app, \"Reads\")",
            "requirementDiagram\n  requirement kept {\n    id: 1\n    text: every note is kept\n    risk: high\n    verifymethod: test\n  }",
            "sankey-beta\n\nDay,Sleep,8\nDay,Work,7\nDay,Home,9",
            "block-beta\n  columns 2\n  a[\"Phone\"] b[\"Git\"]\n  c[\"Both\"]:2",
            "packet-beta\n  0-15: \"Source\"\n  16-31: \"Target\"",
            "architecture-beta\n  group home(cloud)[Home]\n  service phone(server)[Phone] in home\n  service git(database)[Git] in home\n  phone:R -- L:git",
            "radar-beta\n  axis a[\"Read\"], b[\"Write\"], c[\"Draw\"]\n  curve x[\"Now\"]{3, 4, 2}\n  max 5",
            "treemap-beta\n  \"Vault\"\n    \"Journal\": 40\n    \"Projects\": 30"
        )
    }
}
