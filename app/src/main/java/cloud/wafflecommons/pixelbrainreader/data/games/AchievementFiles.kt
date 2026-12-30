package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxTimes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One achievement as its platform gave it this sync, before the merge with its file. */
data class FetchedAchievement(
    val id: String,
    val name: String,
    val description: String,
    val gamerscore: Int,
    val secret: Boolean,
    val earned: Boolean,
    val unlockedAt: Instant?
)

/**
 * A title's achievements file (pure, 13.3; Steam's too since 15.1): what the platform gave this sync merged
 * with the file on disk. Unearned names and descriptions stay in the file only (D12: the page lists the earned
 * ones). An earned date, once written, is kept; an achievement reported earned without a real date (an Xbox 360
 * unlock made offline) is dated by the first sync that saw it earned. Names, descriptions and the title go in
 * as one line each, without bidi or invisible characters (13.4, [oneLine]).
 */
object AchievementFiles {

    /** The title's file: earned dates kept from [previous]; an undated unlock dated [now] the first time. */
    fun merge(
        titleId: String,
        title: String,
        sourceVersion: Int = AchievementSetFile.CURRENT_SOURCE,
        fetched: List<FetchedAchievement>,
        previous: AchievementSetFile?,
        now: Instant
    ): AchievementSetFile {
        val before = previous?.achievements?.associateBy { it.id }.orEmpty()
        val records = fetched.distinctBy { it.id }
            .sortedWith(compareBy({ it.id.toIntOrNull() ?: Int.MAX_VALUE }, { it.id }))
            .map { a ->
                AchievementRecord(
                    id = a.id,
                    name = oneLine(a.name),
                    description = oneLine(a.description),
                    gamerscore = a.gamerscore,
                    secret = a.secret,
                    earnedAt = if (!a.earned) null else before[a.id]?.earnedAt ?: a.unlockedAt?.toString() ?: now.toString()
                )
            }
        return AchievementSetFile(titleId = titleId, title = oneLine(title), sourceVersion = sourceVersion, achievements = records)
    }
}

/**
 * A title as [AchievementPages] needs it: when it was last played, and [earnedSomething], that its platform says
 * so, or can't say before its achievements are read.
 */
class PlayedTitle(val lastPlayed: Instant?, val earnedSomething: Boolean)

/**
 * What a sync's achievements files change in the pages (13.3's Xbox rules; Steam's too since 15.1): the day a
 * page it made starts, its [section] and its checklists' markers. The pages are written by the caller's lock.
 */
internal class AchievementPages(private val console: GameConsole, private val section: EarnedSection, private val games: GamesRepository) {

    /**
     * A new page's `started` (neither platform says when a game was first played): the earliest of its titles'
     * first earned achievement (this sync's files in [read], else the saved ones) and their last played days.
     * Null (13.4) when none of its titles has a file yet while one shows earned achievements: the date waits for
     * the file ([fillStarts]), instead of a last played day the achievements contradict.
     */
    suspend fun startedOf(plan: PagePlan, titles: Map<String, PlayedTitle>, read: Map<String, AchievementSetFile>, zone: ZoneId): LocalDate? {
        val files = plan.titleIds.associateWith { id -> read[id] ?: games.achievementSet(console, id) }
        if (files.values.all { it == null } && plan.titleIds.any { titles[it]?.earnedSomething == true }) return null
        return plan.titleIds.flatMap { id -> listOfNotNull(files[id]?.let(::firstUnlock), titles[id]?.lastPlayed) }.minOrNull()?.let { dayOf(it, zone) }
    }

    /**
     * 13.4: each page the sync made (`game_match: exact`) whose title's achievements file was just [saved] gets the
     * earliest of its first unlock and its last played day as `started`, when it has none yet or still the last
     * played day its creation wrote; an owner's date stays.
     */
    suspend fun fillStarts(saved: List<AchievementSetFile>, pages: List<GamePage>, links: GameLinks, titles: Map<String, PlayedTitle>, zone: ZoneId) {
        val byPath = pages.associateBy { it.path }
        saved.forEach { file ->
            val page = links.consolePage(console, file.titleId)?.let(byPath::get)?.takeIf { it.exactName } ?: return@forEach
            val lastPlayed = titles[file.titleId]?.lastPlayed?.let { dayOf(it, zone) }
            val start = listOfNotNull(firstUnlock(file)?.let { dayOf(it, zone) }, lastPlayed).minOrNull() ?: return@forEach
            games.editPage(page.path) { GamePages.withEarlierStart(it, start, sameAs = lastPlayed) }
        }
    }

    /** Each linked page's section and achievement markers, from its titles' files: how many pages changed. */
    suspend fun refresh(pages: List<GamePage>, links: GameLinks, zone: ZoneId): Int {
        var touched = 0
        pages.forEach { page ->
            val files = links.consoleTitles(console, page.path)
                .mapNotNull { games.achievementSet(console, it) }
                .filter { it.achievements.isNotEmpty() }
            if (files.isEmpty()) return@forEach
            val earnedOn: (String, String) -> LocalDate? = { titleId, id ->
                files.firstOrNull { it.titleId == titleId }?.achievements?.firstOrNull { it.id == id }?.earnedAt
                    ?.let { XboxTimes.instant(it) }?.let { dayOf(it, zone) }
            }
            val lines = section.lines(files, zone)
            if (games.editPage(page.path) { AchievementMarkers.tick(section.apply(it, lines), earnedOn) }) touched++
        }
        return touched
    }

    private fun firstUnlock(file: AchievementSetFile): Instant? = file.achievements.mapNotNull { XboxTimes.instant(it.earnedAt) }.minOrNull()

    private fun dayOf(instant: Instant, zone: ZoneId): LocalDate? = runCatching { instant.atZone(zone).toLocalDate() }.getOrNull()
}
