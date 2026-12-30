package cloud.wafflecommons.pixelbrainreader.data.games

import android.graphics.Bitmap
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GameNotificationPicture
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A game's awards on the Now playing widget (13.7, NP): the trophies of its PlayStation lists, else
 * the achievements of its Xbox and Steam titles, earned out of all of them.
 */
data class AwardProgress(val earned: Int, val total: Int, val kind: Kind) {
    enum class Kind { TROPHIES, ACHIEVEMENTS }
}

/** The Games tab's first Next game other than the one shown (13.7, NP), for the taller sizes. */
data class UpNext(val title: String, val cover: Bitmap?)

/**
 * A game's figures on the widget (13.7, NP): its play [todayMinutes] and [weekMinutes] (from
 * Monday), each day counted as its Timeline line counts it. A running session isn't in them until
 * it ends: the widget's clock shows it. [hours]: the Games tab's rule, null without any.
 */
data class GameFigures(
    val todayMinutes: Int = 0,
    val weekMinutes: Int = 0,
    val hours: Double? = null,
    val awards: AwardProgress? = null
)

/**
 * What the Now playing widget shows (13.6, GV4; 13.7, NP). [readOnly]: a read-only device, which
 * draws no button. [Running]: the session on the phone, since [Running.startMillis]; [Running.asking]
 * while its "Still playing?" waits for an answer; [Running.build] the page's pinned build. [Last]:
 * the game played last (the tile's rule), [Last.lastDay] the last day a session of it is on and
 * [Last.lastDayMinutes] that day's play. [Empty]: no game page at all, or nothing read. A cover is a
 * bounded software bitmap; null shows the 🎮 emoji instead.
 */
sealed interface NowPlaying {
    val readOnly: Boolean

    data class Running(
        val title: String,
        val startMillis: Long,
        val asking: Boolean,
        val cover: Bitmap?,
        override val readOnly: Boolean,
        val build: String? = null,
        val figures: GameFigures = GameFigures(),
        val upNext: UpNext? = null
    ) : NowPlaying

    data class Last(
        val title: String,
        val cover: Bitmap?,
        override val readOnly: Boolean,
        val figures: GameFigures = GameFigures(),
        val lastDay: LocalDate? = null,
        val lastDayMinutes: Int = 0,
        val upNext: UpNext? = null
    ) : NowPlaying

    data class Empty(override val readOnly: Boolean) : NowPlaying
}

/**
 * Reads [NowPlaying] for the widget (13.6, GV4): the running session from [GameSessionController],
 * else the game it would start ([GameSessionController.defaultPage]); the cover through
 * [GameNotificationPicture] (the owner's file, a console picture from the disk cache only, else the
 * initials): never the network while a widget renders. 13.7 (NP): the game's figures, its awards
 * and the Next group's first game, each read from the vault's files as the Games tab reads them.
 */
@Singleton
class NowPlayingReader @Inject constructor(
    private val controller: GameSessionController,
    private val games: GamesRepository,
    private val pictureSource: GamePictureSource,
    private val notificationPicture: GameNotificationPicture
) {

    /** Never throws but for cancellation: a failed read gives [NowPlaying.Empty]. [today] is [zone]'s day. */
    suspend fun read(zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): NowPlaying {
        val readOnly = VaultWriteGate.readOnly
        return try {
            running(today, readOnly) ?: last(zone, today, readOnly)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Now playing not read: ${e.javaClass.simpleName}")
            NowPlaying.Empty(readOnly)
        }
    }

    private suspend fun running(today: LocalDate, readOnly: Boolean): NowPlaying.Running? {
        val session = controller.current() ?: return null
        val page = games.page(session.page)
        val title = page?.title ?: fileTitle(session.page)
        val check = controller.runningCheck.first()
        val asking = check != null && check.askedAt != null && check.sessionStart == session.startMillis
        val library = library()
        return NowPlaying.Running(
            title,
            session.startMillis,
            asking,
            cover(page, title, COVER_PX),
            readOnly,
            build = page?.build?.trim()?.takeIf { it.isNotEmpty() },
            figures = page?.let { figuresOf(it, library, today) } ?: GameFigures(),
            upNext = upNext(library.pages, session.page)
        )
    }

    private suspend fun last(zone: ZoneId, today: LocalDate, readOnly: Boolean): NowPlaying {
        val page = controller.defaultPage(zone) ?: return NowPlaying.Empty(readOnly)
        val library = library()
        val mine = library.sessionsOf(page)
        val lastDay = mine.maxOfOrNull { it.date }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return NowPlaying.Last(
            page.title,
            cover(page, page.title, COVER_PX),
            readOnly,
            figures = figuresOf(page, library, today),
            lastDay = lastDay,
            lastDayMinutes = lastDay?.let { day -> minutesOf(page, mine.filter { it.date == day.toString() }, library) } ?: 0,
            upNext = upNext(library.pages, page.path)
        )
    }

    /** What every figure is read from, once a render. */
    private class Library(
        val pages: List<GamePage>,
        val links: GameLinks,
        val psn: PsnSnapshot?,
        val xbox: XboxSnapshot?,
        val steam: SteamSnapshot?,
        val sessions: List<GameSessionRecord>,
        val resolve: (GameSessionRecord) -> GamePage?
    ) {
        fun sessionsOf(page: GamePage): List<GameSessionRecord> = sessions.filter { resolve(it)?.path == page.path }
    }

    private suspend fun library(): Library {
        val pages = games.pages()
        val links = games.links()
        return Library(pages, links, games.snapshot(), games.xboxSnapshot(), games.steamSnapshot(), games.allSessions(), games.resolver(pages, links))
    }

    private suspend fun figuresOf(page: GamePage, library: Library, today: LocalDate): GameFigures {
        val mine = library.sessionsOf(page)
        val todayKey = today.toString()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        val titles = GameArtRules.titlesOf(page, library.links, library.psn, library.xbox, library.steam)
        return GameFigures(
            todayMinutes = minutesOf(page, mine.filter { it.date == todayKey }, library),
            weekMinutes = minutesOf(page, mine.filter { it.date in monday..todayKey }, library),
            hours = GameHours.of(
                titles.psn.sumOf { it.playSeconds },
                page.playedBefore,
                GameDays.totals(mine, library.resolve)[page.path] ?: 0,
                xboxMinutes = titles.xbox.sumOf { it.minutesPlayed ?: 0L },
                steamMinutes = titles.steam.sumOf { it.minutesPlayed }
            ),
            awards = awardsOf(page, titles.psn, library)
        )
    }

    /** [page]'s minutes over [sessions], each day counted as its Timeline line counts it. */
    private fun minutesOf(page: GamePage, sessions: List<GameSessionRecord>, library: Library): Int =
        if (sessions.isEmpty()) 0 else GameDays.totals(sessions, library.resolve)[page.path] ?: 0

    /**
     * The trophies of [psn]'s lists (every list of each title, as the game's page counts them), else
     * the achievements of the Xbox and Steam titles linked to [page]; null without either. Decoration: a
     * failed read gives null.
     */
    private suspend fun awardsOf(page: GamePage, psn: List<PsnTitleState>, library: Library): AwardProgress? = try {
        val sets = psn.flatMap { it.allTrophySets }.distinct().mapNotNull { games.trophySet(it) }
        val trophies = sets.sumOf { it.trophies.size }
        if (trophies > 0) {
            AwardProgress(sets.sumOf { it.earnedCount }, trophies, AwardProgress.Kind.TROPHIES)
        } else {
            val files = listOf(GameConsole.XBOX, GameConsole.STEAM).flatMap { console ->
                library.links.consoleTitles(console, page.path).mapNotNull { games.achievementSet(console, it) }
            }
            val achievements = files.sumOf { it.achievements.size }
            if (achievements > 0) AwardProgress(files.sumOf { it.earnedCount }, achievements, AwardProgress.Kind.ACHIEVEMENTS) else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The Next group's first game in the tab's order ([GamePages.grouped]) that isn't [shown]. */
    private suspend fun upNext(pages: List<GamePage>, shown: String): UpNext? {
        val next = GamePages.grouped(pages)[GameGroup.NEXT].orEmpty().firstOrNull { it.path != shown } ?: return null
        return UpNext(next.title, cover(next, next.title, UP_NEXT_PX))
    }

    /** The picture is decoration: any failure gives null. */
    private suspend fun cover(page: GamePage?, title: String, px: Int): Bitmap? = try {
        val art = page?.let { pictureSource.artFor(it) } ?: GameArtRules.initialsOnly(title)
        notificationPicture.largeIcon(art, px)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun fileTitle(path: String): String = path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')

    companion object {
        /**
         * The cover's side in pixels (13.7: 480, the album art stands at the widget's full height):
         * about 0.9 MB, far under a widget's bitmap limit; every size shares the one bitmap.
         */
        const val COVER_PX = 480

        /** Up next's small cover. */
        const val UP_NEXT_PX = 144
        private const val TAG = "NowPlaying"
    }
}
