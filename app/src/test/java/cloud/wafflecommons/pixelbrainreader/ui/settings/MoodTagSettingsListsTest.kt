package cloud.wafflecommons.pixelbrainreader.ui.settings

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagAliases
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagUsage
import cloud.wafflecommons.pixelbrainreader.data.mood.TagUse
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Settings › Moods' lists (13.5, MD13, MD14): the old tag names, and the icon a rename keeps. */
class MoodTagSettingsListsTest {

    /** A day's Room rows, one per check-in, each check-in its names as written. */
    private fun day(date: String, vararg checkIns: List<String>): List<MoodEntity> =
        MoodRows.of(LocalDate.parse(date), checkIns.map { names -> MoodEntryDto("09:00", 4, "🙂", names) }, ZoneOffset.UTC)

    @Test
    fun `old names are the history's names no tag answers to, unmapped first by uses`() {
        val book = MoodTagBook(
            tags = listOf(MoodTag("Baking", category = "activities"), MoodTag("Library", category = "places")),
            aliases = mapOf("Old library" to "Library")
        )
        val rows = day("2026-11-01", listOf("Baking", "Bakery"), listOf("Choir")) +
            day("2026-11-02", listOf("Bakery", "Old library"), listOf("Bakery")) +
            // A tag's name in another case is that tag, never an old name.
            day("2026-11-03", listOf("Choir", "Seaside", "baking"))

        val old = MoodTagSettingsLists.oldNames(book, MoodTagUsage.of(rows, book))

        // Unmapped by uses (Bakery 3, Choir 2, Seaside 1), then the mapped ones.
        assertEquals(listOf("Bakery", "Choir", "Seaside", "Old library"), old.map { it.name })
        assertEquals(listOf(null, null, null, "Library"), old.map { it.mappedTo })
        assertEquals(TagUse(uses = 3, days = 2, lastDay = LocalDate.parse("2026-11-02")), old.first().use)
        assertEquals(TagUse(uses = 2, days = 2, lastDay = LocalDate.parse("2026-11-03")), old[1].use)
    }

    @Test
    fun `a mapped name lists its tag and its own uses`() {
        val book = MoodTagBook(listOf(MoodTag("Baking"), MoodTag("Library")), aliases = mapOf("Bakery" to "Baking"))
        val rows = day("2026-11-01", listOf("Baking"), listOf("Bakery")) + day("2026-11-04", listOf("Bakery"))
        val usage = MoodTagUsage.of(rows, book)

        val old = MoodTagSettingsLists.oldNames(book, usage).single()

        assertEquals(OldName("Bakery", TagUse(uses = 2, days = 2, lastDay = LocalDate.parse("2026-11-04")), mappedTo = "Baking"), old)
        // The tag itself counts both names' check-ins.
        assertEquals(TagUse(uses = 3, days = 2, lastDay = LocalDate.parse("2026-11-04")), usage.byTag["Baking"])
    }

    @Test
    fun `a removed tag's names come back as old names`() {
        val before = MoodTagBook(listOf(MoodTag("Baking"), MoodTag("Choir")), aliases = mapOf("Bakery" to "Baking"))
        val rows = day("2026-11-01", listOf("Baking"), listOf("Bakery", "Choir"))
        assertEquals(listOf("Bakery"), MoodTagSettingsLists.oldNames(before, MoodTagUsage.of(rows, before)).map { it.name })

        // Remove keeps the mapping: the tag's own name and the name mapped to it reach no tag now.
        val after = before.copy(tags = before.tags.filterNot { it.name == "Baking" })
        val old = MoodTagSettingsLists.oldNames(after, MoodTagUsage.of(rows, after))

        // One use each: A to Z.
        assertEquals(listOf("Bakery", "Baking"), old.map { it.name })
        assertTrue(old.all { it.mappedTo == null })
    }

    @Test
    fun `a rename of a tag on its default icon keeps that icon and its category`() {
        // A starter tag whose default icon also gives it a category of its own: picked in code, so the test names none.
        val starter = MoodTagRepository.DEFAULT_TAGS.first { name ->
            val key = MoodTagIcons.defaultKeyFor(name)
            key != MoodTagIcons.DEFAULT_KEY && MoodTagCategories.guess(key) != MoodTagCategories.guess(MoodTagIcons.DEFAULT_KEY)
        }
        val tag = MoodTag(starter)
        val book = MoodTagBook(listOf(tag))

        val renamed = MoodTagAliases.renamed(book, tag.name, "Baking", MoodTagSettingsLists.shownIconKey(tag))
        assertNotNull(renamed)
        val after = renamed!!.tags.single()

        assertEquals("Baking", after.name)
        assertEquals(MoodTagIcons.resolve(tag).key, MoodTagIcons.resolve(after).key)
        assertEquals(MoodTagCategories.of(tag), MoodTagCategories.of(after))
        // The category stays as stored: none, so "Your tags" never starts comparing a guessed one.
        assertNull(after.category)
        // Without the stored icon the new name would show the generic one, and the guess from it.
        assertEquals(MoodTagIcons.DEFAULT_KEY, MoodTagIcons.resolve(MoodTag("Baking")).key)
        // An icon of its own is the one it keeps.
        assertEquals("piano", MoodTagSettingsLists.shownIconKey(MoodTag("Choir", "piano")))
    }
}
