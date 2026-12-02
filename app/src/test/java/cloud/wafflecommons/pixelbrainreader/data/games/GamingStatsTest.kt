package cloud.wafflecommons.pixelbrainreader.data.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Gaming in the stats (13.6, GV3): play per day, the card, a period, awards and the undated spans. */
class GamingStatsTest {

    private val zone = ZoneId.of("Europe/Paris")
    private fun page(folder: String, title: String) =
        GamePage("30_Areas/Games/$folder/$folder.md", title, emptyList(), GameTemplate.OTHER, GameState.PLAYING, null, null)

    private val tower = page("Glass_Tower", "Glass Tower")
    private val orchard = page("Tin_Orchard", "Tin Orchard")
    private val ring = page("Ring", "Ring of Ash")
    private val vale = page("Ember_Vale", "Ember Vale")
    private val pages = listOf(tower, orchard, ring, vale)
    private val titles = pages.associate { it.path to it.title }

    /** PSN's PPSA1 is the tower; a typed session names its page. */
    private val pageOf: (GameSessionRecord) -> GamePage? = { record ->
        if (record.titleId == "PPSA1") tower else pages.firstOrNull { it.path == record.page }
    }

    private fun manual(page: String, date: String, start: String?, minutes: Int) =
        GameSessionRecord("manual:$page:$date:$start", date, start, minutes, GameSessionRecord.SOURCE_MANUAL, page = page)

    private fun psn(date: String, start: String?, minutes: Int, since: String? = null) =
        GameSessionRecord("psn:PPSA1:$date:$start", date, start, minutes, GameSessionRecord.SOURCE_PSN, titleId = "PPSA1", since = since)

    private val today = LocalDate.of(2026, 12, 2) // a Wednesday

    @Test
    fun `measured play beats typed play, and undated or unplaced play is left out`() {
        val sessions = listOf(
            manual(tower.path, "2026-11-30", "20:00", 60),
            psn("2026-11-30", "20:05", 75),
            manual(orchard.path, "2026-11-30", "22:00", 30),
            // Undated: never in a day.
            psn("2026-11-30", null, 300, since = "2026-11-27T22:40:00Z"),
            // A page that's gone: no line, but its day is play the stats can't name.
            manual("30_Areas/Games/Gone/Gone.md", "2026-12-01", "21:00", 90)
        )
        assertEquals(mapOf(LocalDate.of(2026, 11, 30) to mapOf(tower.path to 75, orchard.path to 30)), GamingStats.minutesByDay(sessions, pageOf))
        assertEquals(setOf(LocalDate.of(2026, 12, 1)), GamingStats.unresolvedDays(sessions, pageOf))
    }

    private val perDay = mapOf(
        // Twelve weeks back, the first Monday counts; the Sunday before doesn't.
        LocalDate.of(2026, 9, 13) to mapOf(ring.path to 500),
        LocalDate.of(2026, 9, 14) to mapOf(tower.path to 5),
        LocalDate.of(2026, 11, 28) to mapOf(orchard.path to 200, vale.path to 20),
        LocalDate.of(2026, 11, 30) to mapOf(tower.path to 75, orchard.path to 30),
        LocalDate.of(2026, 12, 1) to mapOf(ring.path to 120),
        LocalDate.of(2026, 12, 2) to mapOf(tower.path to 10)
    )

    @Test
    fun `the card counts this week, this month, twelve weeks oldest first and the top three`() {
        val card = GamingStats.card(today, perDay, titles, emptyList())
        assertEquals(235, card.weekMinutes)
        assertEquals(130, card.monthMinutes)
        assertEquals(12, card.weeks.size)
        assertEquals(LocalDate.of(2026, 9, 14), card.weeks.first().monday)
        assertEquals(WeekMinutes(LocalDate.of(2026, 9, 14), 5), card.weeks.first())
        assertEquals(WeekMinutes(LocalDate.of(2026, 11, 23), 220), card.weeks[10])
        assertEquals(WeekMinutes(LocalDate.of(2026, 11, 30), 235), card.weeks.last())
        assertEquals(
            listOf(GameMinutes(orchard.path, "Tin Orchard", 230), GameMinutes(ring.path, "Ring of Ash", 120), GameMinutes(tower.path, "Glass Tower", 90)),
            card.top
        )
        assertFalse(card.isEmpty)
        assertTrue(GamingStats.card(today, emptyMap(), titles, emptyList()).isEmpty)
    }

    @Test
    fun `equal play is ordered by title, and a page without a title shows its file name`() {
        val tied = mapOf(today to mapOf(tower.path to 40, ring.path to 40, "30_Areas/Games/Lost_Bell/Lost_Bell.md" to 40))
        assertEquals(listOf("Glass Tower", "Lost Bell", "Ring of Ash"), GamingStats.card(today, tied, titles, emptyList()).top.map { it.title })
    }

    @Test
    fun `awards are dated by their local day`() {
        val trophies = TrophySetFile(
            set = "NPWR00001_00", service = "trophy2",
            trophies = listOf(
                // 23:30 UTC on Sunday is 00:30 on Monday in Paris: this week.
                TrophyRecord(1, earnedAt = "2026-11-29T23:30:00Z"),
                TrophyRecord(2, earnedAt = "2026-12-01T10:00:00Z"),
                TrophyRecord(3)
            )
        )
        val achievements = AchievementSetFile(
            titleId = "1915865634", title = "Tin Orchard",
            achievements = listOf(
                // 23:30 on Sunday in Paris: last week, last month.
                AchievementRecord("1", earnedAt = "2026-11-29T22:30:00Z"),
                // A time without a zone is UTC.
                AchievementRecord("2", earnedAt = "2026-12-02T08:00:00"),
                AchievementRecord("3", earnedAt = "not a time")
            )
        )
        val awards = GamingStats.awards(listOf(trophies), listOf(achievements), zone)
        assertEquals(4, awards.size)
        val card = GamingStats.card(today, emptyMap(), titles, awards)
        assertEquals(2, card.trophiesWeek)
        assertEquals(1, card.trophiesMonth)
        assertEquals(1, card.achievementsWeek)
        assertEquals(1, card.achievementsMonth)
        assertFalse(card.isEmpty)
    }

    @Test
    fun `a period has its minutes, days, games, awards and the period before's minutes`() {
        val awards = listOf(EarnedAward(AwardKind.TROPHY, LocalDate.of(2026, 12, 1)), EarnedAward(AwardKind.ACHIEVEMENT, LocalDate.of(2026, 11, 29)))
        val week = GamingStats.period(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6), perDay, titles, awards, previousMinutes = 220)
        assertEquals(235, week.minutes)
        assertEquals(3, week.days)
        assertEquals(listOf("Ring of Ash" to 120, "Glass Tower" to 85, "Tin Orchard" to 30), week.games.map { it.title to it.minutes })
        assertEquals(1, week.trophies)
        assertEquals(0, week.achievements)
        assertEquals(220, week.previousMinutes)
        assertFalse(week.isEmpty)
        assertEquals(220, GamingStats.minutesBetween(perDay, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)))
        assertTrue(GamingStats.period(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 11), perDay, titles, awards, 0).isEmpty)
    }

    @Test
    fun `the first recorded day and the days an undated record may cover`() {
        val sessions = listOf(
            manual(tower.path, "2026-11-10", "21:00", 60),
            psn("2026-10-02", "20:00", 30),
            // Undated: from the previous sync (23:00 on the 17th in Paris) to its date.
            psn("2026-11-20", null, 300, since = "2026-11-17T22:00:00Z"),
            // A since that doesn't read, or that comes after the date: the date alone.
            psn("2026-11-25", null, 60, since = "soon"),
            psn("2026-11-27", null, 60, since = "2026-11-29T10:00:00Z")
        )
        assertEquals(LocalDate.of(2026, 10, 2), GamingStats.firstRecordedDay(sessions))
        assertNull(GamingStats.firstRecordedDay(sessions.filter { it.since != null }))
        assertEquals(
            setOf(17, 18, 19, 20, 25, 27).map { LocalDate.of(2026, 11, it) }.toSet(),
            GamingStats.undatedDays(sessions, zone)
        )
    }
}
