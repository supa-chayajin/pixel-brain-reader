package cloud.wafflecommons.pixelbrainreader.data.work

import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

// What was typed and never finished, for as long as the app runs: a tap on another tab closes what was
// opened over Daily (15.0), and the system turning dark starts the page again. In memory only: the mission
// log can be encrypted, so its text never goes to the disk in clear.

/** Where a hand-off composer was opened from: a project or a note's folder, and the text it was given. */
data class HandoffPlace(val root: String?, val given: String)

/** What a composer holds: the project picked, the kind (null for a plain note) and the text. */
data class HandoffDraft(val root: String?, val kind: String?, val text: String)

/** The hand-offs typed and not sent, until they are (15.0): each finds its place again when it opens from there. */
@Singleton
class HandoffDrafts @Inject constructor() {
    private val unsent = ConcurrentHashMap<HandoffPlace, HandoffDraft>()

    fun of(place: HandoffPlace): HandoffDraft? = unsent[place]

    /** Keeps [draft]; one with no text of its own (blank, or only what the composer was given) is forgotten. */
    fun keep(place: HandoffPlace, draft: HandoffDraft) {
        if (draft.text.isBlank() || draft.text == DeskHandoffFormat.split(place.given).second) unsent.remove(place) else unsent[place] = draft
    }

    fun sent(place: HandoffPlace) {
        unsent.remove(place)
    }

    fun forget() = unsent.clear()
}

/** What the screen shows of work where a log entry is typed: all of it, nothing (another mode), or nothing on a shared screen. */
data class LogDraftPlace(val workHidden: Boolean, val screenShared: Boolean) {
    companion object {
        fun of(visibility: Visibility) = LogDraftPlace(visibility.hideWork, visibility.screenShareSafe)
    }
}

/** The mission log's sheet as it is filled in: [at], when the entry was started unless picked, and its fields as typed. */
data class LogDraft(
    val at: LocalDateTime,
    val kind: LogKind = LogKind.FACT,
    val text: String = "",
    val role: String? = null,
    val status: String = "",
    val minutes: String = "",
    val requester: String = "",
    val decider: String = "",
    val reference: String = "",
    val tags: String = ""
) {
    /** Nothing typed: a kind, a role or a time picked alone is nothing to find again. */
    val blank: Boolean get() = listOf(text, status, minutes, requester, decider, reference, tags).all { it.isBlank() }

    fun toEntry(): LogEntry = LogEntry(
        at = at,
        kind = kind,
        text = text.trim(),
        role = role,
        status = status.trim().ifEmpty { null },
        minutes = minutes.toIntOrNull()?.takeIf { it > 0 },
        requester = requester.trim().ifEmpty { null },
        decider = decider.trim().ifEmpty { null },
        reference = reference.trim().ifEmpty { null },
        tags = tags.split(' ', ',').map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
    )

    companion object {
        fun of(entry: LogEntry) = LogDraft(
            at = entry.at,
            kind = entry.kind,
            text = entry.text,
            role = entry.role,
            status = entry.status.orEmpty(),
            minutes = entry.minutes?.toString().orEmpty(),
            requester = entry.requester.orEmpty(),
            decider = entry.decider.orEmpty(),
            reference = entry.reference.orEmpty(),
            tags = entry.tags.joinToString(" ")
        )
    }
}

/**
 * The log's new entries typed and not saved, until they are (15.1). Each waits where it was typed and comes
 * back only there: work typed in Work mode never shows in another mode, nor on a shared screen. One typed on
 * after the mode changed under its sheet waits in both. Where two wait, the one typed last comes back first.
 */
@Singleton
class LogDrafts @Inject constructor() {
    /** An entry, and every place it was typed in. */
    class Kept internal constructor(val draft: LogDraft, val places: Set<LogDraftPlace>)

    private val unsaved = mutableListOf<Kept>()

    /** What waits at [place]; null when nothing. */
    @Synchronized
    fun of(place: LogDraftPlace): Kept? = unsaved.lastOrNull { place in it.places }

    /** Keeps [draft], typed at [place], over [before], what the same entry was; null when nothing is typed: it is forgotten. */
    @Synchronized
    fun keep(before: Kept?, draft: LogDraft, place: LogDraftPlace): Kept? {
        unsaved.remove(before)
        return if (draft.blank) null else Kept(draft, before?.places.orEmpty() + place).also { unsaved += it }
    }

    /** Takes [kept] out: it is being saved, or not wanted any more. */
    @Synchronized
    fun take(kept: Kept) {
        unsaved.remove(kept)
    }

    /** Puts back [kept], which couldn't be saved. */
    @Synchronized
    fun putBack(kept: Kept) {
        unsaved += kept
    }

    @Synchronized
    fun forget() = unsaved.clear()
}

/** A runbook being played: since when, the steps played, the note typed for the next one, and the run's own notes. */
data class RunbookRun(
    val startedAt: LocalDateTime,
    val results: List<StepResult> = emptyList(),
    val stepNote: String = "",
    val notes: String = ""
) {
    /** A step played or a note typed: a page only opened leaves nothing. */
    val begun: Boolean get() = results.isNotEmpty() || stepNote.isNotBlank() || notes.isNotBlank()
}

/** The runbooks' runs, until their incident log is written (15.1): one by runbook, given back while its steps are the same. */
@Singleton
class RunbookRuns @Inject constructor() {
    private class Kept(val steps: List<String>, val left: RunbookRun)

    private val unfinished = ConcurrentHashMap<String, Kept>()

    fun of(path: String, steps: List<RunbookStep>): RunbookRun? = unfinished[path]?.takeIf { it.steps == titles(steps) }?.left

    /** Keeps [run]; one with nothing done takes the place of a run of the same [steps] alone (started over). */
    fun keep(path: String, steps: List<RunbookStep>, run: RunbookRun) {
        if (run.begun) unfinished[path] = Kept(titles(steps), run) else if (of(path, steps) != null) unfinished.remove(path)
    }

    fun written(path: String) {
        unfinished.remove(path)
    }

    fun forget() = unfinished.clear()

    /** A step is its title: its text or its command corrected meanwhile, the run goes on with the new one. */
    private fun titles(steps: List<RunbookStep>): List<String> = steps.map { it.title }
}

/** All of it, for a fresh copy of the vault: what was typed for one vault never comes back in another. */
class Unsaved @Inject constructor(
    private val handoffs: HandoffDrafts,
    private val entries: LogDrafts,
    private val runs: RunbookRuns
) {
    fun forget() {
        handoffs.forget()
        entries.forget()
        runs.forget()
    }
}
