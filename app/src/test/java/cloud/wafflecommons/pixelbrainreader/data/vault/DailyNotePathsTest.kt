package cloud.wafflecommons.pixelbrainreader.data.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** DA (15.0): a day's daily note, live or archived. */
class DailyNotePathsTest {

    private val day = LocalDate.of(2025, 10, 18)

    @Test
    fun `a live or an archived daily note names its day`() {
        assertEquals(LocalDate.of(2026, 11, 12), DailyNotePaths.dayOf("10_Journal/2026-11-12.md"))
        assertEquals(day, DailyNotePaths.dayOf("90_Archives/91_Journal/2025/10/2025-10-18.md"))
        // Any depth under the archive: a month moved by hand, or another layout later.
        assertEquals(day, DailyNotePaths.dayOf("90_Archives/91_Journal/2025-10-18.md"))
        assertEquals(day, DailyNotePaths.dayOf("90_Archives/91_Journal/2025/Q4/10/2025-10-18.md"))
        assertEquals(day, DailyNotePaths.dayOf("/90_Archives/91_Journal/2025/10/2025-10-18.md"))
        assertEquals("10_Journal/2025-10-18.md", DailyNotePaths.livePath(day))
    }

    @Test
    fun `nothing else is a daily note`() {
        assertNull(DailyNotePaths.dayOf("10_Journal/Weekly/2026-W46.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/Weekly/2026-11-12.md"))
        assertNull(DailyNotePaths.dayOf("90_Archives/91_Journal/Weekly/2025-10-18.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/2025/10/2025-10-18.md"))
        assertNull(DailyNotePaths.dayOf("00_Inbox/2026-11-12.md"))
        assertNull(DailyNotePaths.dayOf("90_Archives/93_Areas/2025-10-18.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/2026-13-40.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/2026-02-30.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/2026-11-12.md.enc"))
        assertNull(DailyNotePaths.dayOf("90_Archives/91_Journal/2025/10/Worklog/2025-10-18.md"))
        assertNull(DailyNotePaths.dayOf("10_Journal/notes.md"))
    }

    @Test
    fun `an archived note is told from a live one`() {
        assertTrue(DailyNotePaths.isArchived("90_Archives/91_Journal/2025/10/2025-10-18.md"))
        assertFalse(DailyNotePaths.isArchived("10_Journal/2025-10-18.md"))
        assertFalse(DailyNotePaths.isArchived("90_Archives/91_Journal/2025/10/notes.md"))
    }

    @Test
    fun `the readers that leave daily notes out tell a live or an archived one`() {
        assertTrue(DailyNotePaths.isDaily("10_Journal/2026-12-18.md"))
        assertTrue(DailyNotePaths.isDaily("90_Archives/91_Journal/2026/10/2026-10-10.md"))
        assertFalse(DailyNotePaths.isDaily("90_Archives/91_Journal/2026/Weekly/2026-10-12.md"))
        assertFalse(DailyNotePaths.isDaily("20_Projects/21_App/Worklog/2026-10-10.md"))
        assertFalse(DailyNotePaths.isDaily("30_Areas/Réunions/2026-10-10.md"))
        assertFalse(DailyNotePaths.isDaily("10_Journal/Weekly/2026-W50.md"))
    }

    @Test
    fun `one note per day, the live one first, else the same archived copy every time`() {
        val live = "10_Journal/2025-10-18.md"
        val archived = "90_Archives/91_Journal/2025/10/2025-10-18.md"
        val deeper = "90_Archives/91_Journal/2025/10/copies/2025-10-18.md"
        val other = "90_Archives/91_Journal/2025/10/2025-10-19.md"

        assertEquals(mapOf(day to live, day.plusDays(1) to other), DailyNotePaths.byDay(listOf(archived, live, other, "00_Inbox/x.md")))
        assertEquals(mapOf(day to archived), DailyNotePaths.byDay(listOf(deeper, archived)))
        assertEquals(mapOf(day to archived), DailyNotePaths.byDay(listOf(archived, deeper)))
        assertEquals(emptyMap<LocalDate, String>(), DailyNotePaths.byDay(listOf("10_Journal/Weekly/2026-W46.md")))
    }
}
