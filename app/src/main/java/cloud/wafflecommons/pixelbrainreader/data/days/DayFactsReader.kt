package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStats
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.GratitudeDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.ScratchDao
import cloud.wafflecommons.pixelbrainreader.data.local.security.CryptoManager
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDays
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMix
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultSession
import cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.utils.DailyMarkdownParser
import cloud.wafflecommons.pixelbrainreader.data.utils.FrontmatterManager
import cloud.wafflecommons.pixelbrainreader.data.utils.SafeFileProvider
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads what a day held for Days like this (13.6, SB4). Reads only, never Health Connect:
 * - the day's writing from its daily note as the vault's mirror holds it (`file_contents`), today's
 *   from the board in Room (the note is burned only now and then);
 * - its mood from Room's check-ins, the tags through the tag book, the People ones left out ([DayTags]);
 * - its sleep and steps from the vault's health file;
 * - its games from the sessions files (each day's minutes per page, [GamingStats.minutesByDay]);
 * - the work folders, so a line linking a work note stays out (their notes' names, from the mirror);
 * - its private notes (top of `99_Private/`, dated by their name; People and the mission log never),
 *   decrypted only while the journal is unlocked, and asked for only with the owner's switch on.
 * Each part that fails is left out (logged by type, never a path); the others stay.
 */
@Singleton
class DayFactsReader @Inject constructor(
    private val fileContentDao: FileContentDao,
    private val moodRepository: MoodRepository,
    private val moodTagRepository: MoodTagRepository,
    private val healthMetricsRepository: HealthMetricsRepository,
    private val gamesRepository: GamesRepository,
    private val modesRepository: ModesRepository,
    private val dashboardDao: DailyDashboardDao,
    private val gratitudeDao: GratitudeDao,
    private val scratchDao: ScratchDao,
    private val userPreferences: UserPreferencesRepository,
    private val privateVaultSession: PrivateVaultSession,
    private val cryptoManager: CryptoManager,
    private val safeFileProvider: SafeFileProvider
) : DayFactsSource {

    override suspend fun pastDays(today: LocalDate): List<DayFacts> = withContext(Dispatchers.IO) {
        // DA (15.0): the archived daily notes too, one note per day, the live one first (R21).
        val rows = DailyNotePaths.ROOTS.flatMap { fileContentDao.contentsUnder(it) }
        val contents = rows.associate { it.path to it.content }
        val paths = DailyNotePaths.byDay(rows.map { it.path }).filterKeys { it.isBefore(today) }
        val notes = paths.mapValues { (day, path) -> contents[path]?.let { parse(day, it) } }
        build(notes, paths).sortedByDescending { it.day }
    }

    /**
     * The facts of [days] from their daily notes (a day without one: its mood, health and games). DA
     * (15.0): the live note first, else its archived copy, found by its dated name; the archive is
     * listed only when a day isn't live.
     */
    suspend fun factsFor(days: Collection<LocalDate>): Map<LocalDate, DayFacts> = withContext(Dispatchers.IO) {
        if (days.isEmpty()) return@withContext emptyMap()
        val found = HashMap<LocalDate, Pair<String, String>>()
        for (day in days) {
            val path = DayDocument.notePath(day)
            fileContentDao.getContent(path)?.let { found[day] = path to it }
        }
        val missing = days.filterNot { it in found }
        if (missing.isNotEmpty()) {
            val archived = DailyNotePaths.byDay(fileContentDao.pathsUnder(DailyNotePaths.ARCHIVE))
            for (day in missing) {
                val path = archived[day] ?: continue
                fileContentDao.getContent(path)?.let { found[day] = path to it }
            }
        }
        val parsed = days.associateWith { day -> found[day]?.let { (_, content) -> parse(day, content) } }
        build(parsed, found.mapValues { it.value.first }).associateBy { it.day }
    }

    /**
     * Today's facts, built now and never stored (settled decision #3): the board in Room, else the
     * note. Today's steps stay out: they are counted until midnight, and a past day's are whole.
     */
    suspend fun todayFacts(today: LocalDate): DayFacts = withContext(Dispatchers.IO) {
        val parsed = board(today) ?: fileContentDao.getContent(DayDocument.notePath(today))?.let { parse(today, it) }
        build(mapOf(today to parsed)).first().copy(steps = null)
    }

    // IX (15.0): never on a read-only device, whatever a stale preference says.
    override suspend fun privateSwitchOn(): Boolean = ReadOnlyIndexing.privateNotes(userPreferences.privateNotesInAi.first())

    /** Private notes may count now: the switch is on and the journal unlocked (settled decisions #20, #21). */
    suspend fun privateAllowed(): Boolean = privateSwitchOn() && privateVaultSession.isOpen()

    override suspend fun privateStamps(): Map<LocalDate, String> = withContext(Dispatchers.IO) {
        privateFiles().mapValues { (_, files) ->
            files.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
        }
    }

    override suspend fun privateTexts(day: LocalDate): List<String>? = withContext(Dispatchers.IO) {
        val files = privateFiles()[day].orEmpty()
        if (files.isEmpty()) return@withContext emptyList()
        val secret = privateVaultSession.password() ?: return@withContext null
        try {
            files.map { file -> FrontmatterManager.stripFrontmatter(cryptoManager.decrypt(file.readBytes(), secret)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A private note didn't open: ${e.javaClass.simpleName}")
            null
        } finally {
            secret.fill('\u0000')
        }
    }

    /** The encrypted notes at the top of `99_Private/` whose name holds a date, by that date. */
    private fun privateFiles(): Map<LocalDate, List<File>> = try {
        safeFileProvider.getSafeFile(PRIVATE_FOLDER).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".md.enc", ignoreCase = true) }
            .filterNot { VaultSchema.isPeopleNote("$PRIVATE_FOLDER/${it.name}") }
            .mapNotNull { file ->
                val day = DATE_IN_NAME.find(file.name)?.let { runCatching { LocalDate.parse(it.value) }.getOrNull() }
                day?.let { it to file }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, files) -> files.sortedBy { it.name } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The private notes couldn't be listed: ${e.javaClass.simpleName}")
        emptyMap()
    }

    private fun parse(day: LocalDate, content: String): DailyMarkdownParser.ParsedDaily? = try {
        DailyMarkdownParser.parse(day, content)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A daily note didn't parse: ${e.javaClass.simpleName}")
        null
    }

    /** Today's board as the burn would write it, or null when Room holds no board for the day. */
    private suspend fun board(day: LocalDate): DailyMarkdownParser.ParsedDaily? {
        val dashboard = dashboardDao.getDashboard(day) ?: return null
        return DailyMarkdownParser.ParsedDaily(
            timeline = dashboardDao.getTimelineSnapshot(day),
            tasks = dashboardDao.getTasksSnapshot(day),
            ideas = dashboard.ideasContent,
            notes = dashboard.notesContent,
            scraps = scratchDao.getActiveScrapsSync().map { it.content },
            gratitude = gratitudeDao.getGratitudesForDateOneShot(day.toString()).map { it.content },
            mantra = dashboard.dailyMantra
        )
    }

    /** Each day's facts, in [notes]' order; a day's note may be missing (null). */
    private suspend fun build(
        notes: Map<LocalDate, DailyMarkdownParser.ParsedDaily?>,
        paths: Map<LocalDate, String> = emptyMap()
    ): List<DayFacts> {
        if (notes.isEmpty()) return emptyList()
        val first = notes.keys.min()
        val last = notes.keys.max()
        val isWorkLink = workLinks()
        val moods = moods(first, last)
        val games = games(first, last)
        return notes.map { (day, parsed) ->
            val mood = moods[day]
            val health = health(day)
            DayFacts(
                day = day,
                note = parsed?.let { DayDocument.noteOf(it, isWorkLink) } ?: DayNote(),
                moodAverage = mood?.average,
                moodTags = mood?.tags.orEmpty(),
                moodNotes = mood?.notes.orEmpty(),
                moodQuadrant = mood?.quadrant,
                moodEnergies = mood?.energies.orEmpty(),
                moodWords = mood?.words.orEmpty(),
                sleepMinutes = health?.first,
                steps = health?.second,
                games = games[day].orEmpty(),
                path = paths[day] ?: DayDocument.notePath(day)
            )
        }
    }

    private class DayMood(
        val average: Double,
        val tags: List<String>,
        val notes: List<String>,
        // v14 (MM5): the day on the Mood Meter (MoodMix: the day's quadrant, the energies low to high, the words).
        val quadrant: MoodQuadrant?,
        val energies: List<MoodEnergy>,
        val words: List<String>
    )

    private suspend fun moods(first: LocalDate, last: LocalDate): Map<LocalDate, DayMood> = guarded(emptyMap()) {
        moodTagRepository.ensureLoaded()
        val book = moodTagRepository.book()
        val meterWords = moodTagRepository.meterWords.value
        val rows = moodRepository.getMoodsBetween(first, last).first()
        val rowsByDay = rows.groupBy { it.date }
        MoodDays.of(rows, book).mapValues { (day, moodDay) ->
            val dayRows = rowsByDay[day.toString()].orEmpty()
            val entries = dayRows.map(MoodRows::toEntry)
            DayMood(
                average = moodDay.average,
                // The People tags stay out of a day (the owner's answer of 2026-12-02, as MD11).
                tags = DayTags.withoutPeople(moodDay.checkIns.flatMap { it.tags }.distinct(), book),
                notes = dayRows.mapNotNull { it.note?.trim()?.takeIf(String::isNotEmpty) },
                quadrant = MoodMix.dominant(entries),
                energies = MoodMix.of(entries).energyRanked.map { it.first },
                // As the AI reads them (15.0's MW): a built-in word's French noun, a typed one as typed.
                words = meterWords.nouns(MoodMix.topWords(entries, Int.MAX_VALUE)).distinct().take(DayDocument.MAX_WORDS)
            )
        }
    }

    /** The measured sleep minutes and steps (null: not measured), from the vault's health file. */
    private suspend fun health(day: LocalDate): Pair<Long?, Long?>? = guarded(null) {
        healthMetricsRepository.getMetrics(day)?.let { metrics ->
            metrics.sleepDurationMinutes.takeIf { it > 0 } to metrics.steps.takeIf { it > 0 }
        }
    }

    private suspend fun games(first: LocalDate, last: LocalDate): Map<LocalDate, List<DayGame>> = guarded(emptyMap()) {
        val sessions = gamesRepository.sessionsBetween(first, last)
        if (sessions.isEmpty()) return@guarded emptyMap()
        // A game that left with its console was played that day all the same (15.1, PL).
        val past = gamesRepository.past(gamesRepository.pages(), gamesRepository.links())
        val perDay = GamingStats.minutesByDay(sessions, past.pageOf)
        perDay.mapValues { (_, perPage) ->
            perPage.mapNotNull { (path, minutes) -> past.titles[path]?.let { DayGame(it, minutes) } }
                .sortedWith(compareByDescending<DayGame> { it.minutes }.thenBy { it.title })
        }
    }

    /**
     * Whether a link's target is a work note: a path under a work folder, or (a bare title) the name
     * of a note in one. No work folder: nothing is work.
     */
    private suspend fun workLinks(): (String) -> Boolean {
        val folders = guarded(emptyList()) {
            modesRepository.currentConfig().workFolders.map { it.trim().trim('/') }.filter { it.isNotEmpty() }
        }
        if (folders.isEmpty()) return { false }
        val names = guarded(emptySet()) {
            folders.flatMap { fileContentDao.pathsUnder("$it/") }
                .mapTo(HashSet()) { it.substringAfterLast('/').removeSuffix(".md").lowercase() }
        }
        return { target ->
            val link = target.trim().removeSuffix(".md")
            if (link.contains('/')) {
                folders.any { link == it || link.startsWith("$it/") }
            } else {
                link.lowercase() in names
            }
        }
    }

    private suspend fun <T> guarded(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A part of the days' facts was left out: ${e.javaClass.simpleName}")
        fallback
    }

    private companion object {
        const val TAG = "DaysLike"
        const val PRIVATE_FOLDER = "99_Private"
        val DATE_IN_NAME = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    }
}
