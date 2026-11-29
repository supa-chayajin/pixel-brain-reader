package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate

/** Finding a shown check-in in its day file, and the pure edits (13.5, MD4, MD5). */
class MoodDayEditsTest {

    private val day = LocalDate.of(2026, 11, 29)

    private fun dto(time: String, score: Int = 4, id: String? = null, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntryDto(time, score, "🙂", activities, note, id)

    /** A check-in as the tab shows it from Room. */
    private fun shown(time: String, score: Int = 4, id: String = "", position: Int = -1, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntry(time, score, "🙂", activities, note, id, key = id.ifEmpty { "#$position" }, position = position)

    @Test
    fun `an entry with an id is found by its id`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"))
        // Whatever its content and its place: the file's entry holding that id.
        assertEquals(1, MoodEntryMatch.indexIn(entries, shown("10:30", score = 1, id = "bbbbbbbb", position = 0)))
        assertNull(MoodEntryMatch.indexIn(entries, shown("08:00", id = "cccccccc", position = 0)))
    }

    @Test
    fun `an id-less entry is found at its position, or alone by its content`() {
        val entries = listOf(dto("08:00"), dto("09:00", score = 2), dto("10:00", activities = listOf("Baking")))
        assertEquals(1, MoodEntryMatch.indexIn(entries, shown("09:00", score = 2, position = 1)))
        // Moved since (an earlier check-in went): the only one with its content.
        assertEquals(2, MoodEntryMatch.indexIn(entries, shown("10:00", activities = listOf("Baking"), position = 0)))
        // Compared as Room keeps it: the time normalized, blanks dropped, a blank note as none.
        val written = listOf(dto("08:00:00", activities = listOf("", "Baking"), note = " "))
        assertEquals(0, MoodEntryMatch.indexIn(written, shown("08:00", activities = listOf("Baking"), position = 0)))
        assertNull(MoodEntryMatch.indexIn(entries, shown("11:00", position = 0)))
    }

    @Test
    fun `an id-less entry is found after a write gave the day its ids`() {
        val before = listOf(dto("08:00"), dto("09:00", score = 2))
        val second = MoodRows.toEntry(MoodRows.of(day, before)[1])
        // The widget added a check-in since the tab read Room: every entry of the day now has an id.
        val after = MoodEntryIds.assign(before + dto("12:00", score = 5))
        assertEquals(1, MoodEntryMatch.indexIn(after, second))
    }

    @Test
    fun `two identical id-less twins away from their places are not guessed`() {
        val entries = listOf(dto("08:00", score = 5), dto("08:40"), dto("08:40"))
        assertNull(MoodEntryMatch.indexIn(entries, shown("08:40", position = 0)))
        assertEquals(2, MoodEntryMatch.indexIn(entries, shown("08:40", position = 2)))
    }

    @Test
    fun `the second of two entries sharing an id is fixed by its place, never as the first`() {
        val entries = listOf(dto("08:40", score = 4, id = "a1b2c3d4"), dto("08:40", score = 2, id = "a1b2c3d4"))
        val rows = MoodRows.of(day, entries)
        assertEquals(0, MoodEntryMatch.indexIn(entries, MoodRows.toEntry(rows[0])))
        assertEquals(1, MoodEntryMatch.indexIn(entries, MoodRows.toEntry(rows[1])))
        // Twins of the same content too: by place.
        val same = listOf(dto("08:40", id = "a1b2c3d4"), dto("08:40", id = "a1b2c3d4"))
        assertEquals(1, MoodEntryMatch.indexIn(same, MoodRows.toEntry(MoodRows.of(day, same)[1])))
    }

    @Test
    fun `an update keeps the time and the id`() {
        val entries = listOf(
            dto("08:00", id = "aaaaaaaa"),
            dto("09:15", score = 2, id = "bbbbbbbb", activities = listOf("Choir"), note = "late")
        )
        val updated = MoodDayEdits.updated(entries, 1, score = 4, label = "Good", activities = listOf("Library"), note = null)
        assertEquals(MoodEntryDto("09:15", 4, "Good", listOf("Library"), null, "bbbbbbbb"), updated[1])
        assertEquals(entries[0], updated[0])
    }

    @Test
    fun `a removed entry comes back at its place with its id`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"), dto("10:00", id = "cccccccc"))
        val removed = MoodDayEdits.removed(entries, 1)
        assertEquals(listOf("aaaaaaaa", "cccccccc"), removed.map { it.id })
        assertEquals(entries, MoodDayEdits.restored(removed, entries[1], 1))
        // A place past the end lands last, a negative one first.
        assertEquals(listOf("aaaaaaaa", "cccccccc", "bbbbbbbb"), MoodDayEdits.restored(removed, entries[1], 9).map { it.id })
        assertEquals(listOf("bbbbbbbb", "aaaaaaaa", "cccccccc"), MoodDayEdits.restored(removed, entries[1], -3).map { it.id })
    }

    @Test
    fun `a second restore changes nothing`() {
        val entries = listOf(dto("08:00", id = "aaaaaaaa"), dto("09:00", id = "bbbbbbbb"))
        assertSame(entries, MoodDayEdits.restored(entries, entries[1], 0))
    }

    @Test
    fun `an empty day has no summary`() {
        assertNull(MoodDayEdits.summaryOf(emptyList(), MoodEmojiSets.CLASSIC))
        val summary = MoodDayEdits.summaryOf(listOf(dto("08:00", score = 5), dto("09:00", score = 4)), MoodEmojiSets.CLASSIC)
        assertEquals(4.5, summary!!.averageScore, 1e-9)
        assertEquals("🤩", summary.mainEmoji)
        // A new check-in is appended, never replacing one of the same minute.
        assertEquals(listOf(4, 2), MoodDayEdits.added(listOf(dto("08:00")), dto("08:00", score = 2)).map { it.score })
    }
}
