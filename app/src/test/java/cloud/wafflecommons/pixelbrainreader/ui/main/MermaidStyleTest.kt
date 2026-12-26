package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Diagrams take the device's colours (15.0): none of their own, whatever the kind. */
class MermaidStyleTest {

    private fun config(scheme: ColorScheme): JsonObject = Json.parseToJsonElement(MermaidStyle.of(scheme).config).jsonObject

    /** Every role the diagrams use, each a shade of [base]: what isn't one of them shows. */
    private fun shadesOf(base: Color): ColorScheme {
        var step = 0f
        fun next() = Color(base.red * (1f - step), base.green * (1f - step), base.blue * (1f - step)).also { step += 0.03f }
        return lightColorScheme(
            primary = next(), primaryContainer = next(), onPrimaryContainer = next(),
            secondary = next(), secondaryContainer = next(), onSecondaryContainer = next(),
            tertiary = next(), tertiaryContainer = next(), onTertiaryContainer = next(),
            error = next(), errorContainer = next(), surface = next(), onSurface = next(), onSurfaceVariant = next(),
            outline = next(), outlineVariant = next(), surfaceContainerHigh = next(), surfaceContainerHighest = next()
        )
    }

    @Test
    fun `Mermaid stays strict, and answers an error instead of drawing one`() {
        val config = config(lightColorScheme())
        assertEquals("strict", config.getValue("securityLevel").jsonPrimitive.content)
        assertEquals("false", config.getValue("startOnLoad").jsonPrimitive.content)
        assertEquals("true", config.getValue("suppressErrorRendering").jsonPrimitive.content)
        assertEquals("base", config.getValue("theme").jsonPrimitive.content)
    }

    @Test
    fun `dark and light follow the page`() {
        fun dark(scheme: ColorScheme) = config(scheme).getValue("themeVariables").jsonObject.getValue("darkMode").jsonPrimitive.content
        assertEquals("false", dark(lightColorScheme()))
        assertEquals("true", dark(darkColorScheme()))
    }

    @Test
    fun `every colour is the scheme's own`() {
        val colour = Regex("#[0-9a-fA-F]{3,8}")
        val red = MermaidStyle.of(shadesOf(Color(0xFFFF0000)))
        // Mermaid's fixed lines and icons are looked for by their colour, to take the scheme's.
        val settings = red.config.replace(Regex("""\[(style\*|stroke)=[^]]*]"""), "")
        val found = colour.findAll(red.page + red.text + settings).map { it.value }.toSet()
        assertTrue("only a few colours found: $found", found.size > 15)
        // Shades of red mixed with one another have no green and no blue.
        assertEquals(emptyList<String>(), found.filterNot { it.length == 7 && it.endsWith("0000") })
    }

    @Test
    fun `nothing in the settings can close the page's script`() {
        assertFalse(MermaidStyle.of(darkColorScheme()).config.contains("<"))
    }
}
