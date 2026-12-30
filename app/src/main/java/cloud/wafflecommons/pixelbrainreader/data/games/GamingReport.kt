package cloud.wafflecommons.pixelbrainreader.data.games

/**
 * The 🎮 section of the personal monthly report (13.6, GV3, French; the weekly note's too until 14.1,
 * Q88): the month's play time and days, the games played most (a link to each page), the rest as one line,
 * and the trophies and achievements earned. A line whose value is 0 is left out; nothing at all is
 * no section. A game whose page left with its console keeps its hours under its plain name (15.1, PL).
 */
object GamingReport {

    const val HEADING = "🎮 Jeux"

    /** The games listed by name; the rest go on one line. */
    const val LISTED = 5

    /** The monthly report's section, heading included; "" when there is no line. */
    fun monthSection(period: GamingPeriod): String {
        val lines = monthLines(period)
        if (lines.isEmpty()) return ""
        return "## $HEADING\n\n" + lines.joinToString("\n") + "\n"
    }

    /** [report] with [section] after it, or [report] unchanged when [section] is empty. */
    fun appended(report: String, section: String): String =
        if (section.isBlank()) report else report.trimEnd() + "\n\n" + section

    /** The section's lines, without its heading. */
    fun monthLines(period: GamingPeriod): List<String> {
        val listed = period.games.take(LISTED)
        val rest = period.games.drop(LISTED)
        val previous = if (period.previousMinutes > 0) GameTimeline.duration(period.previousMinutes) else "rien"
        return listOfNotNull(
            period.minutes.takeIf { it > 0 }?.let { minutes ->
                "- Temps de jeu : ${GameTimeline.duration(minutes)} sur ${count(period.days, "jour", "jours")} " +
                    "(mois précédent : $previous)"
            }
        ) + listed.map { game ->
            val name = GameGuides.wikiLink(game.path, game.title).takeUnless { game.gone } ?: oneLine(game.title)
            "- $name : ${GameTimeline.duration(game.minutes)}"
        } + listOfNotNull(
            rest.takeIf { it.isNotEmpty() }?.let { others -> "- Autres jeux (${others.size}) : ${GameTimeline.duration(others.sumOf { it.minutes })}" },
            listOfNotNull(
                period.trophies.takeIf { it > 0 }?.let { "Trophées : $it" },
                period.achievements.takeIf { it > 0 }?.let { "Succès : $it" }
            ).takeIf { it.isNotEmpty() }?.joinToString(" · ", prefix = "- ")
        )
    }

    private fun count(n: Int, singular: String, plural: String) = "$n " + if (n < 2) singular else plural
}
