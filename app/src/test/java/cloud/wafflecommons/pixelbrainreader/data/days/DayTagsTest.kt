package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import org.junit.Assert.assertEquals
import org.junit.Test

/** Days like this (13.6, the owner's answer of 2026-12-02): a day's line and document leave the People tags out. */
class DayTagsTest {

    private val book = MoodTagBook(
        tags = listOf(
            MoodTag("Hiking", icon = "forest", category = "activities"),
            MoodTag("Neighbours", category = "people"),
            // No category: the guess from its icon (the People group's).
            MoodTag("Cousins", icon = "family_restroom"),
            // A People icon, but the owner put it in Places.
            MoodTag("Club", icon = "groups", category = "places")
        ),
        aliases = mapOf("Next door" to "Neighbours")
    )

    @Test
    fun `the People tags stay out, by category or by the icon's guess`() {
        assertEquals(listOf("Hiking", "Club"), DayTags.withoutPeople(listOf("Hiking", "Neighbours", "Cousins", "Club"), book))
    }

    @Test
    fun `an old name follows its tag, and one no tag answers to takes its icon's guess`() {
        assertEquals(emptyList<String>(), DayTags.withoutPeople(listOf("Next door"), book))
        // "Friends" would show the groups icon (People); "Gardening" the generic tag (Activities).
        assertEquals(listOf("Gardening"), DayTags.withoutPeople(listOf("Friends", "Gardening"), book))
    }
}
