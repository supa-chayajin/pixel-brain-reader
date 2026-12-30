package cloud.wafflecommons.pixelbrainreader.data.games

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The 🎮 section of the weekly note and the personal monthly report (13.6, GV3, French). */
class GamingReportTest {

    private fun game(folder: String, title: String, minutes: Int) = GameMinutes("30_Areas/Games/$folder/$folder.md", title, minutes)

    private fun period(
        minutes: Int,
        days: Int,
        games: List<GameMinutes>,
        trophies: Int = 0,
        achievements: Int = 0,
        previous: Int = 0
    ) = GamingPeriod(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29), minutes, days, games, trophies, achievements, previous)

    @Test
    fun `the month reads in French, each game a link to its page`() {
        val week = period(
            400, 4,
            listOf(game("Glass_Tower", "Glass Tower", 200), game("Ring", "Ring of Ash", 145), game("Tin_Orchard", "Tin Orchard", 55)),
            trophies = 3, achievements = 5, previous = 190
        )
        assertEquals(
            listOf(
                "- Temps de jeu : 6 h 40 sur 4 jours (mois précédent : 3 h 10)",
                "- [[30_Areas/Games/Glass_Tower/Glass_Tower|Glass Tower]] : 3 h 20",
                "- [[30_Areas/Games/Ring/Ring|Ring of Ash]] : 2 h 25",
                "- [[30_Areas/Games/Tin_Orchard/Tin_Orchard|Tin Orchard]] : 55 min",
                "- Trophées : 3 · Succès : 5"
            ),
            GamingReport.monthLines(week)
        )
    }

    @Test
    fun `beyond five games the rest is one line, and a part that is 0 is left out`() {
        // 69, 68, 67, 66, 65 minutes listed; 64 + 63 on one line.
        val games = (1..7).map { game("Game_$it", "Game $it", 70 - it) }
        val lines = GamingReport.monthLines(period(games.sumOf { it.minutes }, 1, games, achievements = 2))
        assertEquals("- Temps de jeu : 7 h 42 sur 1 jour (mois précédent : rien)", lines.first())
        assertEquals("- [[30_Areas/Games/Game_5/Game_5|Game 5]] : 1 h 05", lines[5])
        assertEquals("- Autres jeux (2) : 2 h 07", lines[6])
        assertEquals("- Succès : 2", lines[7])
        assertEquals(8, lines.size)
    }

    @Test
    fun `a title a link can't hold is cleaned, a path a link can't hold is plain text`() {
        val lines = GamingReport.monthLines(period(60, 1, listOf(game("Tower", "Tower [II] | Ember", 30), GameMinutes("30_Areas/Games/A#B/A#B.md", "Tower #2", 30))))
        assertEquals("- [[30_Areas/Games/Tower/Tower|Tower II Ember]] : 30 min", lines[1])
        assertEquals("- Tower #2 : 30 min", lines[2])
    }

    @Test
    fun `a game that left with its console keeps its hours under its plain name`() {
        // 15.1 (PL): a link to its page would lead nowhere.
        val lines = GamingReport.monthLines(period(90, 1, listOf(game("Ring", "Ring of Ash", 60), game("Bricks", "Bricks", 30).copy(gone = true))))
        assertEquals("- [[30_Areas/Games/Ring/Ring|Ring of Ash]] : 1 h", lines[1])
        assertEquals("- Bricks : 30 min", lines[2])
    }

    @Test
    fun `the month's section has its heading and the month before, and nothing gives no section`() {
        val month = period(120, 2, listOf(game("Ring", "Ring of Ash", 120)), previous = 0)
        assertEquals(
            "## 🎮 Jeux\n\n- Temps de jeu : 2 h sur 2 jours (mois précédent : rien)\n- [[30_Areas/Games/Ring/Ring|Ring of Ash]] : 2 h\n",
            GamingReport.monthSection(month)
        )
        assertEquals("", GamingReport.monthSection(period(0, 0, emptyList())))
        assertEquals(listOf("- Trophées : 1"), GamingReport.monthLines(period(0, 0, emptyList(), trophies = 1)))
    }

    @Test
    fun `the section follows the report, or the report stays as it is`() {
        assertEquals("# Rapport\n\nTexte.\n\n## 🎮 Jeux\n\n- x\n", GamingReport.appended("# Rapport\n\nTexte.\n\n", "## 🎮 Jeux\n\n- x\n"))
        assertEquals("# Rapport\n", GamingReport.appended("# Rapport\n", ""))
    }
}
