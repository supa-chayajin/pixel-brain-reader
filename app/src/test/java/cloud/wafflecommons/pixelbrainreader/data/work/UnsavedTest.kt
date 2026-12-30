package cloud.wafflecommons.pixelbrainreader.data.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** What was typed and never finished, kept in memory (15.1's KT). */
class UnsavedTest {

    private val at = LocalDateTime.of(2026, 12, 29, 14, 5)

    // The mission log's entries.

    @Test
    fun `an entry goes through the sheet unchanged`() {
        val entry = LogEntry(
            at = at, kind = LogKind.DECISION, text = "We keep the old address", role = "Lead", status = "validé", minutes = 45,
            requester = "Direction", decider = "Architecte", reference = "ticket 12", tags = listOf("dns", "prod")
        )

        assertEquals(entry, LogDraft.of(entry.copy(sourceLine = "- the line as read")).toEntry())
    }

    @Test
    fun `what is typed is tidied as it is saved`() {
        val entry = LogDraft(at, text = "  Call  ", status = " ", minutes = "0", tags = "#dns, prod  ").toEntry()

        assertEquals(LogEntry(at = at, kind = LogKind.FACT, text = "Call", tags = listOf("dns", "prod")), entry)
    }

    @Test
    fun `a kind, a role or a time picked alone is nothing to find again`() {
        assertTrue(LogDraft(at, kind = LogKind.REFUSAL, role = "Lead", text = "  ").blank)
        assertFalse(LogDraft(at, reference = "ticket 12").blank)

        val drafts = LogDrafts()
        val call = drafts.keep(null, LogDraft(at, text = "Call"), HERE)
        assertNull(drafts.keep(call, LogDraft(at, text = ""), HERE))
        assertNull("emptied, it is forgotten", drafts.of(HERE))
    }

    @Test
    fun `an entry waits in every place it was typed in, as one`() {
        val drafts = LogDrafts()
        val first = drafts.keep(null, LogDraft(at, text = "First"), HERE)
        val on = checkNotNull(drafts.keep(first, LogDraft(at, text = "First, on"), THERE))
        assertEquals("First, on", drafts.of(HERE)?.draft?.text)
        assertEquals("First, on", drafts.of(THERE)?.draft?.text)

        drafts.take(on)
        assertNull("one entry, not two", drafts.of(HERE) ?: drafts.of(THERE))
    }

    @Test
    fun `where two wait, the one typed last comes first, and the other after it`() {
        val drafts = LogDrafts()
        val first = checkNotNull(drafts.keep(null, LogDraft(at, text = "First"), HERE))
        val second = checkNotNull(drafts.keep(null, LogDraft(at, text = "Second"), HERE))
        assertEquals("Second", drafts.of(HERE)?.draft?.text)

        drafts.keep(first, LogDraft(at, text = "First, on"), HERE)
        assertEquals("First, on", drafts.of(HERE)?.draft?.text)

        // One that couldn't be saved is back at once, and hides nothing.
        drafts.take(second)
        drafts.putBack(second)
        assertEquals("Second", drafts.of(HERE)?.draft?.text)
        drafts.take(second)
        assertEquals("First, on", drafts.of(HERE)?.draft?.text)
    }

    // The runbooks' runs.

    private val steps = listOf(RunbookStep("Stop the server", "Wait for it.", emptyList()), RunbookStep("Start it again", "", emptyList()))
    private val run = RunbookRun(at, results = listOf(StepResult(steps[0], StepStatus.DONE, at, null)), notes = "It was slow")

    @Test
    fun `a run comes back to its own runbook, its steps' words corrected or not`() {
        val runs = RunbookRuns()
        runs.keep(PATH, steps, run)

        assertEquals(run, runs.of(PATH, steps))
        assertEquals(run, runs.of(PATH, listOf(steps[0].copy(body = "Wait ten seconds."), steps[1])))
        assertNull(runs.of("40_Resources/Runbooks/Another.md", steps))
    }

    @Test
    fun `once a step is added, renamed or moved, the run starts over`() {
        val runs = RunbookRuns()
        runs.keep(PATH, steps, run)

        assertNull(runs.of(PATH, steps + RunbookStep("Check it", "", emptyList())))
        assertNull(runs.of(PATH, listOf(steps[0], steps[1].copy(title = "Start it"))))
        assertNull(runs.of(PATH, steps.reversed()))
    }

    @Test
    fun `started over it is forgotten, a page opened on other steps leaves it`() {
        val runs = RunbookRuns()
        runs.keep(PATH, steps, run)

        // The steps read before they changed, still on screen for a moment: nothing was done with them.
        runs.keep(PATH, steps.take(1), RunbookRun(at))
        assertEquals(run, runs.of(PATH, steps))

        runs.keep(PATH, steps, RunbookRun(at))
        assertNull(runs.of(PATH, steps))
    }

    @Test
    fun `a page only opened is no run`() {
        assertFalse(RunbookRun(at).begun)
        assertTrue(RunbookRun(at, stepNote = "Port 80").begun)
        assertTrue(RunbookRun(at, notes = "Slow").begun)
    }

    // All of it.

    @Test
    fun `a fresh copy of the vault forgets them all`() {
        val handoffs = HandoffDrafts()
        val entries = LogDrafts()
        val runs = RunbookRuns()
        val composer = HandoffPlace("20_Projects/a_project", "")
        handoffs.keep(composer, HandoffDraft("20_Projects/a_project", null, "Read the log"))
        entries.keep(null, LogDraft(at, text = "Call"), HERE)
        runs.keep(PATH, steps, run)

        Unsaved(handoffs, entries, runs).forget()

        assertNull(handoffs.of(composer))
        assertNull(entries.of(HERE))
        assertNull(runs.of(PATH, steps))
    }

    private companion object {
        val HERE = LogDraftPlace(workHidden = false, screenShared = false)
        val THERE = LogDraftPlace(workHidden = true, screenShared = false)
        const val PATH = "40_Resources/Runbooks/Restart.md"
    }
}
