package cloud.wafflecommons.pixelbrainreader.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A line said once its page has closed is shown whole (15.1): Android cuts a toast after two lines. */
class InToastsTest {

    private fun toasts(line: String, room: Int = 65) = inToasts(line) { it.length <= room }

    @Test
    fun `a line that fits is one toast`() {
        assertEquals(listOf("2 game pages left your library."), toasts("2 game pages left your library."))
        assertEquals("two sentences that fit together", listOf("Written back. All synced."), toasts("Written back. All synced."))
    }

    @Test
    fun `each sentence keeps its words, and what to do next is shown`() {
        assertEquals(
            listOf(
                "Disconnected: Xbox no longer syncs.",
                "Its games stay for now: a session of Paper Kites is running.",
                "End it, then tap Remove its games."
            ),
            toasts("Disconnected: Xbox no longer syncs. Its games stay for now: a session of Paper Kites is running. End it, then tap Remove its games.")
        )
    }

    @Test
    fun `a sentence too long alone is halved, and nothing is lost`() {
        val line = "Xbox's games stay for now: the list of your games' links (links.json) can't be read. Once it can, tap Remove its games."
        assertEquals(
            listOf("Xbox's games stay for now: the list of your", "games' links (links.json) can't be read.", "Once it can, tap Remove its games."),
            toasts(line)
        )
        // Halves of halves in a narrow one, each whole.
        val narrow = toasts(line, room = 25)
        assertEquals(line, narrow.joinToString(" "))
        assertTrue(narrow.toString(), narrow.all { it.length <= 25 })
        // What follows it joins its last piece when both fit.
        assertEquals(listOf("Its games stay:", "links.json can't be read. Retry."), toasts("Its games stay: links.json can't be read. Retry.", room = 35))
    }

    @Test
    fun `a dot inside a name ends no sentence`() {
        assertEquals(listOf("Its games stay for now:", "links.json can't be read."), toasts("Its games stay for now: links.json can't be read.", room = 40))
    }

    @Test
    fun `a word longer than a toast is left to Android, never turned over for ever`() {
        val word = "x".repeat(80)
        assertEquals(listOf(word), toasts(word))
        assertEquals(listOf("See", word), toasts("See $word"))
    }

    @Test
    fun `nothing to say says nothing`() {
        assertEquals(emptyList<String>(), toasts("  "))
    }
}
