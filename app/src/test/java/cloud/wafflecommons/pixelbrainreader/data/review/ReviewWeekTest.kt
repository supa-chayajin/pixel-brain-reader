package cloud.wafflecommons.pixelbrainreader.data.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The ISO week the security watch names its notes by (and the weekly review did until 14.1). */
class ReviewWeekTest {

    private val w46 = ReviewWeek.of(LocalDate.of(2026, 11, 11))

    // --- The ISO week ---

    @Test
    fun `the week of a date is its ISO week, Monday to Sunday`() {
        assertEquals("2026-W46", w46.key)
        assertEquals(LocalDate.of(2026, 11, 9), w46.monday)
        assertEquals(LocalDate.of(2026, 11, 15), w46.sunday)
        assertEquals(7, w46.days.size)
        assertEquals("10_Journal/Weekly/2026-W46.md", w46.path)
        assertEquals(w46, ReviewWeek.fromPath(w46.path))
        assertEquals("2026-W45", w46.previous().key)
    }

    @Test
    fun `the last days of December can belong to the first week of the next year`() {
        val w01 = ReviewWeek.of(LocalDate.of(2025, 12, 29))
        assertEquals("2026-W01", w01.key)
        assertEquals(LocalDate.of(2026, 1, 4), w01.sunday)
        assertEquals("2026-W53", ReviewWeek.of(LocalDate.of(2027, 1, 1)).key)
        assertEquals("2026-W53", ReviewWeek.of(LocalDate.of(2026, 12, 31)).key)
        assertEquals("2025-W52", w01.previous().key)
    }

    @Test
    fun `only a weekly review path is a review, and a week that does not exist is not`() {
        assertTrue(ReviewWeek.isReview("10_Journal/Weekly/2026-W53.md"))
        assertFalse(ReviewWeek.isReview("10_Journal/Weekly/2026-W54.md"))
        assertFalse(ReviewWeek.isReview("10_Journal/2026-11-15.md"))
        assertFalse(ReviewWeek.isReview("10_Journal/Weekly/2026-W46 (2).md"))
    }

    // --- When a week is due ---

    @Test
    fun `a week is due once its Sunday reaches the nightly run`() {
        assertEquals(w46, ReviewWeek.lastDue(LocalDateTime.of(2026, 11, 15, 23, 50)))
        assertEquals(w46.previous(), ReviewWeek.lastDue(LocalDateTime.of(2026, 11, 15, 8, 0)))
        assertEquals(w46, ReviewWeek.lastDue(LocalDateTime.of(2026, 11, 16, 0, 10)))
        assertEquals(w46, ReviewWeek.lastDue(LocalDateTime.of(2026, 11, 18, 12, 0)))
    }
}
