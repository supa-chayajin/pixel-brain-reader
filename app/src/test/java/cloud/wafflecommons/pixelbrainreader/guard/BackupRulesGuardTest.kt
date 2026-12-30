package cloud.wafflecommons.pixelbrainreader.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * A new phone starts clean (15.1's NP, the owner's answer of 2026-12-29): neither a cloud backup nor Android's
 * phone-to-phone copy takes anything of the app. The token and the protected names are encrypted for this phone
 * alone, so a copied app would look complete and guard its commits with an empty list. Android takes
 * everything for a section the rules leave out, whatever `allowBackup` says, so both are held here in full.
 */
class BackupRulesGuardTest {

    private val main: File = listOf("src/main", "app/src/main").map(::File).first { File(it, "AndroidManifest.xml").isFile }

    /** Every place an app's files can be in, device-protected storage included. */
    private val domains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref"
    )

    private fun parse(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(main, path)).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    @Test
    fun `neither a backup nor a copy to a new phone takes anything`() {
        val sections = parse("res/xml/data_extraction_rules.xml").children().associateBy { it.tagName }

        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        for ((name, section) in sections) {
            val rules = section.children()
            assertTrue("$name takes nothing in", rules.all { it.tagName == "exclude" && it.getAttribute("path") == "." })
            assertEquals("$name leaves every place out", domains, rules.map { it.getAttribute("domain") }.toSet())
        }
    }

    @Test
    fun `the manifest points to these rules, backups off`() {
        val app = parse("AndroidManifest.xml").children().single { it.tagName == "application" }

        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
    }
}
