package cloud.wafflecommons.pixelbrainreader.guard

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A connected group of [androidx.compose.material3.ToggleButton]s is one choice in this app, and
 * material3 1.5.0-alpha23's ToggleButton tells TalkBack it is a checkbox. Each such button takes
 * `Modifier.connectedChoice(selected)` (radio role, selected state) and its row
 * `Modifier.selectableGroup()` (13.6 for the Mood pages, 13.7 everywhere else, TB).
 *
 * This guard counts, per UI file, the `ToggleButton(` calls and the `connectedChoice(` marks: a
 * file with fewer marks than toggle buttons fails. A group of independent toggles (a real
 * multi-choice) keeps the checkbox and is listed below with its reason.
 */
class SingleChoiceGuardTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    /** Files whose toggle buttons are independent choices: each one is a checkbox on purpose. */
    private val multiChoice = mapOf(
        "ui/components/ShowsInButtons.kt" to "a tab, widget or notification shows in any set of modes"
    )

    private val toggleButton = Regex("(?<![A-Za-z])ToggleButton\\(")
    private val choiceMark = Regex("connectedChoice\\(")

    @Test
    fun `every single-choice toggle button tells TalkBack it is one choice among others`() {
        val missing = File(sourceRoot, "ui").walkTopDown()
            .filter { it.extension == "kt" }
            .mapNotNull { file ->
                val relative = file.relativeTo(sourceRoot).invariantSeparatorsPath
                if (relative in multiChoice || relative == "ui/components/ExpressiveKit.kt") return@mapNotNull null
                val text = file.readText()
                val buttons = toggleButton.findAll(text).count()
                val marks = choiceMark.findAll(text).count()
                if (buttons > marks) "$relative: $buttons ToggleButton(s), $marks connectedChoice" else null
            }
            .toList()
        assertTrue(
            "Each single-choice ToggleButton takes Modifier.connectedChoice(selected), its row " +
                "Modifier.selectableGroup(); a real multi-choice joins multiChoice with its reason:\n" +
                missing.joinToString("\n"),
            missing.isEmpty()
        )
    }

    @Test
    fun `the multi-choice list names files that still exist`() {
        val gone = multiChoice.keys.filterNot { File(sourceRoot, it).isFile }
        assertTrue("Listed but gone: $gone", gone.isEmpty())
    }
}
