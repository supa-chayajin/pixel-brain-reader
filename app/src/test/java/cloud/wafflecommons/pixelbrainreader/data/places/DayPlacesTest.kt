package cloud.wafflecommons.pixelbrainreader.data.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayPlacesTest {

    @Test
    fun `a day's places are stored one per line and read back in order`() {
        val places = listOf("Marseille · Le Panier", "Paris")

        assertEquals("Marseille · Le Panier\nParis", DayPlaces.stored(places))
        assertEquals(places, DayPlaces.of(DayPlaces.stored(places)))
        assertEquals(emptyList<String>(), DayPlaces.of(""))
    }

    @Test
    fun `a place is added once, case and spaces aside, at the end`() {
        val day = listOf("Marseille · Le Panier")

        assertEquals(listOf("Marseille · Le Panier", "Paris"), DayPlaces.added(day, "Paris"))
        assertEquals(day, DayPlaces.added(day, "  marseille  ·   le panier "))
        assertEquals(day, DayPlaces.added(day, "   "))
    }

    @Test
    fun `a name is one line, trimmed and capped`() {
        val added = DayPlaces.added(emptyList(), "Marseille\n·  Le Panier")
        assertEquals(listOf("Marseille · Le Panier"), added)

        val long = DayPlaces.added(emptyList(), "x".repeat(200)).single()
        assertEquals(DayPlaces.MAX_LENGTH, long.length)
        // A face across the limit goes whole, never half of it; one that fits stays.
        val wave = "\uD83C\uDF0A"
        val across = "x".repeat(DayPlaces.MAX_LENGTH - 1) + wave
        assertEquals("x".repeat(DayPlaces.MAX_LENGTH - 1), DayPlaces.added(emptyList(), across).single())
        val fits = "x".repeat(DayPlaces.MAX_LENGTH - 2) + wave
        assertEquals(fits, DayPlaces.cut(fits + "x"))
    }

    @Test
    fun `a place is removed by its name, case aside`() {
        val day = listOf("Marseille · Le Panier", "Paris")

        assertEquals(listOf("Marseille · Le Panier"), DayPlaces.removed(day, "paris"))
        assertEquals(day, DayPlaces.removed(day, "Lyon"))
    }

    @Test
    fun `the places go under their key, every other line of the frontmatter as written`() {
        val note = "---\ndate: 2026-12-19\ntags:\n  - daily\n---\n\n# 2026-12-19\n"

        val written = DayPlaces.intoNote(note, listOf("Marseille · Le Panier", "Paris"))

        assertEquals(
            "---\ndate: 2026-12-19\ntags:\n  - daily\nplaces:\n  - \"Marseille · Le Panier\"\n  - \"Paris\"\n---\n\n# 2026-12-19\n",
            written
        )
        assertEquals(listOf("Marseille · Le Panier", "Paris"), DayPlaces.fromNote(written))
    }

    @Test
    fun `new places replace the key in its place, and no place removes it`() {
        val note = "---\ndate: 2026-12-19\nplaces:\n  - \"Marseille\"\ncustom: kept\n---\nbody\n"

        val replaced = DayPlaces.intoNote(note, listOf("Paris"))
        assertEquals("---\ndate: 2026-12-19\nplaces:\n  - \"Paris\"\ncustom: kept\n---\nbody\n", replaced)

        val removed = DayPlaces.intoNote(replaced, emptyList())
        assertEquals("---\ndate: 2026-12-19\ncustom: kept\n---\nbody\n", removed)
        assertFalse(removed.contains("places"))
    }

    @Test
    fun `a note without a frontmatter it can find is left as it is`() {
        val note = "# 2026-12-19\n\nNo frontmatter here.\n"

        assertEquals(note, DayPlaces.intoNote(note, listOf("Paris")))
        assertTrue(DayPlaces.fromNote(note).isEmpty())
    }

    @Test
    fun `a name with quotes or a colon stays one double-quoted item`() {
        val note = "---\ndate: 2026-12-19\n---\n"

        val written = DayPlaces.intoNote(note, listOf("Saint-Malo: \"Intra-Muros\""))

        assertTrue(written.contains("  - \"Saint-Malo: \\\"Intra-Muros\\\"\"\n"))
        assertEquals(listOf("Saint-Malo: \"Intra-Muros\""), DayPlaces.fromNote(written))
    }
}
