package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** The check-in sheet's rules (13.5, MD4, MD17). */
class MoodSheetRulesTest {

    private val today = LocalDate.of(2026, 11, 29)
    private val yesterday = LocalDate.of(2026, 11, 28)
    private val now = LocalDateTime.of(2026, 11, 29, 14, 5, 37)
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
    fun `the chip says Now until a moment is picked`() {
        assertEquals("Now", MoodSheetRules.chipLabel(null, today))
        // A new check-in for today opens on Now: its time is taken at Save.
        assertNull(MoodSheetRules.initialMoment(today, today, null, null, now))
        assertNull(MoodSheetRules.initialMoment(null, today, null, null, now))
    }

    @Test
    fun `a moment today shows Today, another day its date`() {
        assertEquals("Today, 14:05", MoodSheetRules.chipLabel(LocalDateTime.of(2026, 11, 29, 14, 5), today))
        assertEquals("Sat 28 Nov, 14:05", MoodSheetRules.chipLabel(LocalDateTime.of(2026, 11, 28, 14, 5), today))
        assertEquals("Fri 28 Nov 2025, 09:30", MoodSheetRules.chipLabel(LocalDateTime.of(2025, 11, 28, 9, 30), today))
    }

    @Test
    fun `a past day opens at the current time of day on that day`() {
        assertEquals(
            LocalDateTime.of(2026, 11, 28, 14, 5),
            MoodSheetRules.initialMoment(yesterday, today, null, null, now)
        )
    }

    @Test
    fun `editing shows the entry's own day and time`() {
        val entry = MoodEntry("08:40", 4, "🙂", listOf("Baking"), id = "3fa9c2d1", key = "3fa9c2d1", position = 0)

        val moment = MoodSheetRules.initialMoment(yesterday, today, entry, yesterday, now)

        assertEquals(LocalDateTime.of(2026, 11, 28, 8, 40), moment)
        assertEquals("Sat 28 Nov, 08:40", MoodSheetRules.chipLabel(moment, today))
    }

    @Test
    fun `a sheet opened for today keeps asking about now after midnight`() {
        val pastDay = MoodSheetRules.opensOnPastDay(today, today)

        assertFalse(pastDay)
        assertEquals("How are you right now?", MoodSheetRules.title(false, today, pastDay, today))
        // Midnight passes with the sheet open: its chip still says Now, and Save takes the time then.
        assertEquals("How are you right now?", MoodSheetRules.title(false, today, pastDay, today.plusDays(1)))
        // Daily's sheet has no day.
        assertEquals("How are you right now?", MoodSheetRules.title(false, null, MoodSheetRules.opensOnPastDay(null, today), today))
    }

    @Test
    fun `a past day's sheet names its day against the live today, an edit says so`() {
        val pastDay = MoodSheetRules.opensOnPastDay(yesterday, today)

        assertTrue(pastDay)
        assertEquals("How were you yesterday?", MoodSheetRules.title(false, yesterday, pastDay, today))
        assertEquals("How were you on Saturday 28 November?", MoodSheetRules.title(false, yesterday, pastDay, today.plusDays(1)))
        assertEquals("Edit check-in", MoodSheetRules.title(true, yesterday, pastDay, today))
    }

    @Test
    fun `save waits for a face`() {
        assertFalse(MoodSheetRules.canSave(null, null, now))
        assertTrue(MoodSheetRules.canSave(3, null, now))
    }

    @Test
    fun `a future moment can't be saved`() {
        assertFalse(MoodSheetRules.canSave(3, now.plusMinutes(1), now))
        assertTrue(MoodSheetRules.canSave(3, now, now))
        assertTrue(MoodSheetRules.canSave(3, now.minusDays(1), now))
    }

    @Test
    fun `an edit starts with the entry's current tags picked and its old names kept`() {
        val book = MoodTagBook(
            tags = listOf(MoodTag("Baking", null, "activities"), MoodTag("Cousins", null, "people"), MoodTag("Library", null, "places")),
            aliases = mapOf("Bakery" to "Baking")
        )
        val entry = MoodEntry("08:40", 4, "🙂", listOf("Bakery", "Cousins", "Seaside", "seaside"), id = "3fa9c2d1", key = "3fa9c2d1", position = 0)

        val tags = MoodSheetRules.initialTags(entry, book)

        assertEquals(setOf("Baking", "Cousins"), tags.picked)
        assertEquals(listOf("Seaside"), tags.kept)
        assertEquals(SheetTags(emptySet(), emptyList()), MoodSheetRules.initialTags(null, book))
    }
}
