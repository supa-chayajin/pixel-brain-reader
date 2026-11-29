package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The tag list and the mapping of old names (13.5, MD13, MD14). */
class MoodTagBookTest {

    private val baking = MoodTag("Baking", "cake", "activities")
    private val choir = MoodTag("Choir", null, "activities")
    private val cousins = MoodTag("Cousins", "groups", "people")
    private val library = MoodTag("Library", null, "places")
    private val seaside = MoodTag("Seaside", "beach_access", "places")
    private val book = MoodTagBook(
        listOf(baking, choir, cousins, library, seaside),
        mapOf("Bakery" to "Baking", "Old library" to "Library")
    )

    private fun row(date: String, vararg tags: String) =
        MoodEntity(0L, date, "09:00", 4, "🙂", tags.joinToString(MoodRows.TAG_SEPARATOR.toString()), null)

    @Test
    fun `a name resolves to itself, through an alias, and through a chain`() {
        assertEquals("Baking", book.resolve("Baking"))
        assertEquals("Baking", book.resolve("baking"))
        assertEquals("Baking", book.resolve("Bakery"))
        assertEquals("Baking", book.resolve("BAKERY"))
        assertEquals(baking, book.tagFor("Bakery"))
        // A name no tag answers to: itself, an old name.
        assertEquals("Old choir", book.resolve("Old choir"))
        assertTrue(book.isOldName("Old choir"))
        assertFalse(book.isOldName("Bakery"))
        val chain = book.copy(aliases = book.aliases + ("Old bakery" to "Bakery"))
        assertEquals("Baking", chain.resolve("Old bakery"))
        // An alias to a tag removed since ends at that name: an old name again.
        val removed = book.copy(tags = book.tags - library)
        assertEquals("Library", removed.resolve("Old library"))
        assertTrue(removed.isOldName("Old library"))
    }

    @Test
    fun `a hand-made loop resolves to the name and every write that would make one is refused`() {
        val looped = MoodTagBook(listOf(baking), mapOf("Old choir" to "Old library", "Old library" to "Old choir"))
        assertEquals("Old choir", looped.resolve("Old choir"))
        assertEquals("Old library", looped.resolve("Old library"))
        assertNull(looped.tagFor("Old choir"))
        assertTrue(MoodTagAliases.hasLoop(looped.aliases))
        assertTrue(MoodTagAliases.hasLoop(mapOf("Old choir" to "old CHOIR")))
        assertFalse(MoodTagAliases.hasLoop(book.aliases))
        // A hand-edited file names a tag as an old name too: mapping back onto it would close a loop.
        val tagAsOldName = MoodTagBook(listOf(baking, choir), mapOf("Baking" to "Bakery"))
        assertNull(MoodTagAliases.mapped(tagAsOldName, "Bakery", into = "Baking"))
        val tagOntoTag = MoodTagBook(listOf(baking, choir), mapOf("Baking" to "Choir"))
        assertNull(MoodTagAliases.merged(tagOntoTag, "Choir", into = "Baking"))
        // A loop the file already held doesn't stop an unrelated edit.
        assertEquals(listOf("Baking", "Choir"), MoodTagAliases.added(looped, choir).tags.map { it.name })
    }

    @Test
    fun `a rename keeps the icon, the category and the place, and maps the old name`() {
        val start = MoodTagBook(listOf(MoodTag("Bakery", "cake", "activities"), choir, library))
        val renamed = MoodTagAliases.renamed(start, "Bakery", " Baking ", shownIconKey = "cake")!!
        assertEquals(listOf(MoodTag("Baking", "cake", "activities"), choir, library), renamed.tags)
        assertEquals(mapOf("Bakery" to "Baking"), renamed.aliases)
        assertEquals("Baking", renamed.resolve("Bakery"))
        // The exact same name is no change.
        assertSame(start, MoodTagAliases.renamed(start, "Bakery", "Bakery", shownIconKey = "cake"))
        // Only the case: no alias, the old spelling already reaches the tag.
        val cased = MoodTagAliases.renamed(start, "Bakery", "bakery", shownIconKey = "cake")!!
        assertEquals("bakery", cased.tags.first().name)
        assertEquals(emptyMap<String, String>(), cased.aliases)
        assertEquals("bakery", cased.resolve("Bakery"))
    }

    @Test
    fun `a rename stores the icon the tag showed when it had none, and keeps a stored one`() {
        val start = MoodTagBook(listOf(MoodTag("Bakery"), MoodTag("Old library", "menu_book", "places")))
        assertEquals(MoodTag("Baking", "cake"), MoodTagAliases.renamed(start, "Bakery", "Baking", shownIconKey = "cake")!!.tags.first())
        assertEquals(
            MoodTag("Library", "menu_book", "places"),
            MoodTagAliases.renamed(start, "Old library", "Library", shownIconKey = "park")!!.tags.last()
        )
        // Nothing shown, nothing stored; the category stays as stored (none).
        assertEquals(MoodTag("Baking"), MoodTagAliases.renamed(start, "Bakery", "Baking", shownIconKey = null)!!.tags.first())
    }

    @Test
    fun `a rename onto another tag's name is refused`() {
        assertNull(MoodTagAliases.renamed(book, "Choir", "baking", null))
        assertNull(MoodTagAliases.renamed(book, "Choir", "   ", null))
        assertNull(MoodTagAliases.renamed(book, "Choir", "x".repeat(MoodTagAliases.MAX_NAME + 1), null))
        assertNull(MoodTagAliases.renamed(book, "Old choir", "Choir practice", null))
        assertEquals(MoodTagNameProblem.TAKEN, MoodTagAliases.nameProblem(book, " SEASIDE "))
        assertNull(MoodTagAliases.nameProblem(book, "Seaside", except = "Seaside"))
        assertEquals(MoodTagNameProblem.BLANK, MoodTagAliases.nameProblem(book, " "))
        assertEquals(MoodTagNameProblem.TOO_LONG, MoodTagAliases.nameProblem(book, "x".repeat(41)))
        assertNull(MoodTagAliases.nameProblem(book, "x".repeat(40)))
    }

    @Test
    fun `names mapped to a renamed tag follow it`() {
        // Old library already reads as Library, and a hand-mapped Seaside too.
        val start = MoodTagBook(listOf(library), mapOf("Old library" to "Library", "Seaside" to "Library"))
        val renamed = MoodTagAliases.renamed(start, "Library", "Seaside", shownIconKey = "menu_book")!!
        assertEquals(listOf(MoodTag("Seaside", "menu_book", "places")), renamed.tags)
        // Seaside is a tag now, so no longer an old name; Library and Old library read as Seaside.
        assertEquals(mapOf("Old library" to "Seaside", "Library" to "Seaside"), renamed.aliases)
        assertEquals("Seaside", renamed.resolve("Old library"))
        assertEquals("Seaside", renamed.resolve("Library"))
    }

    @Test
    fun `a merge drops the tag and maps it to the other`() {
        val merged = MoodTagAliases.merged(book, "Choir", into = "Baking")!!
        assertEquals(listOf("Baking", "Cousins", "Library", "Seaside"), merged.tags.map { it.name })
        assertEquals(mapOf("Bakery" to "Baking", "Old library" to "Library", "Choir" to "Baking"), merged.aliases)
        assertEquals("Baking", merged.resolve("Choir"))
        // Names mapped to the merged tag follow it.
        assertEquals("Seaside", MoodTagAliases.merged(book, "Library", into = "Seaside")!!.resolve("Old library"))
        assertNull(MoodTagAliases.merged(book, "Choir", into = "Choir"))
        assertNull(MoodTagAliases.merged(book, "Old choir", into = "Choir"))
        assertNull(MoodTagAliases.merged(book, "Choir", into = "Old choir"))
    }

    @Test
    fun `an old name is mapped, mapped again, then brought back`() {
        val start = MoodTagBook(listOf(baking, choir, library))
        val mapped = MoodTagAliases.mapped(start, "Old library", into = "Choir")!!
        assertEquals("Choir", mapped.resolve("Old library"))
        val again = MoodTagAliases.mapped(mapped, "Old library", into = "Library")!!
        assertEquals(mapOf("Old library" to "Library"), again.aliases)
        assertNull(MoodTagAliases.mapped(again, "Library", into = "Choir"))
        assertNull(MoodTagAliases.mapped(again, "Bakery", into = "Seaside"))
        val back = MoodTagAliases.broughtBack(again, "Old library", category = "places")!!
        assertEquals(MoodTag("Old library", null, "places"), back.tags.last())
        assertEquals(emptyMap<String, String>(), back.aliases)
        assertEquals("Old library", back.resolve("Old library"))
        assertNull(MoodTagAliases.broughtBack(back, "old LIBRARY", category = null))
        // Names mapped to a brought-back name now resolve to it.
        val chained = MoodTagBook(listOf(baking), mapOf("Bakery" to "Old bakery"))
        assertEquals("Old bakery", MoodTagAliases.broughtBack(chained, "Old bakery", "activities")!!.resolve("Bakery"))
    }

    @Test
    fun `adding an old name again brings it back`() {
        val added = MoodTagAliases.added(book, MoodTag("Bakery", "cake", "activities"))
        assertEquals(MoodTag("Bakery", "cake", "activities"), added.tags.last())
        assertEquals(mapOf("Old library" to "Library"), added.aliases)
        assertEquals("Bakery", added.resolve("Bakery"))
        // A name already a tag, ignoring case: no change.
        assertSame(book, MoodTagAliases.added(book, MoodTag("CHOIR")))
    }

    @Test
    fun `an edit keeps the names a check-in was saved with`() {
        // Saved as Bakery (mapped to Baking), with Cousins and a name no tag answers to.
        val original = listOf("Bakery", "Cousins", "Old choir")
        assertEquals(
            listOf("Bakery", "Old choir", "Library"),
            MoodTagEdits.written(original, picked = listOf("Baking", "Library", "Old choir"), book = book)
        )
        assertEquals(listOf("Seaside"), MoodTagEdits.written(original, picked = listOf("Seaside"), book = book))
        assertEquals(original, MoodTagEdits.written(original, picked = listOf("Baking", "Cousins", "Old choir"), book = book))
    }

    @Test
    fun `usage counts a check-in once per tag through the mapping, with its days`() {
        val rows = listOf(
            row("2026-11-27", "Bakery", "Baking"),
            row("2026-11-28", "Baking"),
            row("2026-11-28", "Baking", "Old choir"),
            row("2026-11-29", "Cousins"),
            row("not a date", "Baking")
        )
        val usage = MoodTagUsage.of(rows, book)
        assertEquals(TagUse(3, 2, LocalDate.of(2026, 11, 28)), usage.byTag["Baking"])
        assertEquals(TagUse(1, 1, LocalDate.of(2026, 11, 28)), usage.byTag["Old choir"])
        assertEquals(TagUse(1, 1, LocalDate.of(2026, 11, 29)), usage.byTag["Cousins"])
        assertNull(usage.byTag["Bakery"])
        assertEquals(TagUse(1, 1, LocalDate.of(2026, 11, 27)), usage.byName["Bakery"])
        assertEquals(TagUse(3, 2, LocalDate.of(2026, 11, 28)), usage.byName["Baking"])
    }

    @Test
    fun `a day's top tags go through the mapping`() {
        val entries = listOf(
            MoodEntry("08:00", 4, "🙂", listOf("Bakery", "Baking", "Cousins")),
            MoodEntry("12:00", 3, "😐", listOf("Baking", "Old library")),
            MoodEntry("18:00", 5, "🤩", listOf("Seaside", "Cousins", ""))
        )
        assertEquals(listOf("Baking", "Cousins", "Library", "Seaside"), book.topOf(entries))
        assertEquals(listOf("Baking"), book.topOf(entries, max = 1))
    }
}
