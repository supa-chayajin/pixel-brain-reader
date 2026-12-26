package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.BuildConfig
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.data.daily.DueItem
import cloud.wafflecommons.pixelbrainreader.data.daily.DueTodayRepository
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GameDayLine
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.health.RecoveryMath
import cloud.wafflecommons.pixelbrainreader.data.health.RecoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.GratitudeDao
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.model.DailySection
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagUsage
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherData
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherRepository
import cloud.wafflecommons.pixelbrainreader.ui.daily.DEFAULT_MANTRA
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectArrangementRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectFormat
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
import cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads what the watch shows (v14, WO2), as it changes, and hands it to the pure [WatchStateBuilder].
 * Each part follows its own sources (Room, the device's preferences, the vault's health files, the
 * sessions), so a ticked task never reads the health files again; the day follows [AppClock.today],
 * the mode is read from disk (a process the bridge started still holds the defaults) and followed
 * to its next change while the app is in the background, and again when the widgets' mode job says
 * ([modeMayHaveChanged]: a wait sleeps with the phone, the job wakes it). The Work glances are read
 * only in Work mode, the health only outside screen-share safe. A part that can't be read shows as
 * empty.
 */
@Singleton
class WatchStateSource @Inject constructor(
    private val appClock: AppClock,
    private val modes: ModesRepository,
    private val dashboard: DailyDashboardRepository,
    private val habits: HabitRepository,
    private val moods: MoodRepository,
    private val tags: MoodTagRepository,
    private val gamification: GamificationPreferences,
    private val focus: FocusRepository,
    private val games: GameSessionController,
    private val gamesRepository: GamesRepository,
    private val projects: ProjectRepository,
    private val arrangement: ProjectArrangementRepository,
    private val fileDao: FileDao,
    private val healthMetrics: HealthMetricsRepository,
    private val recovery: RecoveryRepository,
    private val prompts: WatchPromptStore,
    private val preferences: UserPreferencesRepository,
    private val weather: WeatherRepository,
    private val gratitude: GratitudeDao,
    private val due: DueTodayRepository
) {

    private val modeNudges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The mode may have changed on its own (`WidgetModeWorker`): read it again now. */
    fun modeMayHaveChanged() {
        modeNudges.tryEmit(Unit)
    }

    /** The state as it changes, stamped 0 (the publisher stamps the moment it sends it). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun states(): Flow<WatchState> =
        combine(appClock.today, mode()) { day, mode -> day to mode }
            .flatMapLatest { (day, mode) ->
                val visibility = mode.visibility
                combine(
                    combine(tasks(day), habitPart(day), mood(day)) { taskRows, habitRows, moodInputs -> Triple(taskRows, habitRows, moodInputs) },
                    combine(sessions(), work(day, visibility), health(day, visibility)) { sessionInputs, workInputs, healthInputs ->
                        Triple(sessionInputs, workInputs, healthInputs)
                    },
                    prompts.prompts.orEmptyOnFailure("prompts", emptyList()),
                    daily(day, visibility)
                ) { (taskRows, habitRows, moodInputs), (sessionInputs, workInputs, healthInputs), kept, dailyInputs ->
                    WatchStateBuilder.build(
                        WatchStateInputs(
                            day = day,
                            now = System.currentTimeMillis(),
                            zone = ZoneId.systemDefault(),
                            readOnly = VaultWriteGate.readOnly,
                            visibility = visibility,
                            phoneVersionCode = BuildConfig.VERSION_CODE.toLong(),
                            modeUntil = mode.until,
                            tasks = taskRows,
                            habits = habitRows.rows,
                            mood = moodInputs,
                            sessions = sessionInputs,
                            work = workInputs,
                            health = healthInputs?.copy(sleepFromHabit = habitRows.sleepMinutes),
                            prompts = kept,
                            daily = dailyInputs
                        )
                    )
                }
            }
            .distinctUntilChanged()

    /** The state now, once (a watch said hello). */
    suspend fun current(): WatchState = states().first()

    /** The mode's rules now and when they change next on their own. */
    private data class ModeNow(val visibility: Visibility, val until: Long?)

    /**
     * The mode's rules as they change, read from disk, and again at the next change the schedule, a
     * leave or a manual choice's end makes ([ModesRepository.nextChangeMillis]): one wake per change,
     * never a timer.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun mode(): Flow<ModeNow> = merge(modes.visibility.map { }, modeNudges)
        .flatMapLatest {
            flow {
                while (true) {
                    val now = ModeNow(modes.currentVisibility(), modes.nextChangeMillis())
                    emit(now)
                    val next = now.until ?: break
                    delay((next - System.currentTimeMillis() + MODE_CHANGE_LAG_MS).coerceAtLeast(MIN_MODE_WAIT_MS))
                }
            }
        }
        .distinctUntilChanged()

    private fun tasks(day: LocalDate) = dashboard.getLiveTasks(day).orEmptyOnFailure("tasks", emptyList())

    private data class HabitPart(val rows: List<WatchHabitRow> = emptyList(), val sleepMinutes: Long? = null)

    /** Today's scheduled habits as the Habits widget reads them, the custody calendar from disk; and a sleep habit's minutes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun habitPart(day: LocalDate): Flow<HabitPart> =
        combine(
            habits.getHabitConfigsFlow(),
            habits.getLogsForYearFlow(day.year),
            habits.getLogsForYearFlow(day.year - 1),
            modes.config.map { it.custody }.distinctUntilChanged()
        ) { configs, logs, previousYear, _ -> Triple(configs, logs, previousYear) }
            .mapLatest { (configs, logs, previousYear) ->
                val custody = modes.currentConfig().custody
                HabitPart(
                    rows = WatchStateBuilder.habitRows(configs, logs, previousYear, custody, day, habits::calculateCompletion),
                    sleepMinutes = WatchStateBuilder.sleepFromHabit(logs, day)
                )
            }
            .orEmptyOnFailure("habits", HabitPart())

    /** The faces, the score words, the tag book's tags with their uses and categories, today's check-ins, the Meter's words. */
    private fun mood(day: LocalDate): Flow<WatchMoodInputs> =
        combine(
            moods.getDailyMood(day).map { it?.entries.orEmpty() },
            gamification.moodEmojiSetFlow,
            gamification.moodScoreWordsFlow,
            tagUses(),
            tags.meterWords
        ) { todayEntries, faces, words, book, meterWords ->
            WatchMoodInputs(
                faces = faces.faces, words = words.words,
                tags = book.names, tagUses = book.uses, tagCategories = book.categories,
                today = todayEntries, meterWords = meterWords
            )
        }.orEmptyOnFailure("mood", WatchMoodInputs())

    /** The tag book as the watch needs it: the names in its order, each one's uses and category. */
    private class TagBookPart(val names: List<String>, val uses: Map<String, Int>, val categories: Map<String, MoodTagCategory>)

    private fun tagUses(): Flow<TagBookPart> = flow {
        tags.ensureLoaded()
        emitAll(
            combine(tags.tags, tags.aliases, moods.getMoodFlow()) { tagList, aliases, rows ->
                val book = MoodTagBook(tagList, aliases)
                TagBookPart(
                    names = book.tags.map { it.name },
                    uses = MoodTagUsage.of(rows, book).byTag.mapValues { it.value.uses },
                    categories = book.tags.associate { it.name to MoodTagCategories.of(it) }
                )
            }
        )
    }

    /** The running focus and game sessions, "Still playing?", the game's title, and the game a start would begin. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun sessions(): Flow<WatchSessionInputs> =
        combine(focus.session, games.running, games.runningCheck, gamesRepository.changes) { focusSession, game, check, _ ->
            Triple(focusSession, game, check)
        }
            .mapLatest { (focusSession, game, check) ->
                val next = if (game == null) games.defaultPage() else null
                WatchSessionInputs(
                    focus = focusSession,
                    game = game,
                    gameTitle = game?.let { gamesRepository.page(it.page)?.title },
                    check = check,
                    nextGame = next?.title,
                    nextGamePage = next?.path
                )
            }
            .orEmptyOnFailure("sessions", WatchSessionInputs())

    /**
     * Today's timeline and the top project's next action, in Work mode only (the builder checks again).
     * Read again when a project's files change and when the pins do (14.1): saved here, or brought by
     * a pull, which the scan records in the file's row.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun work(day: LocalDate, visibility: Visibility): Flow<WatchWorkInputs?> {
        if (visibility.workContextHidden) return flowOf(null)
        return combine(
            dashboard.getLiveTimeline(day),
            fileDao.signatureBetweenFlow(PROJECTS_START, PROJECTS_END).distinctUntilChanged(),
            arrangement.changes,
            fileDao.signatureOfFlow(ProjectArrangementRepository.PATH).distinctUntilChanged()
        ) { timeline, _, _, _ -> timeline }
            .mapLatest { timeline ->
                // The Projects tab's order (pinned first, then the most active): the first with a next action.
                val top = arrangement.read().arrange(projects.shownProjects(visibility, day)).shown
                    .firstOrNull { it.nextAction != null }
                WatchWorkInputs(timeline = timeline, project = top?.let { projectDisplayName(it.title) }, nextAction = top?.nextAction?.text)
            }
            .orEmptyOnFailure("work", null)
    }

    /**
     * Today's metrics as the vault holds them (never Health Connect from the background) and last
     * night's recovery, as Life Stats reads it; outside screen-share safe only.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun health(day: LocalDate, visibility: Visibility): Flow<WatchHealthInputs?> {
        if (visibility.hideHealth) return flowOf(null)
        return healthMetrics.changes
            .mapLatest {
                val metrics = healthMetrics.getMetrics(day)
                val readout = RecoveryMath.readout(recovery.history(day, RecoveryMath.BASELINE_NIGHTS + 1).nights, day)
                WatchHealthInputs(
                    metrics = metrics,
                    recovery = readout.verdict,
                    recoveryStatus = readout.status,
                    measuredAt = healthMetrics.writtenAt(day)
                )
            }
            .orEmptyOnFailure("health", null)
    }

    /**
     * The rest of Daily (15.0), each part by its own source: the order of the screen, the forecast the
     * phone last read (never fetched from here), the board and the day's game sessions, the gratitude,
     * the mantra (Daily's own line without one), and what's due while the mode shows it.
     */
    private fun daily(day: LocalDate, visibility: Visibility): Flow<WatchDailyInputs> =
        combine(
            combine(preferences.dailySectionOrder, preferences.dailyShownSections) { order, shown -> order.sortedBy { it !in shown } }
                .orEmptyOnFailure("order", DailySection.entries),
            combine(forecast(day), dashboard.getDashboard(day).map { it?.dailyMantra }.orEmptyOnFailure("mantra", null)) { forecast, mantra ->
                forecast to (mantra?.takeIf { it.isNotBlank() } ?: DEFAULT_MANTRA)
            },
            combine(dashboard.getLiveTimeline(day).orEmptyOnFailure("timeline", emptyList()), gameLines(day)) { entries, lines -> entries to lines },
            gratitude.getGratitudesForDate(day.toString()).map { lines -> lines.map { it.content } }.orEmptyOnFailure("gratitude", emptyList()),
            dueItems(day, visibility)
        ) { order, (forecast, mantra), (entries, lines), thanks, items ->
            WatchDailyInputs(
                order = order, weather = forecast, timeline = entries, games = lines,
                gratitude = thanks, mantra = mantra, due = items
            )
        }

    /** Today's forecast as the phone last read it, from its saved copy first, then as a screen reads a new one. */
    private fun forecast(day: LocalDate): Flow<WeatherData?> = flow {
        weather.getCachedWeather(day)
        emitAll(weather.readingsFor(day))
    }.orEmptyOnFailure("forecast", null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun gameLines(day: LocalDate): Flow<List<GameDayLine>> =
        gamesRepository.changes.mapLatest { gamesRepository.dayLines(day) }.orEmptyOnFailure("games' lines", emptyList())

    /** Reads every note, so only while the mode shows the block ([DueTodayRepository.dueFlow]). */
    private fun dueItems(day: LocalDate, visibility: Visibility): Flow<List<DueItem>?> =
        if (DailySection.DUE.key in visibility.hiddenBlocks) flowOf(null) else due.dueFlow(day, visibility).orEmptyOnFailure("due", null)

    /**
     * A part whose sources fail shows as [empty] and stops following them until the day or the mode
     * changes; the rest of the state carries on.
     */
    private fun <T> Flow<T>.orEmptyOnFailure(part: String, empty: T): Flow<T> = catch { e ->
        if (e is CancellationException) throw e
        Log.w(TAG, "The watch's $part couldn't be read: ${e.javaClass.simpleName}")
        emit(empty)
    }

    private companion object {
        const val TAG = "WatchStateSource"

        /** As the widgets' look at the mode: just after the change. */
        const val MODE_CHANGE_LAG_MS = 5_000L

        /** A change already due is read again a minute later at the soonest. */
        const val MIN_MODE_WAIT_MS = 60_000L

        /** The projects' notes as a key range: every path under `20_Projects/` (`'/' + 1` is `'0'`). */
        val PROJECTS_START = "${ProjectFormat.PROJECTS_FOLDER}/"
        val PROJECTS_END = "${ProjectFormat.PROJECTS_FOLDER}0"
    }
}
