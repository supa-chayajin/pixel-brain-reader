package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class OsvAdvisoriesTest {

    private val widget = WatchedPackage("Maven", "org.example:widget", "1.4.2")

    private fun vuln(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `the query names the package, its version and the page asked for`() {
        val first = Json.parseToJsonElement(OsvAdvisories.body(widget)).jsonObject
        assertEquals("org.example:widget", first["package"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("Maven", first["package"]!!.jsonObject["ecosystem"]!!.jsonPrimitive.content)
        assertEquals("1.4.2", first["version"]!!.jsonPrimitive.content)
        assertNull(first["page_token"])

        val next = Json.parseToJsonElement(OsvAdvisories.body(WatchedPackage("npm", "tool"), "abc")).jsonObject
        assertNull(next["version"])
        assertEquals("abc", next["page_token"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a page gives its advisories and the next page's token`() {
        val page = OsvAdvisories.page("""{"vulns":[{"id":"GHSA-aaaa-bbbb-cccc"}],"next_page_token":"t2"}""")
        assertEquals(1, page.vulns.size)
        assertEquals("t2", page.nextPageToken)

        val last = OsvAdvisories.page("{}")
        assertTrue(last.vulns.isEmpty())
        assertNull(last.nextPageToken)
    }

    @Test
    fun `an advisory keeps its id, summary, severity and versions`() {
        val advisory = OsvAdvisories.advisory(
            vuln(
                """
                {
                  "id": "GHSA-aaaa-bbbb-cccc",
                  "summary": "Widget parses <b>untrusted</b> input",
                  "published": "2026-11-20T10:00:00Z",
                  "database_specific": {"severity": "high"},
                  "affected": [
                    {"package": {"ecosystem": "Maven", "name": "org.example:widget"},
                     "ranges": [{"type": "ECOSYSTEM", "events": [
                        {"introduced": "0"}, {"fixed": "1.4.3"},
                        {"introduced": "2.0.0"}, {"fixed": "2.0.5"}
                     ]}]},
                    {"package": {"ecosystem": "Maven", "name": "org.example:other"},
                     "ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": "9.9.9"}]}]}
                  ]
                }
                """
            ),
            widget
        )!!

        assertEquals("GHSA-aaaa-bbbb-cccc", advisory.id)
        assertEquals("Widget parses ‹b›untrusted‹/b› input", advisory.summary)
        assertEquals("HIGH", advisory.severity)
        // Only the entry about the package asked for.
        assertEquals(listOf("< 1.4.3", "≥ 2.0.0, < 2.0.5"), advisory.affected)
        assertEquals(listOf("1.4.3", "2.0.5"), advisory.fixed)
        assertEquals(LocalDate.of(2026, 11, 20), advisory.published)
        assertEquals("https://osv.dev/vulnerability/GHSA-aaaa-bbbb-cccc", advisory.link)
    }

    @Test
    fun `without a word for its severity, the first score vector is given`() {
        val advisory = OsvAdvisories.advisory(
            vuln(
                """
                {"id": "PYSEC-2026-1", "details": "\n\nFirst line of the details.\nSecond line.",
                 "severity": [{"type": "CVSS_V3", "score": "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H"}],
                 "affected": [{"package": {"ecosystem": "PyPI", "name": "example-lib"},
                   "ranges": [{"type": "GIT", "events": [{"introduced": "0"}, {"fixed": "a1b2c3"}]}],
                   "versions": ["1.0", "1.1"]}]}
                """
            ),
            WatchedPackage("PyPI", "example-lib")
        )!!

        assertEquals("First line of the details.", advisory.summary)
        assertEquals("CVSS_V3 CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H", advisory.severity)
        // A git range's commits are no versions: the listed versions show instead.
        assertEquals(listOf("1.0, 1.1"), advisory.affected)
        assertTrue(advisory.fixed.isEmpty())
        assertNull(advisory.published)
    }

    @Test
    fun `an advisory whose id can't be checked is left out`() {
        assertNull(OsvAdvisories.advisory(vuln("""{"id": "javascript:alert(1)"}"""), widget))
        assertNull(OsvAdvisories.advisory(vuln("""{"id": "GHSA/../../x"}"""), widget))
        assertNull(OsvAdvisories.advisory(vuln("""{"summary": "no id"}"""), widget))
        assertTrue(OsvAdvisories.isId("CVE-2026-12345"))
        assertTrue(OsvAdvisories.isId("GO-2026-0001"))
        assertFalse(OsvAdvisories.isId("-leading"))
    }

    @Test
    fun `a distribution's id with a colon is kept, never a Dataview field or a path`() {
        val advisory = OsvAdvisories.advisory(vuln("""{"id": "ABC-2022:1801", "summary": "A distribution's advisory"}"""), widget)
        assertEquals("ABC-2022:1801", advisory?.id)
        assertEquals("https://osv.dev/vulnerability/ABC-2022:1801", advisory?.link)
        assertTrue(OsvAdvisories.isId("ABC-SU-2024:13379-1"))
        assertFalse(OsvAdvisories.isId("ABC-2022::1801"))
        listOf("A:/x", "A:?x", "A:#x", "A:(x)", "javascript:alert(1)").forEach { id ->
            assertFalse(id, OsvAdvisories.isId(id))
        }
    }

    @Test
    fun `osv text is one line, capped, without HTML, links or Markdown that acts`() {
        val text = SafeText.oneLine(
            "Line one\nline two <script>x</script> see https://evil.example/a and [click](http://x.example) #tag `code` a|b key::value",
            500
        )
        assertFalse(text.contains('\n'))
        assertFalse(text.contains('<'))
        assertFalse(text.contains('['))
        assertFalse(text.contains("https://"))
        assertFalse(text.contains("http://"))
        assertFalse(text.contains('#'))
        assertFalse(text.contains('`'))
        assertFalse(text.contains('|'))
        assertFalse(text.contains("::"))
        assertTrue(text.startsWith("Line one line two ‹script›"))
        assertTrue(text.contains("(lien retiré)"))

        val long = SafeText.oneLine("word ".repeat(100), 40)
        assertEquals(40, long.length)
        assertTrue(long.endsWith("…"))

        // Bidi controls go.
        assertEquals("abc", SafeText.oneLine("a‮b​c", 10))
    }

    @Test
    fun `the invisible tag characters go, whatever their plane`() {
        // "hi" spelled in U+E0068 U+E0069, then the cancel tag U+E007F: invisible, and gone.
        val tags = String(Character.toChars(0xE0068)) + String(Character.toChars(0xE0069)) + String(Character.toChars(0xE007F))
        assertEquals("abc", SafeText.oneLine("a${tags}bc", 10))
        // A lone surrogate goes too; a character outside the first plane that shows stays.
        assertEquals("ab", SafeText.oneLine("a\uD800b", 10))
        val face = String(Character.toChars(0x1F600))
        assertEquals("a${face}b", SafeText.oneLine("a${face}b", 10))
    }

    @Test
    fun `a bare host or an e-mail address is defanged, a version or an abbreviation is not`() {
        val text = SafeText.oneLine(
            "Improper rendering in lang.example/x/net/html, see evil.example/fix or write to security@example.org (e.g. 1.4.2)",
            500
        )
        assertTrue(text.contains("lang(.)example/x/net/html"))
        assertTrue(text.contains("evil(.)example/fix"))
        assertTrue(text.contains("security(at)example(.)org"))
        assertTrue(text.contains("(e.g. 1.4.2)"))
        assertFalse(text.contains("lang.example"))
        assertFalse(text.contains("@example"))
        // A scoped package isn't an address.
        assertEquals("@example/tool", SafeText.oneLine("@example/tool", 50))
    }

    @Test
    fun `a version, a word and a vector keep their own characters only`() {
        assertEquals("1.0.0~rc1", SafeText.version("1.0.0~rc1"))
        assertNull(SafeText.version("1.0 <b>"))
        assertNull(SafeText.version("[1.0]"))
        assertEquals("MODERATE", SafeText.word("Moderate"))
        assertNull(SafeText.word("very high"))
        assertNull(SafeText.vector("CVSS:3.1/<x>"))
    }
}
