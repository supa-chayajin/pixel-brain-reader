package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.DayBand
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** The shared pieces' pure rules (13.5, MD7, MD15): what · who · where, and the days in words. */
class MoodTagLookTest {

    private val book = MoodTagBook(
        tags = listOf(
            MoodTag("Baking", "cake", "activities"),
            MoodTag("Choir", null, "activities"),
            MoodTag("Cousins", null, "people"),
            MoodTag("Library", null, "places"),
            MoodTag("Seaside", null, "places")
        ),
        aliases = mapOf("Bakery" to "Baking", "Old library" to "Library")
    )

    private val today = LocalDate.of(2026, 11, 29)
    private lateinit var savedLocale: Locale

    @Before
    fun setUp() {
        // Day and month names follow the device's language; the UI's is English.
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @After
    fun tearDown() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun `tags read what, who, where, then names no tag answers to`() {
        val shown = MoodTagLook.byCategory(listOf("Seaside", "Gone", "Cousins", "Baking", "Also gone"), book)

        assertEquals(listOf("Baking", "Cousins", "Seaside", "Gone", "Also gone"), shown)
    }

    @Test
    fun `each category keeps the tag list's order`() {
        // The list holds Baking before Choir, and Library before Seaside.
        val shown = MoodTagLook.byCategory(listOf("Seaside", "Choir", "Library", "Baking"), book)

        assertEquals(listOf("Baking", "Choir", "Library", "Seaside"), shown)

        val reordered = book.copy(tags = listOf(book.tags[1], book.tags[0]) + book.tags.drop(2))
        assertEquals(listOf("Choir", "Baking"), MoodTagLook.byCategory(listOf("Baking", "Choir"), reordered))
    }

    @Test
    fun `old names show as the tag they map to, once`() {
        val shown = MoodTagLook.byCategory(listOf("Bakery", "Baking", "old library", "Gone", "Gone"), book)

        assertEquals(listOf("Baking", "Library", "Gone"), shown)
    }

    @Test
    fun `a day in a sentence reads today, yesterday, or on its date`() {
        assertEquals("today", MoodText.dayInSentence(today, today))
        assertEquals("yesterday", MoodText.dayInSentence(today.minusDays(1), today))
        assertEquals("on Saturday 14 November", MoodText.dayInSentence(LocalDate.of(2026, 11, 14), today))
        assertEquals("on Friday 14 November 2025", MoodText.dayInSentence(LocalDate.of(2025, 11, 14), today))

        // A heading says Today; a sentence never does ("No check-in on Yesterday" can't happen).
        assertEquals("Today", MoodText.dayTitle(today, today))
        assertEquals("Yesterday", MoodText.dayTitle(today.minusDays(1), today))
        assertEquals("Saturday 14 November", MoodText.dayTitle(LocalDate.of(2026, 11, 14), today))
        assertEquals("No check-in yet today", MoodText.noCheckIn(today, today))
        assertEquals("No check-in yesterday", MoodText.noCheckIn(today.minusDays(1), today))
        assertEquals("No check-in on Saturday 14 November", MoodText.noCheckIn(LocalDate.of(2026, 11, 14), today))
        assertEquals("Add a check-in to yesterday", MoodText.addTo(today.minusDays(1), today))
        assertEquals("Add a check-in to Saturday 14 November", MoodText.addTo(LocalDate.of(2026, 11, 14), today))
    }

    @Test
    fun `the pill and the band read in plain words`() {
        assertEquals("No check-in yet today", MoodText.pill(0, null))
        assertEquals("2 today · 4.5", MoodText.pill(2, 4.5))
        assertEquals("Better than your usual day so far", MoodText.bandWords(DayBand.BETTER, isToday = true))
        assertEquals("A usual day for you", MoodText.bandWords(DayBand.USUAL, isToday = false))
        assertEquals("Lower than your usual day", MoodText.bandWords(DayBand.LOWER, isToday = false))
        assertNull(MoodText.bandWords(DayBand.UNKNOWN, isToday = true))
    }
}
