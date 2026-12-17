package cloud.wafflecommons.pixelbrainreader.data.review

import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceReport
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceScope
import cloud.wafflecommons.pixelbrainreader.data.work.ReportPeriod
import java.time.LocalDateTime
import java.time.YearMonth

/**
 * The monthly reports (D7), written once after a month's last nightly burn (owner, 2026-11-11):
 * the work report in the first work folder (hidden outside Work mode), the personal one in the
 * inbox; without work folders there is no split and the one report goes to the inbox. When the
 * mission log is encrypted, the work report is written encrypted beside it instead (pure).
 */
object MonthlyReports {

    const val FOLDER = "Rapports"

    /** The most recent month whose reports are due at [now]: the current one only from its last night. */
    fun lastDue(now: LocalDateTime): YearMonth {
        val month = YearMonth.from(now)
        return if (now.isBefore(month.atEndOfMonth().atTime(ReviewWeek.DUE_AFTER))) month.minusMonths(1) else month
    }

    /** "Rapport d'activité 2026-10.md", the Evidence screen's own name for the report. */
    fun fileName(month: YearMonth, scope: EvidenceScope): String =
        EvidenceReport.path(ReportPeriod.Month(month), scope).substringAfterLast('/')

    /** Where a plain work report goes: the first work folder's `Rapports/`, else the inbox. */
    fun workPath(month: YearMonth, workFolders: List<String>): String {
        val folder = workFolders.firstOrNull()?.trim('/')?.takeIf { it.isNotEmpty() }
            ?: return EvidenceReport.path(ReportPeriod.Month(month), EvidenceScope.WORK)
        return "$folder/$FOLDER/" + fileName(month, EvidenceScope.WORK)
    }

    /**
     * Where the personal report for [month] goes (written only when work folders split the vault):
     * since 14.1 (the owner's Q91) beside the newest earlier personal report found among [knownPaths]
     * by its name, so once the owner has moved one the next ones follow; the inbox when none is found.
     * An archive folder (`90_…`) never takes one; of two copies of a report, the one out of the inbox.
     */
    fun personalPath(month: YearMonth, knownPaths: Collection<String> = emptyList()): String {
        val name = fileName(month, EvidenceScope.PERSONAL)
        val byName = knownPaths.groupBy { it.substringAfterLast('/') }
        for (back in 1..LOOK_BACK_MONTHS) {
            val earlier = placed(byName[fileName(month.minusMonths(back.toLong()), EvidenceScope.PERSONAL)].orEmpty()) ?: continue
            val folder = earlier.substringBeforeLast('/', missingDelimiterValue = "")
            return if (folder.isEmpty()) name else "$folder/$name"
        }
        return EvidenceReport.path(ReportPeriod.Month(month), EvidenceScope.PERSONAL)
    }

    /**
     * Where [month]'s personal report is, of [knownPaths] (14.1): found by its name wherever the owner
     * moved it, else where [personalPath] puts it; the caller checks it is on disk (an index can lag
     * behind a report just written).
     */
    fun personalCandidates(month: YearMonth, knownPaths: Collection<String>): List<String> {
        val name = fileName(month, EvidenceScope.PERSONAL)
        val found = knownPaths.filter { it.substringAfterLast('/') == name }
        return (listOfNotNull(placed(found)) + personalPath(month, knownPaths) + found).distinct()
    }

    /** The copy of a report that counts: out of an archive, out of the inbox first, then by path. */
    private fun placed(paths: List<String>): String? =
        paths.filter { VaultSchema.typeFor(it) != VaultSchema.TYPE_ARCHIVE }
            .minWithOrNull(compareBy<String>({ VaultSchema.typeFor(it) == VaultSchema.TYPE_INBOX }, { it }))

    /** How far back the newest earlier personal report is looked for. */
    const val LOOK_BACK_MONTHS = 24
}
