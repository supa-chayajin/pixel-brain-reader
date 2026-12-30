package cloud.wafflecommons.pixelbrainreader.ui.games

import cloud.wafflecommons.pixelbrainreader.data.games.AchievementRecord
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The game page's achievement lines (13.3, XB2; 15.1: Steam's too): earned first by date, then the others, by id. */
class GamePageLinesTest {

    private val paris = ZoneId.of("Europe/Paris")

    private fun file(titleId: String, title: String, vararg achievements: AchievementRecord) =
        AchievementSetFile(titleId = titleId, title = title, achievements = achievements.toList())

    @Test
    fun `achievement lines put the earned ones first by date, then the others by id`() {
        val ringOfAsh = file(
            "1915865634", "Ring of Ash",
            AchievementRecord("10", "Late Bloomer", gamerscore = 20),
            AchievementRecord("2", "The Hidden Boss", gamerscore = 50, secret = true),
            AchievementRecord("1", "First Steps", gamerscore = 10, earnedAt = "2026-11-02T20:10:00Z"),
            AchievementRecord("4", "Same Night", gamerscore = 10, earnedAt = "2026-11-01T21:00:00Z"),
            AchievementRecord("3", "Lord of Ash", gamerscore = 30, earnedAt = "2026-11-01T20:00:00Z"),
            AchievementRecord("A", "Lettered", gamerscore = 5)
        )

        val lines = achievementLines(listOf(ringOfAsh), paris)

        // Earned: the 1st (3 before 4, by number), then the 2nd; then the others, 2 before 10 (not as text), then a non-numeric id.
        assertEquals(listOf("3", "4", "1", "2", "10", "A"), lines.map { it.record.id })
        assertEquals(LocalDate.of(2026, 11, 1), lines[0].earnedOn)
        assertEquals(LocalDate.of(2026, 11, 2), lines[2].earnedOn)
        assertTrue(lines.drop(3).all { it.earnedOn == null })
        assertTrue(lines.all { it.titleId == "1915865634" && it.setTitle == "Ring of Ash" })
    }

    @Test
    fun `a card says what stays hidden, and that nothing does once all is earned`() {
        assertEquals("3 of 42 · the others stay hidden until you reveal them", earnedLine(3, 42))
        assertEquals("3 of 42 · 30 of 1000 G · the others stay hidden until you reveal them", earnedLine(3, 42, "30 of 1000 G"))
        assertEquals("42 of 42 · all earned", earnedLine(42, 42))
        assertEquals("42 of 42 · 1000 of 1000 G · all earned", earnedLine(42, 42, "1000 of 1000 G"))
    }

    @Test
    fun `two titles on one page keep each line's title`() {
        val one = file("1915865634", "Ring of Ash", AchievementRecord("1", "First Steps", earnedAt = "2026-11-03T20:00:00Z"))
        val legacy = file("1234567890", "Ring of Ash (360)", AchievementRecord("1", "Old Steps", earnedAt = "2026-11-02T20:00:00Z"))

        val lines = achievementLines(listOf(one, legacy), paris)

        assertEquals(listOf("Ring of Ash (360)", "Ring of Ash"), lines.map { it.setTitle })
        assertEquals(listOf("1234567890", "1915865634"), lines.map { it.titleId })
    }

    @Test
    fun `earned dates read in the zone`() {
        // 23:30 UTC on 1 November is 00:30 on 2 November in Paris (UTC+1 in winter).
        val late = file("1915865634", "Ring of Ash", AchievementRecord("7", "Midnight Run", earnedAt = "2026-11-01T23:30:00Z"))

        assertEquals(LocalDate.of(2026, 11, 2), achievementLines(listOf(late), paris).single().earnedOn)
        assertEquals(LocalDate.of(2026, 11, 1), achievementLines(listOf(late), ZoneId.of("UTC")).single().earnedOn)
    }

    @Test
    fun `an earned date that doesn't read counts as not earned`() {
        val odd = file("1915865634", "Ring of Ash", AchievementRecord("5", "Odd Date", earnedAt = "yesterday"))

        assertNull(achievementLines(listOf(odd), paris).single().earnedOn)
    }

    @Test
    fun `a list counts what is earned, its gamerscore, and whether several titles are in it`() {
        val one = file(
            "1915865634", "Ring of Ash",
            AchievementRecord("1", "First Steps", gamerscore = 10, earnedAt = "2026-11-03T20:00:00Z"), AchievementRecord("2", "Lord of Ash", gamerscore = 30)
        )
        val list = AchievementList(achievementLines(listOf(one), paris))
        assertEquals(listOf(1, 10, 40), listOf(list.earned, list.gamerscoreEarned, list.gamerscore))
        assertFalse(list.severalTitles)
        val legacy = file("1234567890", "Ring of Ash (360)", AchievementRecord("1", "Old Steps", gamerscore = 5, earnedAt = "2026-11-02T20:00:00Z"))
        val both = AchievementList(achievementLines(listOf(one, legacy), paris))
        assertTrue(both.severalTitles)
        assertEquals(listOf(2, 15, 45), listOf(both.earned, both.gamerscoreEarned, both.gamerscore))
        assertFalse(AchievementList().severalTitles)
    }

    @Test
    fun `Steam's ids are names, sorted as such, without a gamerscore`() {
        val steam = file(
            "1001", "Ring of Ash", AchievementRecord("ACH_B", "Second"), AchievementRecord("ACH_A", "First"),
            AchievementRecord("ACH_C", "Earned", earnedAt = "2026-11-03T20:00:00Z")
        )
        val list = AchievementList(achievementLines(listOf(steam), paris))
        assertEquals(listOf("ACH_C", "ACH_A", "ACH_B"), list.lines.map { it.record.id })
        assertEquals(1, list.earned)
        assertEquals(0, list.gamerscore)
    }

    @Test
    fun `no file, no line`() {
        assertTrue(achievementLines(emptyList(), paris).isEmpty())
        assertTrue(achievementLines(listOf(file("1915865634", "Ring of Ash")), paris).isEmpty())
    }
}
