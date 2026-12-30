package cloud.wafflecommons.pixelbrainreader.data.games

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsightsRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gaming in the stats (13.6, GV3): Life Stats' Gaming card, the gaming rows of Honest insights, and
 * the monthly report's 🎮 section. Reads only: the sessions files, the game pages
 * and their links, and the trophy and achievement files a console sync wrote since the period began
 * (a sync rewrites the file after each earn, so the files changed since then hold every earn of the
 * period). Health comes through [HealthInsightsRepository], so the insights are for a screen only. The
 * hours of a game that left with its console go on counting (15.1, PL: [GamesRepository.past]).
 * Logs carry counts and types only.
 */
@Singleton
class GamingStatsRepository @Inject constructor(
    private val games: GamesRepository,
    private val healthInsights: HealthInsightsRepository,
    private val fileRepository: FileRepository
) {
    /** Ticks with every games write, so a screen reads again. */
    val changes: StateFlow<Int> get() = games.changes

    /** Life Stats' card on [today]; null when there is no game page at all, nor one that left (the card hides). */
    suspend fun card(today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): GamingCard? = withContext(Dispatchers.IO) {
        val past = games.past(games.pages(), games.links())
        if (past.titles.isEmpty()) return@withContext null
        val from = minOf(GamingStats.mondayOf(today).minusWeeks(GamingStats.WEEKS - 1L), today.withDayOfMonth(1))
        val perDay = GamingStats.minutesByDay(games.sessionsBetween(from, today), past.pageOf)
        GamingStats.card(today, perDay, past.titles, awardsSince(from, zone))
    }

    /**
     * Honest insights' gaming rows over [HealthInsights.WINDOW_DAYS] days ending yesterday; empty when
     * no dated session was ever recorded (the rows hide).
     */
    suspend fun insights(today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<GamingInsights.Result> =
        withContext(Dispatchers.IO) {
            val all = games.allSessions()
            val firstRecorded = GamingStats.firstRecordedDay(all) ?: return@withContext emptyList()
            val pageOf = games.past(games.pages(), games.links()).pageOf
            val last = today.minusDays(1)
            val first = last.minusDays(HealthInsights.WINDOW_DAYS - 1L)
            val window = all.filter { it.date >= first.toString() && it.date <= last.toString() }
            val minutes = GamingStats.minutesByDay(window, pageOf).mapValues { (_, perPage) -> perPage.values.sum() }
            val unknown = GamingStats.undatedDays(all, zone) + GamingStats.unresolvedDays(window, pageOf)
            GamingInsights.of(healthInsights.days(first, last), minutes, firstRecorded, unknown, first, last)
        }

    /**
     * [from]..[to] (both included), with the minutes of [previousFrom]..[from] − 1; null when the
     * period has no play and no award.
     */
    suspend fun period(
        from: LocalDate,
        to: LocalDate,
        previousFrom: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): GamingPeriod? = withContext(Dispatchers.IO) {
        val past = games.past(games.pages(), games.links())
        val perDay = GamingStats.minutesByDay(games.sessionsBetween(minOf(previousFrom, from), to), past.pageOf)
        val previous = if (previousFrom.isBefore(from)) GamingStats.minutesBetween(perDay, previousFrom, from.minusDays(1)) else 0
        val period = GamingStats.period(from, to, perDay, past.titles, awardsSince(from, zone), previous)
        period.copy(games = period.games.map { if (it.path in past.gone) it.copy(gone = true) else it }).takeUnless { it.isEmpty }
    }

    /** The awards in the trophy and achievement files changed since the day before [from]. */
    private suspend fun awardsSince(from: LocalDate, zone: ZoneId): List<EarnedAward> {
        val cutoff = from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val trophies = changedSince(GameConsole.PSN, cutoff).mapNotNull { games.trophySet(it) }
        val achievements = listOf(GameConsole.XBOX, GameConsole.STEAM).flatMap { console ->
            changedSince(console, cutoff).mapNotNull { games.achievementSet(console, it) }
        }
        return GamingStats.awards(trophies, achievements, zone)
    }

    /** The names (without `.json`) of [console]'s files changed at or after [cutoff], in its folder or where 15.0 kept them; read only. */
    private fun changedSince(console: GameConsole, cutoff: Long): List<String> =
        listOfNotNull(GameFiles.achievementsFolder(console), GameFiles.oldAchievementsFolder(console)).flatMap { changedIn(it, cutoff) }.distinct()

    private fun changedIn(folder: String, cutoff: Long): List<String> = try {
        fileRepository.getLocalFile("${GameFiles.FOLDER}/$folder").listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") && it.lastModified() >= cutoff }
            ?.map { it.name.removeSuffix(".json") }
            .orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A games folder couldn't be listed: ${e.javaClass.simpleName}")
        emptyList()
    }

    private companion object {
        const val TAG = "GamingStats"
    }
}
