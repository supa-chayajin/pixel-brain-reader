package cloud.wafflecommons.pixelbrainreader.data.repository

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import cloud.wafflecommons.pixelbrainreader.data.places.DayPlaces
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.ai.BriefingGenerator
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.utils.DailyHealthSection
import cloud.wafflecommons.pixelbrainreader.data.utils.FrontmatterManager
import cloud.wafflecommons.pixelbrainreader.data.utils.MarkdownBurner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DailyDashboardRepository @Inject constructor(
    private val dashboardDao: DailyDashboardDao,
    private val scratchDao: cloud.wafflecommons.pixelbrainreader.data.local.dao.ScratchDao,
    private val fileRepository: FileRepository,
    private val briefingGenerator: BriefingGenerator,
    private val weatherRepository: WeatherRepository,
    private val gratitudeDao: cloud.wafflecommons.pixelbrainreader.data.local.dao.GratitudeDao,
    private val widgetUpdateManager: cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager,
    private val pushScheduler: cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler,
    private val healthMetricsRepository: HealthMetricsRepository,
    private val recoveryRepository: cloud.wafflecommons.pixelbrainreader.data.health.RecoveryRepository,
    /** The day's game lines (12.17, RFC-009): derived at each burn, never held by the board. */
    private val gameTimeline: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.games.GameTimelineSource>
) {

    // --- Live Data Access (Separated Sections) ---
    
    fun getDashboard(date: LocalDate): Flow<DailyDashboardEntity?> {
        return dashboardDao.getLiveDashboard(date)
    }
    
    // We add a Flow accessor for Dashboard to observe changes (like AI completion)
    // DAO should have Flow<DailyDashboardEntity> really. 
    // I will stick to ViewModel managing state re-fetch or manual flow if needed.
    // Wait, for AI generation completion causing UI update, valid flow is better.
    // I can modify local DAO to return Flow later if needed. For now suspend is OK as AI updates trigger re-load in VM.
    
    fun getLiveTimeline(date: LocalDate): Flow<List<TimelineEntryEntity>> {
        return dashboardDao.getLiveTimeline(date)
    }

    fun getLiveTasks(date: LocalDate): Flow<List<DailyTaskEntity>> {
        return dashboardDao.getLiveTasks(date)
    }
    
    suspend fun hasBuffer(date: LocalDate): Boolean {
        return dashboardDao.getDashboard(date) != null
    }

    // --- AI Efficiency Engine ---

    /**
     * "One Generation Per Day" Policy.
     */
    suspend fun getOrGenerateBriefing(date: LocalDate): Pair<String, String> = withContext(Dispatchers.IO) {
        val dashboard = dashboardDao.getDashboard(date)
        
        // 1. Check Cache — the row is keyed by this date, so a stored briefing with
        // both AI fields was generated for this date and is valid for it.
        if (dashboard != null && dashboard.aiWeatherBriefing != null && dashboard.aiQuoteOfTheDay != null) {
            return@withContext Pair(dashboard.aiWeatherBriefing, dashboard.aiQuoteOfTheDay)
        }
        
        // 2. Generate
        val weather = if (date == LocalDate.now()) weatherRepository.getCurrentWeatherAndLocation() 
                      else weatherRepository.getHistoricalWeather(date)

        val weatherBriefing = if (weather != null) {
            briefingGenerator.getWeatherInsight(weather)
        } else {
            "Weather unavailable."
        }
        
        val quote = briefingGenerator.getDailyQuote("Neutral") 
        
        // 3. Update DB (Cache)
        ensureDashboard(date)
        dashboardDao.updateAiBriefing(
            date = date, 
            weather = weatherBriefing, 
            quote = quote, 
            timestamp = System.currentTimeMillis()
        )
        
        return@withContext Pair(weatherBriefing, quote)
    }

    // --- Second Brain Persistence ---
    
    suspend fun updateSecondBrain(date: LocalDate, type: String, content: String) = withContext(Dispatchers.IO) {
        ensureDashboard(date)
        if (type == "IDEAS") {
            dashboardDao.updateIdeas(date, content)
        } else {
            dashboardDao.updateNotes(date, content)
        }
    }

    // --- Core Operations ---

    // A timeline entry is one line in the burned daily note: normalize on write so Room holds
    // exactly what the file will hold (see MarkdownBurner.singleLine).
    suspend fun addTimelineEntry(date: LocalDate, content: String, time: LocalTime) = withContext(Dispatchers.IO) {
        ensureDashboard(date)
        val entry = TimelineEntryEntity(date = date, time = time, content = MarkdownBurner.singleLine(content))
        dashboardDao.insertTimelineEntry(entry)
    }

    suspend fun updateTimelineEntry(entry: TimelineEntryEntity) = withContext(Dispatchers.IO) {
        dashboardDao.insertTimelineEntry(entry.copy(content = MarkdownBurner.singleLine(entry.content)))
    }

    suspend fun deleteTimelineEntry(id: String) = withContext(Dispatchers.IO) {
        dashboardDao.deleteTimelineEntryById(id)
    }

    suspend fun addTask(date: LocalDate, label: String, time: LocalTime? = null, priority: Int = 1) = withContext(Dispatchers.IO) {
        ensureDashboard(date)
        val task = DailyTaskEntity(
            scheduledDate = date.format(DateTimeFormatter.ISO_LOCAL_DATE), 
            label = label, 
            scheduledTime = time?.format(DateTimeFormatter.ofPattern("HH:mm")), 
            priority = priority
        )
        dashboardDao.insertTask(task)
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
    }

    suspend fun updateTask(task: DailyTaskEntity) = withContext(Dispatchers.IO) {
        dashboardDao.insertTask(task)
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
    }

    suspend fun deleteTask(taskId: String) = withContext(Dispatchers.IO) {
        dashboardDao.deleteTaskById(taskId)
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
    }

    suspend fun toggleTask(taskId: String, isDone: Boolean) = withContext(Dispatchers.IO) {
        dashboardDao.updateTaskStatus(taskId, isDone)
        // Keep the Today/Companion widgets in sync with the task's new done state.
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
    }

    /**
     * 15.0's EC: [name] added to [date]'s places (the board created when the day has none), unless
     * the day already has it. True when the places changed; the next burn writes them. Never on a
     * device that doesn't write the board (#18: the phone's alone).
     */
    suspend fun addPlace(date: LocalDate, name: String): Boolean = withContext(Dispatchers.IO) {
        if (VaultWriteGate.readOnly) return@withContext false
        placesLock.withLock {
            ensureDashboard(date)
            val before = DayPlaces.of(dashboardDao.getDashboard(date)?.places.orEmpty())
            val after = DayPlaces.added(before, name)
            if (after == before) return@withLock false
            dashboardDao.updatePlaces(date, DayPlaces.stored(after))
            true
        }
    }

    /** 15.0's EC: [name] taken out of [date]'s places (a wrong one, removed on Daily). True when it was there. */
    suspend fun removePlace(date: LocalDate, name: String): Boolean = withContext(Dispatchers.IO) {
        if (VaultWriteGate.readOnly) return@withContext false
        placesLock.withLock {
            val before = DayPlaces.of(dashboardDao.getDashboard(date)?.places ?: return@withLock false)
            val after = DayPlaces.removed(before, name)
            if (after == before) return@withLock false
            dashboardDao.updatePlaces(date, DayPlaces.stored(after))
            true
        }
    }

    /** One change of a day's places at a time: each reads the places it changes. */
    private val placesLock = Mutex()

    /**
     * Makes sure [date] has a board, so its next burn writes the note even when nothing else was
     * done that day (12.17: a day with only a game session still gets its Timeline line).
     */
    suspend fun ensureDay(date: LocalDate) = withContext(Dispatchers.IO) { ensureDashboard(date) }

    private suspend fun ensureDashboard(date: LocalDate) {
        if (dashboardDao.getDashboard(date) == null) {
            dashboardDao.insertDashboard(DailyDashboardEntity(date = date))
        }
    }

    // --- Ingest & Burn (The Bridge) ---

    suspend fun ingest(date: LocalDate, content: String) = withContext(Dispatchers.IO) {
        // TOTAL ISOLATION SHIELD:
        // The dashboard is an "Iron Vault" for Today.
        // We NEVER import today's file back into Room to avoid "Data Poisoning" (Git Pull overwriting local typing).
        if (date == LocalDate.now()) {
            android.util.Log.d("DailyRepo", "SHIELD ACTIVE: Blocking file ingest for TODAY. Room is the exclusive source of truth.")
            return@withContext
        }

        val parsed = cloud.wafflecommons.pixelbrainreader.data.utils.DailyMarkdownParser.parse(date, content)
        val dashboard = DailyDashboardEntity(
            date = date,
            dailyMantra = parsed.mantra,
            ideasContent = parsed.ideas,
            notesContent = parsed.notes,
            places = DayPlaces.stored(parsed.places)
        )
        // NB: past-day ingest intentionally restores only the dashboard/timeline/tasks
        // (all keyed by date, REPLACE-safe). Scraps carry random UUIDs, so re-inserting
        // them here on every reconcile would DUPLICATE — scrap/gratitude restore lives
        // exclusively in rehydrateTodayFromDiskIfEmpty(), which runs once when Room is empty.
        dashboardDao.ingestDailyData(dashboard, parsed.timeline, parsed.tasks)
    }

    /**
     * COLD-START RECOVERY (data-loss safety net for the destructive Room migration).
     *
     * After a schema bump, `fallbackToDestructiveMigration` drops every table. Today's
     * dashboard, its scraps, and its gratitude are Room-exclusive until the nightly burn,
     * and [ingest] refuses to re-import today (the anti-poisoning SHIELD) — so without
     * this, the board comes back EMPTY even though the last burn is intact on disk.
     *
     * Here we bypass the SHIELD and rebuild today's Room state from the on-disk markdown,
     * but ONLY when Room genuinely has no dashboard row for today. That guard makes it a
     * no-op on every normal launch (never overwrites live state, never duplicates scraps).
     */
    suspend fun rehydrateTodayFromDiskIfEmpty() = withContext(Dispatchers.IO) {
        val today = LocalDate.now()
        if (dashboardDao.getDashboard(today) != null) return@withContext // Room already holds today.

        val path = "10_Journal/${today.format(DateTimeFormatter.ISO_DATE)}.md"
        val content = fileRepository.readFile(path) ?: return@withContext // No disk copy → nothing to recover.

        // The next burn writes this note again from the board: what the board has no place for goes to its Notes.
        val parsed = cloud.wafflecommons.pixelbrainreader.data.utils.DailyMarkdownParser.parse(today, content, keepOthers = true)
        val dashboard = DailyDashboardEntity(
            date = today,
            dailyMantra = parsed.mantra,
            ideasContent = parsed.ideas,
            notesContent = parsed.notes,
            places = DayPlaces.stored(parsed.places)
        )
        dashboardDao.ingestDailyData(dashboard, parsed.timeline, parsed.tasks)

        // Restore scraps (global, active) and today's gratitude. Safe from duplication
        // because this whole method only runs when Room had no dashboard for today.
        val todayStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
        parsed.scraps.forEach {
            scratchDao.insertScrap(cloud.wafflecommons.pixelbrainreader.data.local.entity.ScratchNoteEntity(content = it))
        }
        parsed.gratitude.forEach {
            gratitudeDao.insertGratitude(
                cloud.wafflecommons.pixelbrainreader.data.local.entity.GratitudeEntity(date = todayStr, content = it)
            )
        }
        android.util.Log.i(
            "DailyRepo",
            "Cold-start recovery: restored today from disk (${parsed.timeline.size} timeline, " +
                "${parsed.tasks.size} tasks, ${parsed.scraps.size} scraps, ${parsed.gratitude.size} gratitude)"
        )
    }

    /**
     * A read-only device's board follows the note the phone writes: after each pull (and at start),
     * today is rebuilt from disk. The SHIELD that keeps a writing device's Room-only edits doesn't
     * apply, since a read-only device has none. Refused on a device that writes.
     */
    suspend fun reloadTodayFromDiskReadOnly() = withContext(Dispatchers.IO) {
        if (!VaultWriteGate.readOnly) return@withContext
        val today = LocalDate.now()
        dashboardDao.deleteDashboard(today)
        scratchDao.deleteActiveScraps()
        gratitudeDao.deleteGratitudesForDate(today.format(DateTimeFormatter.ISO_LOCAL_DATE))
        rehydrateTodayFromDiskIfEmpty()
    }

    suspend fun burnToDisk(date: LocalDate) = withContext(Dispatchers.IO) {
        val dashboard = dashboardDao.getDashboard(date) ?: return@withContext
        val timeline = dashboardDao.getTimelineSnapshot(date)
        val tasks = dashboardDao.getTasksSnapshot(date)
        
        val path = "10_Journal/${date.format(DateTimeFormatter.ISO_DATE)}.md"
        val currentFileContent = fileRepository.readFile(path) ?: ""
        val frontmatter = if (currentFileContent.isNotEmpty()) FrontmatterManager.extractFrontmatterRaw(currentFileContent) else ""
        
        // RFC 007: Include active (unpromoted) scraps in today's burn only
        val activeScraps = if (date == LocalDate.now()) scratchDao.getActiveScrapsSync() else emptyList()
        
        // RFC 009: Gratitude Express
        val gratitudes = gratitudeDao.getGratitudesForDateOneShot(date.format(DateTimeFormatter.ISO_DATE))
        
        // 12.11.0: the day's measured health, derived from its health file at each burn, and last
        // night's recovery verdict (Health Connect when it answers, else the vault's health files).
        val health = DailyHealthSection.lines(healthMetricsRepository.getMetrics(date), recoveryReadout(date))

        val games = gameLines(date)
        val newContent = MarkdownBurner.burn(dashboard, timeline, tasks, activeScraps, gratitudes, frontmatter, health, games)
        fileRepository.saveFileLocally(path, newContent)
        // A change in the health lines alone requests no push (the health file never does): it goes
        // up with the next commit, so leaving the app after a step-count refresh adds no commit.
        if (DailyHealthSection.strip(newContent) != DailyHealthSection.strip(currentFileContent)) {
            pushScheduler.requestPush()
        }
    }

    /**
     * Rewrites the board's text for [date] in Room through [transform] (null = unchanged), then burns the day's
     * note when anything changed (15.0's MV: a move's links in today's note, which the burn rebuilds from
     * Room). The mantra, ideas, notes, timeline, tasks, the scraps the burn writes and the gratitude. Null when
     * Room holds no board for that day: its note on disk is then a note like any other.
     */
    suspend fun rewriteText(date: LocalDate, transform: (String) -> String?): Boolean? = withContext(Dispatchers.IO) {
        val dashboard = dashboardDao.getDashboard(date) ?: return@withContext null
        var changed = false
        fun rewritten(text: String): String? = transform(text)?.takeIf { it != text }?.also { changed = true }
        rewritten(dashboard.dailyMantra)?.let { dashboardDao.updateMantra(date, it) }
        rewritten(dashboard.ideasContent)?.let { dashboardDao.updateIdeas(date, it) }
        rewritten(dashboard.notesContent)?.let { dashboardDao.updateNotes(date, it) }
        dashboardDao.getTimelineSnapshot(date).forEach { entry ->
            rewritten(entry.content)?.let { dashboardDao.insertTimelineEntry(entry.copy(content = it)) }
        }
        dashboardDao.getTasksSnapshot(date).forEach { task ->
            rewritten(task.label)?.let { dashboardDao.insertTask(task.copy(label = it)) }
        }
        // As the burn: the active scraps go into today's note only.
        if (date == LocalDate.now()) {
            scratchDao.getActiveScrapsSync().forEach { scrap ->
                rewritten(scrap.content)?.let { scratchDao.updateScrap(scrap.copy(content = it)) }
            }
        }
        gratitudeDao.getGratitudesForDateOneShot(date.format(DateTimeFormatter.ISO_DATE)).forEach { gratitude ->
            rewritten(gratitude.content)?.let { gratitudeDao.insertGratitude(gratitude.copy(content = it)) }
        }
        if (changed) burnToDisk(date)
        changed
    }

    /** The day's game lines; none when the games data can't be read (the burn never fails for it). */
    private suspend fun gameLines(date: LocalDate): List<cloud.wafflecommons.pixelbrainreader.data.utils.TimelineLine> =
        try {
            gameTimeline.get().linesFor(date)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

    private suspend fun recoveryReadout(date: LocalDate): cloud.wafflecommons.pixelbrainreader.data.health.RecoveryReadout? =
        try {
            val nights = recoveryRepository.history(date, cloud.wafflecommons.pixelbrainreader.data.health.RecoveryMath.BASELINE_NIGHTS + 1).nights
            cloud.wafflecommons.pixelbrainreader.data.health.RecoveryMath.readout(nights, date)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null // no verdict line: the rest of the section doesn't depend on it
        }

    /**
     * The 23:50 burn: today's board, and an earlier day only to catch up a burn that didn't run
     * ([RetroactiveBurn]: a week back at most, and never a day whose note lives anywhere else in the
     * vault — an archived daily note came back otherwise, 14.1's Q67).
     */
    suspend fun performRetroactiveExport() = withContext(Dispatchers.IO) {
        val boards = dashboardDao.getAllDashboards().map { it.date }
        val namesInVault by lazy { dailyNoteNamesInVault() }
        val days = cloud.wafflecommons.pixelbrainreader.data.daily.RetroactiveBurn.daysToBurn(
            boards = boards,
            today = LocalDate.now(),
            inJournal = { fileRepository.getLocalFile("10_Journal/${it.format(DateTimeFormatter.ISO_DATE)}.md").exists() },
            // A vault that can't be read is never written into: the day counts as found.
            existsElsewhere = { day ->
                namesInVault?.contains(cloud.wafflecommons.pixelbrainreader.data.daily.RetroactiveBurn.noteName(day)) ?: true
            }
        )
        for (date in days) burnToDisk(date)

        // One full sync for the night's burns: settled decision #6's one exception, kept on purpose
        // (owner, 2026-12-17): it pushes the night's note even when the desktop pushed first, and brings
        // the desktop's changes in before the monthly reports read the vault.
        if (days.isNotEmpty()) {
            fileRepository.syncRepository(null, null, "main")
        }
    }

    /**
     * The file names of every daily note in the vault (`yyyy-MM-dd.md`, any folder, `.git` aside, the
     * desktop's worklogs and mirrors left out: [RetroactiveBurn.countsAsNote]); null when unreadable.
     */
    private fun dailyNoteNamesInVault(): Set<String>? = try {
        val root = fileRepository.getLocalFile("")
        root.walkTopDown()
            .onEnter { it.name != ".git" }
            .filter { it.isFile && cloud.wafflecommons.pixelbrainreader.data.daily.RetroactiveBurn.countsAsNote(it.relativeTo(root).invariantSeparatorsPath) }
            .map { it.name }
            .toSet()
    } catch (e: Exception) {
        android.util.Log.w("DailyDashboardRepo", "Vault walk failed; no earlier day caught up: ${e.javaClass.simpleName}")
        null
    }
}
