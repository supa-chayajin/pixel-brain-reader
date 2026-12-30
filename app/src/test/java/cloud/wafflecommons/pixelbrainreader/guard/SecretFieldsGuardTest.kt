package cloud.wafflecommons.pixelbrainreader.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A masked field is offered to the phone's password manager as soon as its page is done with it (seen on the
 * emulator on 30 December 2026: "Save password to Google Password Manager", with the Steam key in it). A secret
 * the app keeps itself takes `Modifier.notForPasswordManagers()` on its field. A field a manager may keep is
 * listed below with its reason.
 */
class SecretFieldsGuardTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    /** Files whose masked fields a password manager may fill and save. */
    private val allowed = mapOf(
        "ui/login/LoginScreen.kt" to "the GitHub token: typed again on each device, a manager is where it's kept",
        "ui/privatevault/PrivateJournalActivity.kt" to "the private journal's password: as before 15.1, the owner's call",
        "ui/meetings/MeetingPrepScreen.kt" to "the private journal's password, as above",
        "ui/guard/ConfidentialityScreen.kt" to "the private journal's password, as above",
        "ui/games/PsnSettingsScreen.kt" to "the PlayStation code: next, on its own"
    )

    private val field = Regex("(?<![A-Za-z])(?:Outlined)?TextField\\(")

    /** Every text field's call in [text], from its name to its closing parenthesis. */
    private fun fields(text: String): List<String> = field.findAll(text).map { start ->
        var depth = 0
        val end = (start.range.last until text.length).first { i ->
            when (text[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            depth == 0
        }
        text.substring(start.range.first, end + 1)
    }.toList()

    private fun masked(file: File): List<String> = fields(file.readText()).filter { "PasswordVisualTransformation()" in it }

    @Test
    fun `a secret the app keeps is never offered to a password manager`() {
        val offered = File(sourceRoot, "ui").walkTopDown().filter { it.extension == "kt" }.mapNotNull { file ->
            val relative = file.relativeTo(sourceRoot).invariantSeparatorsPath
            val open = masked(file).count { ".notForPasswordManagers()" !in it }
            if (open > 0 && relative !in allowed) "$relative: $open masked field(s) a password manager would offer to save" else null
        }.toList()
        assertTrue(
            "A masked field takes Modifier.notForPasswordManagers(), or its file joins the list with its reason:\n" + offered.joinToString("\n"),
            offered.isEmpty()
        )
    }

    @Test
    fun `Steam's two fields are both kept from it`() {
        // The profile's address isn't masked: it was offered as the name that goes with the key.
        val steam = fields(File(sourceRoot, "ui/games/SteamSettingsScreen.kt").readText())
        assertEquals(2, steam.size)
        steam.forEach { assertTrue(it, ".notForPasswordManagers()" in it) }
    }

    @Test
    fun `the list names files that still have such a field`() {
        val gone = allowed.keys.filter { path -> File(sourceRoot, path).let { !it.isFile || masked(it).none { f -> ".notForPasswordManagers()" !in f } } }
        assertTrue("Listed for nothing: $gone", gone.isEmpty())
    }
}
