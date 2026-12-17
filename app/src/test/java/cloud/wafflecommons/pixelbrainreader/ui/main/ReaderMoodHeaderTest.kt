package cloud.wafflecommons.pixelbrainreader.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The reader's mood header (13.5, MD15, MD18): daily notes only, their own day's mood only, hidden by screen-share safe. */
class ReaderMoodHeaderTest {

    private val note = "10_Journal/2026-11-29.md"

    @Test
    fun `a daily note shows its mood`() {
        assertEquals(LocalDate.of(2026, 11, 29), ReaderMoodHeader.dayOf(note))
        // DA (15.0, R22): an archived daily note too.
        assertEquals(LocalDate.of(2025, 10, 18), ReaderMoodHeader.dayOf("90_Archives/91_Journal/2025/10/2025-10-18.md"))
        assertTrue(ReaderMoodHeader.shows(note, hideHealth = false, loadedDate = "2026-11-29"))
    }

    @Test
    fun `a worklog named by its date doesn't`() {
        val worklog = "20_Projects/Example/Worklog/2026-11-29.md"

        assertNull(ReaderMoodHeader.dayOf(worklog))
        assertFalse(ReaderMoodHeader.shows(worklog, hideHealth = false, loadedDate = "2026-11-29"))
        // Nor any other dated name, a day that doesn't exist, or no note at all.
        assertNull(ReaderMoodHeader.dayOf("00_Inbox/2026-11-29.md"))
        assertNull(ReaderMoodHeader.dayOf("10_Journal/Weekly/2026-W48.md"))
        assertNull(ReaderMoodHeader.dayOf("10_Journal/2026-02-30.md"))
        assertNull(ReaderMoodHeader.dayOf(null))
    }

    @Test
    fun `screen-share safe hides it`() {
        assertFalse(ReaderMoodHeader.shows(note, hideHealth = true, loadedDate = "2026-11-29"))
    }

    @Test
    fun `another day's mood is never shown under a note`() {
        // The shared model keeps the previous day's data until the new day's first emission.
        assertFalse(ReaderMoodHeader.shows("10_Journal/2026-11-28.md", hideHealth = false, loadedDate = "2026-11-29"))
        // Nothing loaded (or no check-in that day): no header.
        assertFalse(ReaderMoodHeader.shows(note, hideHealth = false, loadedDate = null))
    }
}
