package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.review.WeeklyReviewFormat

/**
 * The 🎮 section of the weekly note and of the personal monthly report (13.6, GV3, French): the
 * period's play time and days, the games played most (a link to each page), the rest as one line,
 * and the trophies and achievements earned. A line whose value is 0 is left out; nothing at all is
 * no section.
 */
object GamingReport {

    const val HEADING = "🎮 Jeux"

    /** The games listed by name; the rest go on one line. */
    const val LISTED = 5

    /** The weekly note's lines (its `section` adds the heading). */
    fun weekLines(period: GamingPeriod): List<String> = lines(period, "semaine précédente")

    /** The monthly report's section, heading included; "" when there is no line. */
    fun monthSection(period: GamingPeriod): String {
        val lines = lines(period, "mois précédent")
        if (lines.isEmpty()) return ""
        return "## $HEADING\n\n" + lines.joinToString("\n") + "\n"
    }

    /** [report] with [section] after it, or [report] unchanged when [section] is empty. */
    fun appended(report: String, section: String): String =
        if (section.isBlank()) report else report.trimEnd() + "\n\n" + section

    private fun lines(period: GamingPeriod, previousWord: String): List<String> {
        val listed = period.games.take(LISTED)
        val rest = period.games.drop(LISTED)
        val previous = if (period.previousMinutes > 0) GameTimeline.duration(period.previousMinutes) else "rien"
        return listOfNotNull(
            period.minutes.takeIf { it > 0 }?.let { minutes ->
                "- Temps de jeu : ${GameTimeline.duration(minutes)} sur ${WeeklyReviewFormat.count(period.days, "jour", "jours")} " +
                    "($previousWord : $previous)"
            }
        ) + listed.map { game ->
            "- ${GameGuides.wikiLink(game.path, game.title) ?: oneLine(game.title)} : ${GameTimeline.duration(game.minutes)}"
        } + listOfNotNull(
            rest.takeIf { it.isNotEmpty() }?.let { others -> "- Autres jeux (${others.size}) : ${GameTimeline.duration(others.sumOf { it.minutes })}" },
            listOfNotNull(
                period.trophies.takeIf { it > 0 }?.let { "Trophées : $it" },
                period.achievements.takeIf { it > 0 }?.let { "Succès : $it" }
            ).takeIf { it.isNotEmpty() }?.joinToString(" · ", prefix = "- ")
        )
    }
}
