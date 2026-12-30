package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxTimes
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** One game's play over a period (13.6, GV3). [path]: its page; [gone] (15.1, PL): that page left with its console, so nothing links to it. */
data class GameMinutes(val path: String, val title: String, val minutes: Int, val gone: Boolean = false)

/** One ISO week's play (13.6, GV3): from its [monday]. */
data class WeekMinutes(val monday: LocalDate, val minutes: Int)

enum class AwardKind { TROPHY, ACHIEVEMENT }

/** A trophy or an achievement, dated by the local day it was earned (13.6, GV3). */
data class EarnedAward(val kind: AwardKind, val date: LocalDate)

/**
 * Life Stats' Gaming card (13.6, GV3): this week (ISO Monday → today) and this month (the 1st →
 * today), the [weeks] trend ([GamingStats.WEEKS], oldest first, the current week last), the [top]
 * games over those weeks (at most [GamingStats.TOP_GAMES], most first, then by title), and the
 * trophies and achievements earned this week and this month.
 */
data class GamingCard(
    val weekMinutes: Int = 0,
    val monthMinutes: Int = 0,
    val weeks: List<WeekMinutes> = emptyList(),
    val top: List<GameMinutes> = emptyList(),
    val trophiesWeek: Int = 0,
    val trophiesMonth: Int = 0,
    val achievementsWeek: Int = 0,
    val achievementsMonth: Int = 0
) {
    val isEmpty: Boolean
        get() = weeks.all { it.minutes == 0 } && trophiesWeek + trophiesMonth + achievementsWeek + achievementsMonth == 0
}

/**
 * A period's play for the monthly report (13.6, GV3): its minutes, the [days]
 * played, every game of the period (most first), the awards earned in it, and the period before's
 * minutes.
 */
data class GamingPeriod(
    val from: LocalDate,
    val to: LocalDate,
    val minutes: Int,
    val days: Int,
    val games: List<GameMinutes>,
    val trophies: Int,
    val achievements: Int,
    val previousMinutes: Int
) {
    val isEmpty: Boolean get() = minutes == 0 && trophies == 0 && achievements == 0
}

/**
 * Gaming in the stats (13.6, GV3, pure). Play is the dated sessions on resolved pages, each day
 * counted per game ([GameDays.perGame]: a console's measure beats a typed session of the same game);
 * an undated record (its `since` set) never counts in a day. Awards are
 * dated by the local day they were earned in [ZoneId]. No XP: nothing here grants any.
 */
object GamingStats {

    const val WEEKS = 12
    const val TOP_GAMES = 3

    /** The longest span an undated record is taken to cover, so a broken `since` can't mark years. */
    private const val MAX_UNDATED_DAYS = 366L

    /** Day → (page path → minutes), from the dated records [pageOf] resolves. */
    fun minutesByDay(sessions: List<GameSessionRecord>, pageOf: (GameSessionRecord) -> GamePage?): Map<LocalDate, Map<String, Int>> {
        val byDate = sessions.filter { it.since == null }.groupBy { it.date }
        return byDate.mapNotNull { (raw, records) ->
            val day = dayOf(raw) ?: return@mapNotNull null
            val perPage = GameDays.perGame(day, records, pageOf).groupBy { it.page.path }.mapValues { (_, lines) -> lines.sumOf { it.minutes } }
            if (perPage.isEmpty()) null else day to perPage
        }.toMap()
    }

    /** The days of dated records [pageOf] can't place: play the stats can't name (left out of the comparison). */
    fun unresolvedDays(sessions: List<GameSessionRecord>, pageOf: (GameSessionRecord) -> GamePage?): Set<LocalDate> =
        sessions.filter { it.since == null && it.minutes > 0 && pageOf(it) == null }.mapNotNull { dayOf(it.date) }.toSet()

    /** Every earned trophy and achievement, dated by its local day in [zone]. */
    fun awards(trophies: List<TrophySetFile>, achievements: List<AchievementSetFile>, zone: ZoneId): List<EarnedAward> =
        trophies.flatMap { set -> set.trophies.mapNotNull { earned(AwardKind.TROPHY, it.earnedAt, zone) } } +
            achievements.flatMap { set -> set.achievements.mapNotNull { earned(AwardKind.ACHIEVEMENT, it.earnedAt, zone) } }

    /** The card on [today]. [titles]: page path → title (the file name, `_` → space, when missing). */
    fun card(today: LocalDate, perDay: Map<LocalDate, Map<String, Int>>, titles: Map<String, String>, awards: List<EarnedAward>): GamingCard {
        val monday = mondayOf(today)
        val firstOfMonth = today.withDayOfMonth(1)
        val weeks = (WEEKS - 1 downTo 0).map { back ->
            val start = monday.minusWeeks(back.toLong())
            WeekMinutes(start, minutesBetween(perDay, start, minOf(start.plusDays(6), today)))
        }
        return GamingCard(
            weekMinutes = minutesBetween(perDay, monday, today),
            monthMinutes = minutesBetween(perDay, firstOfMonth, today),
            weeks = weeks,
            top = perGame(perDay, weeks.first().monday, today, titles).take(TOP_GAMES),
            trophiesWeek = count(awards, AwardKind.TROPHY, monday, today),
            trophiesMonth = count(awards, AwardKind.TROPHY, firstOfMonth, today),
            achievementsWeek = count(awards, AwardKind.ACHIEVEMENT, monday, today),
            achievementsMonth = count(awards, AwardKind.ACHIEVEMENT, firstOfMonth, today)
        )
    }

    /** [from]..[to] (both included), with [previousMinutes] for the period before. */
    fun period(
        from: LocalDate,
        to: LocalDate,
        perDay: Map<LocalDate, Map<String, Int>>,
        titles: Map<String, String>,
        awards: List<EarnedAward>,
        previousMinutes: Int
    ): GamingPeriod = GamingPeriod(
        from = from,
        to = to,
        minutes = minutesBetween(perDay, from, to),
        days = perDay.count { (day, games) -> !day.isBefore(from) && !day.isAfter(to) && games.values.sum() > 0 },
        games = perGame(perDay, from, to, titles),
        trophies = count(awards, AwardKind.TROPHY, from, to),
        achievements = count(awards, AwardKind.ACHIEVEMENT, from, to),
        previousMinutes = previousMinutes
    )

    /** The minutes played from [from] to [to], both included. */
    fun minutesBetween(perDay: Map<LocalDate, Map<String, Int>>, from: LocalDate, to: LocalDate): Int =
        perDay.entries.sumOf { (day, games) -> if (day.isBefore(from) || day.isAfter(to)) 0 else games.values.sum() }

    /** The day of the first dated session ever recorded; null when there is none. */
    fun firstRecordedDay(sessions: List<GameSessionRecord>): LocalDate? =
        sessions.filter { it.since == null }.mapNotNull { dayOf(it.date) }.minOrNull()

    /** The days an undated record may cover: from its `since` (local day in [zone]) to its date. */
    fun undatedDays(sessions: List<GameSessionRecord>, zone: ZoneId): Set<LocalDate> =
        sessions.filter { it.since != null }.flatMap { record ->
            val to = dayOf(record.date) ?: return@flatMap emptyList()
            val since = XboxTimes.instant(record.since)?.atZone(zone)?.toLocalDate()
            val from = maxOf(since?.takeIf { !it.isAfter(to) } ?: to, to.minusDays(MAX_UNDATED_DAYS))
            (0..ChronoUnit.DAYS.between(from, to)).map { from.plusDays(it) }
        }.toSet()

    fun mondayOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** A page's title for the stats: [titles]'s, else its file name with `_` as spaces. */
    fun titleOf(path: String, titles: Map<String, String>): String =
        titles[path] ?: path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')

    private fun perGame(perDay: Map<LocalDate, Map<String, Int>>, from: LocalDate, to: LocalDate, titles: Map<String, String>): List<GameMinutes> =
        perDay.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.values
            .flatMap { it.entries }
            .groupBy({ it.key }, { it.value })
            .map { (path, minutes) -> GameMinutes(path, titleOf(path, titles), minutes.sum()) }
            .filter { it.minutes > 0 }
            .sortedWith(compareByDescending<GameMinutes> { it.minutes }.thenBy { it.title.lowercase() }.thenBy { it.path })

    private fun count(awards: List<EarnedAward>, kind: AwardKind, from: LocalDate, to: LocalDate): Int =
        awards.count { it.kind == kind && !it.date.isBefore(from) && !it.date.isAfter(to) }

    private fun earned(kind: AwardKind, raw: String?, zone: ZoneId): EarnedAward? =
        XboxTimes.instant(raw)?.atZone(zone)?.toLocalDate()?.let { EarnedAward(kind, it) }

    private fun dayOf(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()
}
