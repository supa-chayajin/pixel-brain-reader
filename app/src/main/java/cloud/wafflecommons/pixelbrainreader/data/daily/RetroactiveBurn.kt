package cloud.wafflecommons.pixelbrainreader.data.daily

import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Which boards the 23:50 burn writes (14.1, the owner's Q67).
 *
 * Room keeps every board it ever held, and the burn used to write each one whose note was missing
 * from `10_Journal/`: a daily note the owner archived came back the next night (15 December 2026,
 * 18–31 October written again beside their archived copies). Now an earlier day is only caught up
 * when its own burn didn't run: at most [WINDOW_DAYS] back, its note missing from `10_Journal/`, and
 * no note of its name anywhere else in the vault.
 */
object RetroactiveBurn {
    /** How far back a missing day is still caught up: a week, as the rollover and the games' past days. */
    const val WINDOW_DAYS = 7L

    /** A daily note's file name, wherever it lives: `yyyy-MM-dd.md`. */
    fun noteName(day: LocalDate): String = "$day.md"

    /** True for a daily note's file name, `yyyy-MM-dd.md`. */
    fun isNoteName(name: String): Boolean =
        name.length == NAME_LENGTH && name.endsWith(".md") &&
            runCatching { LocalDate.parse(name.removeSuffix(".md")) }.isSuccess

    /**
     * True when the vault file at [path] (relative to the vault) counts as a daily note found elsewhere:
     * named `yyyy-MM-dd.md`, and none of the desktop's own files named so (14.1 review): a project's
     * worklog (`…/Worklog/yyyy-MM-dd.md`, [MirrorNotes.isWorklog]) or a file in a mirrored repository or
     * memory (`<project>/Repo/…`, `<project>/Claude/…`). A day with only those is still caught up.
     */
    fun countsAsNote(path: String): Boolean {
        val normalized = path.replace('\\', '/').trimStart('/')
        if (!isNoteName(normalized.substringAfterLast('/'))) return false
        if (MirrorNotes.isWorklog(normalized)) return false
        val folders = normalized.split('/').dropLast(1)
        return MIRROR_FOLDERS.none { it in folders }
    }

    /** The folders the desktop's mirrors copy into (`repo_mirror.py`), never the owner's own notes. */
    private val MIRROR_FOLDERS = setOf("Repo", "Claude")

    /**
     * The days among [boards] to burn, oldest first: [today]; a later day whose note is missing
     * ([inJournal] false: a task moved to tomorrow); an earlier day within [WINDOW_DAYS] whose note is
     * missing from the journal and that [existsElsewhere] doesn't find under its name elsewhere in the
     * vault. [existsElsewhere] is asked only for those earlier days.
     */
    fun daysToBurn(
        boards: Collection<LocalDate>,
        today: LocalDate,
        inJournal: (LocalDate) -> Boolean,
        existsElsewhere: (LocalDate) -> Boolean
    ): List<LocalDate> = boards.distinct().sorted().filter { day ->
        when {
            day == today -> true
            day.isAfter(today) -> !inJournal(day)
            ChronoUnit.DAYS.between(day, today) > WINDOW_DAYS -> false
            else -> !inJournal(day) && !existsElsewhere(day)
        }
    }

    private const val NAME_LENGTH = 13
}
