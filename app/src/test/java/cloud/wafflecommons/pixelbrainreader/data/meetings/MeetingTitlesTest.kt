package cloud.wafflecommons.pixelbrainreader.data.meetings

import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.work.ErrorLookup
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** A meeting's title stays off a shared screen (15.1's MT): its time stays, everything else reads as before. */
class MeetingTitlesTest {

    private val day = LocalDate.of(2026, 12, 29)

    private fun entry(content: String, event: String? = null, on: LocalDate = day) =
        TimelineEntryEntity(date = on, time = LocalTime.of(10, 0), content = content, googleEventId = event)

    @Test
    fun `a calendar entry says only that it's a meeting while the screen is shared`() {
        val meeting = entry("[Work] Planning (room 2)", event = "e1")

        assertEquals("[Work] Planning (room 2)", MeetingTitles.shown(meeting, shared = false))
        assertEquals("Meeting", MeetingTitles.shown(meeting, shared = true))
        assertTrue(MeetingTitles.hides(meeting, shared = true))
        assertFalse(MeetingTitles.hides(meeting, shared = false))
    }

    @Test
    fun `the line the meeting's note leaves loses its link, which names the meeting`() {
        val note = entry("${MeetingPrep.NOTE_LINE} → [[2026-12-29 Planning]]")

        assertEquals("📝 Compte rendu → [[2026-12-29 Planning]]", MeetingTitles.shown(note, shared = false))
        assertEquals("📝 Compte rendu", MeetingTitles.shown(note, shared = true))
    }

    @Test
    fun `a calendar line from before the ids is a meeting too, on its days only`() {
        assertEquals("Meeting", MeetingTitles.shown(entry("[Work] Planning", on = LocalDate.of(2026, 6, 3)), shared = true))
        // Later, a line of that shape is the owner's own.
        assertEquals("[Work] Planning", MeetingTitles.shown(entry("[Work] Planning"), shared = true))
    }

    @Test
    fun `the prep keeps the meeting's time alone on a shared screen, its notes quote the title`() {
        val meeting = entry("[Work] Planning (room 2)", event = "e1")
        val prep = MeetingPrepResult(
            entry = meeting,
            topic = "Planning",
            notes = listOf(ErrorLookup.Occurrence("10_Journal/2026-12-22.md", "10:00 [Work] «Planning» (room 2)", viaWords = true)),
            decisions = listOf(LogEntry(at = day.atTime(9, 0), kind = LogKind.DECISION, text = "Planning moves to Monday")),
            workHidden = false,
            workLabel = "Pro",
            projectRoot = null
        )

        assertEquals(prep, prep.onScreen(shared = false))
        val shown = prep.onScreen(shared = true)
        assertEquals("Meeting", shown.topic)
        assertTrue(shown.notes.isEmpty() && shown.decisions.isEmpty() && shown.workHidden)
        assertEquals("its time stays", meeting.time, shown.entry.time)
    }

    @Test
    fun `any other line reads the same on a shared screen`() {
        for (line in listOf("Cinema", "Met a friend → [[A film]]", "📝 A note to self", "🎮 Hades · 2 h 05")) {
            assertEquals(line, MeetingTitles.shown(entry(line), shared = true))
            assertFalse(line, MeetingTitles.hides(entry(line), shared = true))
        }
    }
}
