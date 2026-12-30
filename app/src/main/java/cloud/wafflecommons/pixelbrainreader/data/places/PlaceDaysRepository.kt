package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.ai.AskedTime
import cloud.wafflecommons.pixelbrainreader.data.ai.PlaceQuestion
import cloud.wafflecommons.pixelbrainreader.data.days.DayFactsReader
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Chat's context for a place question: the days read, and their daily notes as the answer's sources. */
data class PlaceChatContext(val place: String, val context: String, val sources: List<String>)

/**
 * The days spent in each place (15.0's EC, the owner's R44), for Wrapped's card and Chat's place
 * questions: the daily notes' `places:` lists (one note a day, the live one first, as Days like this
 * picks it), today's from the board, whose note is burned later. Reads only.
 */
@Singleton
class PlaceDaysRepository @Inject constructor(
    private val fileContentDao: FileContentDao,
    private val dashboardRepository: DailyDashboardRepository,
    private val facts: DayFactsReader,
    private val modesRepository: ModesRepository
) {

    /**
     * Each day's places from [from] (null: the first note) to [to]; [today]'s from its board while it
     * has one (a place removed there is gone, even before the burn). Days [visibility] hides stay out.
     */
    suspend fun placesByDay(from: LocalDate?, to: LocalDate, today: LocalDate, visibility: Visibility): Map<LocalDate, List<String>> =
        withContext(Dispatchers.IO) {
            fun within(day: LocalDate) = (from == null || !day.isBefore(from)) && !day.isAfter(to)
            // The daily folders' notes only, each folder read as a range on the path's key.
            val listing = DailyNotePaths.ROOTS
                .flatMap { root -> fileContentDao.contentsContainingBetween(root, keyAfter(root), DayPlaces.KEY + ":") }
                .associate { it.path to it.content }
            val byDay = DailyNotePaths.byDay(DailyNotePaths.ROOTS.flatMap { fileContentDao.pathsUnder(it) })
                .filter { (day, path) -> within(day) && visibility.isVisible(path) }
                .mapValues { (_, path) -> listing[path]?.let(DayPlaces::fromNote).orEmpty() }
                .toMutableMap()
            if (within(today)) {
                dashboardRepository.getDashboard(today).first()?.let { board -> byDay[today] = DayPlaces.of(board.places) }
            }
            byDay.filterValues { it.isNotEmpty() }
        }

    /**
     * The place [question] names among the days' places, under the current mode, or null: never under
     * screen-share safe, which hides the places, nor on a device whose AI is off, nor for a question that
     * isn't about my own time there (R46, [PlaceQuestion.aboutOwnTime]).
     */
    suspend fun match(question: String, today: LocalDate): PlaceQuestion.Match? =
        match(question, today, modesRepository.visibility.value)

    /**
     * [match] under [visibility]. A question that names a month (or a year) gets that month's days only, none
     * when it has none there (15.1's CM, the owner's answer of 2026-12-29). The notes keep places since 15.0
     * only: a month with no day there that begins before the first one says nothing of where I was, so the
     * notes answer it (null).
     */
    suspend fun match(question: String, today: LocalDate, visibility: Visibility): PlaceQuestion.Match? {
        if (VaultWriteGate.readOnly || visibility.screenShareSafe) return null
        // Only a question about my own time somewhere reads the days (R46): any other never reads the notes' text.
        if (!PlaceQuestion.aboutOwnTime(question)) return null
        val places = placesByDay(null, today, today, visibility)
        val found = PlaceQuestion.match(question, places) ?: return null
        val asked = AskedTime.of(question, today) ?: return found
        return found.within(asked).takeIf { it.days.isNotEmpty() || !asked.first.isBefore(places.keys.min()) }
    }

    /**
     * The context for [match]: the latest [PlaceQuestion.MAX_DAYS] of its days, read as Days like this reads
     * a day (today from its board); their daily notes are the sources, so each chip opens its day.
     */
    suspend fun chatContext(match: PlaceQuestion.Match, today: LocalDate): PlaceChatContext? =
        chatContext(match, today, modesRepository.visibility.value)

    /** [chatContext] under [visibility]: the days it hides stay out, and the mood and health under screen-share safe. */
    suspend fun chatContext(match: PlaceQuestion.Match, today: LocalDate, visibility: Visibility): PlaceChatContext? =
        withContext(Dispatchers.IO) {
            val days = match.days.take(PlaceQuestion.MAX_DAYS)
            val past = facts.factsFor(days.filter { it.isBefore(today) })
            val read = days.mapNotNull { day -> if (day == today) facts.todayFacts(today) else past[day] }
                .filter { visibility.isVisible(it.path) }
            val context = PlaceQuestion.context(match, read, hideHealth = visibility.hideHealth) ?: return@withContext null
            PlaceChatContext(match.place, context, read.map { it.path })
        }

    private companion object {
        /** The first key past every path under [folder] ("10_Journal/" → "10_Journal0": '0' follows '/'). */
        fun keyAfter(folder: String): String {
            require(folder.endsWith('/')) { "a folder path ends with /" }
            return folder.dropLast(1) + '0'
        }
    }
}
