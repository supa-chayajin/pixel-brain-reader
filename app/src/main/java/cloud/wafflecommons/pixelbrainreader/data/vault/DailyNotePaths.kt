package cloud.wafflecommons.pixelbrainreader.data.vault

import cloud.wafflecommons.pixelbrainreader.data.daily.RetroactiveBurn
import java.time.LocalDate

/**
 * DA (15.0, the owner's R20–R21): where a day's daily note is. The phone writes it at the top of
 * `10_Journal/`; each month is later archived under `90_Archives/91_Journal/` (`yyyy/MM/` today), and an
 * archived daily note keeps its dated file name. [VaultSchema.isDailyNote] keeps its meaning: the live
 * note the phone burns. Pure.
 */
object DailyNotePaths {

    const val JOURNAL = "10_Journal/"
    const val ARCHIVE = "90_Archives/91_Journal/"

    /** The folders whose dated notes are daily notes, the live one first. */
    val ROOTS: List<String> = listOf(JOURNAL, ARCHIVE)

    /** The live note's path, where the phone writes the day. */
    fun livePath(day: LocalDate): String = "$JOURNAL$day.md"

    /**
     * The day a daily note's [path] names: `10_Journal/yyyy-MM-dd.md`, or a dated name anywhere under
     * `90_Archives/91_Journal/`. Null for any other note: a Weekly note, a worklog, a `.md.enc`, a dated
     * name anywhere else, a date that doesn't exist.
     */
    fun dayOf(path: String): LocalDate? {
        val normalized = path.replace('\\', '/').trimStart('/')
        val name = normalized.substringAfterLast('/')
        if (!RetroactiveBurn.isNoteName(name)) return null
        val folder = normalized.removeSuffix(name)
        val inPlace = folder == JOURNAL || (folder.startsWith(ARCHIVE) && folder.split('/').none { it.equals(WEEKLY, ignoreCase = true) })
        if (!inPlace || MirrorNotes.isWorklog(normalized)) return null
        return runCatching { LocalDate.parse(name.removeSuffix(".md")) }.getOrNull()
    }

    /** True for an archived daily note. */
    fun isArchived(path: String): Boolean = path.replace('\\', '/').trimStart('/').startsWith(ARCHIVE) && dayOf(path) != null

    /**
     * True for a daily note, live ([VaultSchema.isDailyNote]) or archived: what Due today, boards, meetings
     * and objectives leave out (DB, R23). The vault rules keep [VaultSchema.isDailyNote]: the archive gives
     * an archived note the standard frontmatter, and the vault's own linter expects it there.
     */
    fun isDaily(path: String): Boolean = VaultSchema.isDailyNote(path) || isArchived(path)

    /**
     * One path per day among [paths]: the live note first (R21), else the archive's shortest path, then
     * the first in alphabetical order, so a day's pick is the same every time.
     */
    fun byDay(paths: Collection<String>): Map<LocalDate, String> =
        paths.mapNotNull { path -> dayOf(path)?.let { it to path } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, candidates) -> candidates.minWith(PICK_ORDER) }

    private const val WEEKLY = "Weekly"

    private val PICK_ORDER: Comparator<String> = compareBy<String>({ !it.startsWith(JOURNAL) }, { it.length }, { it })
}
