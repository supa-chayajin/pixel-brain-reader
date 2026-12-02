package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import cloud.wafflecommons.pixelbrainreader.data.review.ReviewWeek
import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import java.time.LocalDate

/**
 * The security watch over a report's period (13.6, WM1): the weeks it wrote a note for, and the
 * distinct advisories their notes listed (one still open for four weeks counts once).
 */
data class SecurityWatchFigures(val weeks: Int, val advisories: Int)

/** What a week's watch found: one result per package asked, in the watchlist's order. */
data class SecurityWatchRun(val watchlist: Watchlist, val results: List<PackageResult>) {
    val advisories: Int get() = results.sumOf { (it as? PackageResult.Found)?.advisories?.size ?: 0 }
    val unchecked: Int get() = results.count { it is PackageResult.Failed }

    /** Nothing came back at all, and trying again may help: no note, another try. */
    val worthRetrying: Boolean
        get() = results.none { it is PackageResult.Found } && results.any { it is PackageResult.Failed && it.transient }
}

/**
 * The security watch's weekly note (13.6, WM1), in French: `Security watch/<yyyy>-W<ww>.md` (the ISO
 * week and its week-based year) in the first work folder, the inbox without work folders. Each
 * package of the watchlist gets its section; each advisory its id linked to osv.dev's page, a
 * one-line summary, its severity when given, the affected and fixed versions. Everything osv.dev
 * wrote is already made safe ([SafeText]); versions and names sit in code spans. Pure.
 */
object SecurityWatchNote {

    const val FOLDER_NAME = "Security watch"
    const val TAG = "veille-securite"
    const val WEEK_KEY = "week"
    const val ADVISORIES_KEY = "advisories"
    const val PACKAGES_KEY = "packages"

    /** Advisories listed per package, newest first; the rest are counted. */
    const val PER_PACKAGE = 20

    private val NOTE_NAME = Regex("""^(\d{4})-W(\d{2})\.md$""")

    /** An advisory's link as [render] writes it: its id between osv.dev's fixed prefix and the closing parenthesis. */
    private val ADVISORY_LINK = Regex("""\(https://osv\.dev/vulnerability/([A-Za-z0-9._:-]+)\)""")

    fun folder(workFolders: List<String>): String {
        val first = workFolders.firstOrNull()?.trim('/')?.takeIf { it.isNotEmpty() } ?: VaultSchema.INBOX_FOLDER
        return "$first/$FOLDER_NAME"
    }

    fun path(week: ReviewWeek, workFolders: List<String>): String = "${folder(workFolders)}/${week.key}.md"

    /** The week of a note in [folder]; null for any other file. */
    fun weekOf(path: String, folder: String): ReviewWeek? {
        if (!path.startsWith("$folder/")) return null
        val match = NOTE_NAME.matchEntire(path.removePrefix("$folder/")) ?: return null
        return try {
            ReviewWeek(match.groupValues[1].toInt(), match.groupValues[2].toInt()).also { it.monday }
        } catch (e: Exception) {
            null
        }
    }

    /** The advisories a written note counted (its frontmatter); null when it doesn't say. */
    fun advisoriesOf(content: String): Int? = FrontmatterLines.get(content, ADVISORIES_KEY)?.trim()?.toIntOrNull()

    /** The ids of the advisories a written note lists: its osv.dev links. */
    fun advisoryIdsOf(content: String): Set<String> =
        ADVISORY_LINK.findAll(content).map { it.groupValues[1] }.filter(OsvAdvisories::isId).toSet()

    /**
     * The evidence report's line (13.6, WM1): the watch's notes in [folder] whose week starts in
     * [start]..[end], from their path, and the distinct advisories they list (their links); null
     * when there is none.
     */
    fun figures(notes: List<Pair<String, String>>, folder: String, start: LocalDate, end: LocalDate): SecurityWatchFigures? {
        val inPeriod = notes.mapNotNull { (path, content) ->
            weekOf(path, folder)?.takeIf { it.monday in start..end }?.let { it.key to content }
        }.toMap()
        if (inPeriod.isEmpty()) return null
        val advisories = inPeriod.values.flatMapTo(HashSet()) { advisoryIdsOf(it) }
        return SecurityWatchFigures(weeks = inPeriod.size, advisories = advisories.size)
    }

    fun title(week: ReviewWeek): String = "Veille sécurité — semaine ${week.week} (${week.weekBasedYear})"

    fun render(week: ReviewWeek, run: SecurityWatchRun, generated: LocalDate, at: String): String = buildString {
        val title = title(week)
        val asked = run.results.size
        append(
            VaultSchema.frontmatter(
                title = title,
                path = at,
                date = generated,
                // Archived from the start: no work tool counts it as work in progress or done
                // (handovers, boards, the evidence report's completed work and Nano's facts).
                status = VaultSchema.defaultStatus(VaultSchema.TYPE_ARCHIVE),
                tags = listOf(TAG),
                extra = listOf(WEEK_KEY to week.key, ADVISORIES_KEY to run.advisories.toString(), PACKAGES_KEY to asked.toString())
            )
        )
        append('\n').append("# ").append(title).append("\n\n")
        // The path in a code span: a reader never turns "watchlist.md" into a link.
        append("> Généré le ").append(generated).append(" à partir de la liste de surveillance (`")
            .append(SecurityWatchlist.PATH).append("`) et d'osv.dev : ")
            .append(count(asked, "paquet interrogé", "paquets interrogés")).append(", ")
            .append(count(run.advisories, "alerte", "alertes")).append(".\n")
        append("> Les textes viennent d'osv.dev, abrégés : vérifiez chaque alerte sur sa page.\n\n")

        run.results.filterIsInstance<PackageResult.Found>().forEach { found -> section(found) }

        val failed = run.results.filterIsInstance<PackageResult.Failed>()
        if (failed.isNotEmpty()) {
            append("## Non vérifiés\n\n")
            failed.forEach { failure ->
                append("- ").append(label(failure.pkg)).append(" — ")
                append(if (failure.transient) "osv.dev n'a pas répondu (réseau ou service occupé)." else "refusé par osv.dev (écosystème, nom ou version à vérifier).")
                append('\n')
            }
            append('\n')
        }
        val notes = listOfNotNull(
            run.watchlist.unreadable.takeIf { it > 0 }?.let { count(it, "ligne illisible ignorée", "lignes illisibles ignorées") },
            run.watchlist.overLimit.takeIf { it > 0 }?.let {
                count(it, "paquet non interrogé", "paquets non interrogés") + " (au-delà de ${SecurityWatchlist.MAX_PACKAGES})"
            }
        )
        if (notes.isNotEmpty()) {
            append("## Liste de surveillance\n\n")
            notes.forEach { append("- ").append(it).append('\n') }
            append('\n')
        }
    }

    private fun StringBuilder.section(found: PackageResult.Found) {
        append("## ").append(label(found.pkg)).append("\n\n")
        // An advisory left out is still an advisory: "none known" only when nothing was.
        if (found.advisories.isEmpty() && found.skipped == 0) {
            append(if (found.pkg.version != null) "Aucune alerte connue pour cette version." else "Aucune alerte connue.").append('\n')
        }
        found.advisories.take(PER_PACKAGE).forEach { advisory ->
            append("- [").append(advisory.id).append("](").append(advisory.link).append(')')
            if (advisory.summary.isNotEmpty()) append(" — ").append(advisory.summary)
            append('\n')
            val about = listOfNotNull(
                advisory.severity?.let { "Gravité : `$it`" },
                advisory.published?.let { "publiée le $it" }
            )
            if (about.isNotEmpty()) append("  - ").append(about.joinToString(" · ")).append('\n')
            if (advisory.affected.isNotEmpty()) {
                append("  - Versions touchées : ").append(advisory.affected.joinToString(", ") { "`$it`" }).append('\n')
            }
            append("  - Corrigée en : ")
                .append(if (advisory.fixed.isEmpty()) "aucune version corrigée connue" else advisory.fixed.joinToString(", ") { "`$it`" })
                .append('\n')
        }
        val more = found.advisories.size - PER_PACKAGE
        if (more > 0) append("- … et ").append(count(more, "autre alerte", "autres alertes")).append(" sur osv.dev\n")
        if (found.truncated) append("- osv.dev en connaît davantage : seules les premières pages ont été lues.\n")
        if (found.skipped > 0) append("- ").append(count(found.skipped, "alerte écartée", "alertes écartées")).append(" (identifiant illisible)\n")
        append('\n')
    }

    /** "Maven : `org.example:widget` `1.4.2`": the name and version as the watchlist gave them, in code spans. */
    private fun label(pkg: WatchedPackage): String =
        pkg.ecosystem + " : `" + pkg.name + "`" + (pkg.version?.let { " `$it`" } ?: "")

    private fun count(n: Int, one: String, many: String): String = "$n " + if (n <= 1) one else many
}
