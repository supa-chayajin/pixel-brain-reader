package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.random.Random

/** The day files' ids and Room rows (13.5, MD5, default 18). */
class MoodDayFilesTest {

    private val day = LocalDate.of(2026, 11, 29)

    private fun entry(time: String, score: Int = 4, id: String? = null, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntryDto(time, score, "🙂", activities, note, id)

    /** A generator that always draws [value]. */
    private fun always(value: Int) = object : Random() {
        override fun nextBits(bitCount: Int): Int = value ushr (32 - bitCount)
    }

    @Test
    fun `ids are 8 lowercase hex characters`() {
        val random = Random(2026)
        repeat(1_000) {
            val id = MoodEntryIds.newId(random)
            assertEquals(id, MoodEntryIds.LENGTH, id.length)
            assertTrue(id, id.all { it in '0'..'9' || it in 'a'..'f' })
            assertTrue(id, MoodEntryIds.isValid(id))
        }
        // The extremes are still 8 characters.
        assertEquals("ffffffff", MoodEntryIds.newId(always(-1)))
        assertEquals("00000000", MoodEntryIds.newId(always(0)))
        // What isn't an id: nothing, blank, spaced, a position key, too long.
        listOf(null, "", " ", "a b", "#1", "x".repeat(33)).forEach { assertTrue("$it", !MoodEntryIds.isValid(it)) }
        assertTrue(MoodEntryIds.isValid("x".repeat(32)))
    }

    @Test
    fun `assign keeps valid ids and gives missing, invalid and repeated ones new ones`() {
        val draws = ArrayDeque(listOf("0000000a", "0000000b", "0000000c", "0000000d"))
        val assigned = MoodEntryIds.assign(
            listOf(entry("08:00", id = "3fa9c2d1"), entry("09:00"), entry("10:00", id = "#2"), entry("11:00", id = "3fa9c2d1"), entry("12:00", id = " ")),
            next = { draws.removeFirst() }
        )
        assertEquals(listOf("3fa9c2d1", "0000000a", "0000000b", "0000000c", "0000000d"), assigned.map { it.id })
        assertEquals(listOf("08:00", "09:00", "10:00", "11:00", "12:00"), assigned.map { it.time })
        // A day whose entries all have their ids is unchanged.
        assertEquals(assigned, MoodEntryIds.assign(assigned) { error("no id is needed") })
    }

    @Test
    fun `a new id never collides with the day's ids`() {
        // The first draw is a later entry's id, the third the id just given: both drawn again.
        val draws = ArrayDeque(listOf("bbbbbbbb", "cccccccc", "cccccccc", "dddddddd"))
        val assigned = MoodEntryIds.assign(
            listOf(entry("08:00"), entry("09:00"), entry("10:00", id = "bbbbbbbb")),
            next = { draws.removeFirst() }
        )
        assertEquals(listOf("cccccccc", "dddddddd", "bbbbbbbb"), assigned.map { it.id })
    }

    @Test
    fun `row keys are the id, else #position`() {
        val keys = MoodEntryIds.rowKeys(
            listOf(entry("08:00", id = "3fa9c2d1"), entry("09:00"), entry("10:00", id = "#7"), entry("11:00", id = "0b7e44a9"))
        )
        assertEquals(listOf("3fa9c2d1", "#1", "#2", "0b7e44a9"), keys)
    }

    @Test
    fun `a repeated id is stored only on the first row`() {
        val rows = MoodRows.of(day, listOf(entry("08:40", id = "a1b2c3d4"), entry("08:40", id = "a1b2c3d4")))
        assertEquals(listOf("a1b2c3d4", "#1"), rows.map { it.entryKey })
        assertEquals(listOf("a1b2c3d4", null), rows.map { it.entryId })
        assertEquals(listOf(0, 1), rows.map { it.position })
        // The twin reads without an id: a fix of it goes by its content and place, never to the first.
        assertEquals("", MoodRows.toEntry(rows[1]).id)
        assertEquals("#1", MoodRows.toEntry(rows[1]).key)
        assertEquals(1, MoodRows.toEntry(rows[1]).position)
        assertEquals("a1b2c3d4", MoodRows.toEntry(rows[0]).id)
    }

    @Test
    fun `an unchanged file gives equal rows, with or without ids`() {
        val withIds = listOf(entry("08:40", id = "3fa9c2d1", activities = listOf("Baking")), entry("21:05", score = 2, note = "short note"))
        assertEquals(MoodRows.of(day, withIds), MoodRows.of(day, withIds.map { it.copy() }))
        val withoutIds = listOf(entry("08:40"), entry("08:40"))
        val first = MoodRows.of(day, withoutIds)
        assertEquals(first.toSet(), MoodRows.of(day, withoutIds).toSet())
        // Two same-minute check-ins are two rows, never merged; the timestamp only orders them.
        assertEquals(2, first.toSet().size)
        assertEquals(LocalDateTime.of(day, LocalTime.of(8, 40)).toEpochSecond(ZoneOffset.UTC) * 1000, first[0].timestamp)
        assertEquals(first[0].timestamp, first[1].timestamp)
    }

    @Test
    fun `the rows don't follow the phone's zone`() {
        val entries = listOf(entry("08:40", id = "3fa9c2d1"), entry("21:05", score = 2))
        val saved = TimeZone.getDefault()
        val rowsBy = try {
            listOf("Europe/Paris", "America/New_York", "Asia/Tokyo").map { zone ->
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                MoodRows.of(day, entries)
            }
        } finally {
            TimeZone.setDefault(saved)
        }
        // A trip never makes the reconcile rewrite every day: the same file gives the same rows anywhere.
        assertEquals(1, rowsBy.toSet().size)
        assertEquals(LocalDateTime.of(day, LocalTime.of(21, 5)).toEpochSecond(ZoneOffset.UTC) * 1000, rowsBy[0][1].timestamp)
    }

    @Test
    fun `a time in the hour a spring-forward skips keeps its place`() {
        val springForward = LocalDate.of(2027, 3, 28)
        val saved = TimeZone.getDefault()
        val rows = try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))
            MoodRows.of(springForward, listOf(entry("02:30"), entry("03:15")))
        } finally {
            TimeZone.setDefault(saved)
        }
        // 02:30 doesn't exist in Paris that night: read as a zone's instant it became 03:30.
        assertTrue(rows[0].timestamp < rows[1].timestamp)
    }

    @Test
    fun `a time is kept as Room keeps it, an unreadable one as noon`() {
        assertEquals("08:40", MoodRows.normalizedTime("08:40"))
        assertEquals("08:40", MoodRows.normalizedTime("08:40:59"))
        assertEquals("12:00", MoodRows.normalizedTime("later"))
        assertEquals("12:00", MoodRows.of(day, listOf(entry("later"))).single().time)
    }

    @Test
    fun `only yyyy-MM-dd json names are day files`() {
        assertEquals(day, MoodFiles.dateOf("2026-11-29.json"))
        assertEquals(LocalDate.of(2024, 2, 29), MoodFiles.dateOf("2024-02-29.json"))
        listOf(
            "config.json",
            "2026-11-29.json.corrupt-1764400000000",
            "2026-02-30.json",
            "2026-11-29.JSON",
            "2026-11-29.txt",
            "26-11-29.json",
            "2026-1-129.json",
            "2026_11_29.json",
            "+2026-1-29.json",
            " 2026-11-29.json"
        ).forEach { assertNull(it, MoodFiles.dateOf(it)) }
        assertEquals("10_Journal/data/health/mood/2026-11-29.json", MoodFiles.path(day))
    }

    @Test
    fun `a tag holding a comma survives Room`() {
        val rows = MoodRows.of(day, listOf(entry("08:40", activities = listOf("Baking, with Cousins", "Library", ""))))
        assertEquals(listOf("Baking, with Cousins", "Library"), MoodRows.tagsOf(rows.single()))
        assertEquals(listOf("Baking, with Cousins", "Library"), MoodRows.toEntry(rows.single()).activities)
    }

    @Test
    fun `the Mood Meter's part survives Room, and an unchanged file gives equal rows`() {
        val entries = listOf(
            MoodEntryDto("08:00", 3, "😐", id = "aaaaaaaa", energy = "high", quadrant = "tense", feelings = listOf("anxious", "worried")),
            MoodEntryDto("09:00", 5, "🤩", id = "bbbbbbbb", energy = "low", feelings = listOf("relaxed")),
            // Without it: as before v14.
            entry("10:00")
        )
        val rows = MoodRows.of(day, entries)

        assertEquals(listOf("high", "low", ""), rows.map { it.energy })
        assertEquals(listOf("tense", "", ""), rows.map { it.quadrant })
        val shown = rows.map(MoodRows::toEntry)
        assertEquals(listOf("high", "low", null), shown.map { it.energy })
        assertEquals(listOf("tense", null, null), shown.map { it.quadrant })
        assertEquals(listOf(listOf("anxious", "worried"), listOf("relaxed"), emptyList()), shown.map { it.feelings })
        assertEquals(rows, MoodRows.of(day, entries))
    }

    @Test
    fun `a feelings word holding a comma survives Room, blanks dropped`() {
        val row = MoodRows.of(day, listOf(MoodEntryDto("08:00", 4, "🙂", feelings = listOf("calm, mostly", " ", "content")))).single()

        assertEquals(listOf("calm, mostly", "content"), MoodRows.feelingsOf(row))
        assertEquals(listOf("calm, mostly", "content"), MoodRows.toEntry(row).feelings)
    }
}
