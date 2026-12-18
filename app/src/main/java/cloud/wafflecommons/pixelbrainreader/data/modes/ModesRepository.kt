package cloud.wafflecommons.pixelbrainreader.data.modes

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.ExistingWorkPolicy
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import cloud.wafflecommons.pixelbrainreader.data.vault.MovedPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private val Context.modesStore: DataStore<Preferences> by preferencesDataStore(name = "context_modes")

/**
 * Work / Personal / Off. The configuration (work folders, schedule, leaves, key dates) lives in the
 * vault so it syncs; the manual choice and screen-share-safe flag are this device's own state.
 * [visibility] is the one policy every surface filters with.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ModesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fileRepository: FileRepository,
    private val pushScheduler: VaultPushScheduler,
    appClock: AppClock,
    @param:ApplicationScope private val appScope: CoroutineScope,
    private val widgetUpdateManager: dagger.Lazy<WidgetUpdateManager>
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val writeMutex = Mutex()

    // Off's defaults (13.7, OH) hold on a device without the file too.
    private val _config = MutableStateFlow(ModeDefaults.applied(ModesConfig()))
    val config: StateFlow<ModesConfig> = _config.asStateFlow()

    /** Whether [config] holds what this process read from (or wrote to) the vault, not the defaults. */
    @Volatile
    private var loadedFromDisk = false

    private val devicePrefs: Flow<Preferences> = context.modesStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    private val override: Flow<ModeOverride?> = devicePrefs.map(::overrideOf)
    private val screenShareSafe: Flow<Boolean> = devicePrefs.map { it[KEY_SCREEN_SHARE_SAFE] ?: false }

    /** Re-evaluates the schedule every minute while the app is visible. */
    private val ticks: Flow<Long> = appClock.isInForeground.flatMapLatest { foreground ->
        if (!foreground) {
            flowOf(System.currentTimeMillis())
        } else {
            flow {
                while (true) {
                    val now = System.currentTimeMillis()
                    emit(now)
                    delay(MINUTE_MS - now % MINUTE_MS)
                }
            }
        }
    }

    val visibility: StateFlow<Visibility> = combine(_config, override, screenShareSafe, ticks) { cfg, ov, safe, _ ->
        compute(cfg, ov, safe)
    }.stateIn(appScope, SharingStarted.Eagerly, Visibility.ALL)

    init {
        appScope.launch { reload() }
        // A read-only device runs no job (13.6, WM2): the widgets' look at the mode left from before the switch goes.
        if (VaultWriteGate.readOnly) appScope.launch { widgetUpdateManager.get().cancelModeRender() }
        // A widget hidden in one mode follows the mode while the app runs (13.6, WM2): a manual
        // choice, the Mode tile, a boundary while the app is open, a widget's modes changed.
        appScope.launch {
            visibility.map { it.mode to it.hiddenWidgets }.distinctUntilChanged().drop(1).collect {
                widgetUpdateManager.get().triggerUpdate()
            }
        }
    }

    /** Re-reads the configuration from the vault (at start and after every sync). */
    suspend fun reload() {
        val changed = withContext(Dispatchers.IO) {
            val read = readFromDisk() ?: return@withContext false
            val wasLoaded = loadedFromDisk
            val differs = read != _config.value
            _config.value = read
            loadedFromDisk = true
            wasLoaded && differs
        }
        // The first read in a process keeps the job waiting (or the one running): replacing it
        // here would cancel the job that started this very process. A configuration that changed
        // since (a leave or a rule a sync pulled) moves it.
        scheduleWidgetModeRender(if (changed) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
    }

    /**
     * Pins the widgets' next look at the mode (13.6, WM2) at the next moment the mode changes on its
     * own ([ModeResolver.nextChange]), so a widget follows it while the app is closed. Nothing on a
     * read-only device; a failure only leaves the widgets' 30-minute refresh.
     */
    suspend fun scheduleWidgetModeRender(policy: ExistingWorkPolicy) {
        if (VaultWriteGate.readOnly) return
        try {
            val zone = ZoneId.systemDefault()
            val prefs = devicePrefs.first()
            val cfg = withContext(Dispatchers.IO) { readFromDisk() } ?: _config.value
            val next = ModeResolver.nextChange(cfg, overrideOf(prefs), LocalDateTime.now(), zone)
            widgetUpdateManager.get().scheduleModeRender(next?.atZone(zone)?.toInstant()?.toEpochMilli(), policy)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The widgets' next look at the mode not scheduled: ${e.javaClass.simpleName}")
        }
    }

    /**
     * The next moment the mode changes on its own ([ModeResolver.nextChange]), epoch milliseconds, as
     * the widgets' next look takes it (v14, WO2: the watch's state follows it while the app is in
     * the background, where [visibility] doesn't tick). Null when none is planned or it can't be read.
     */
    suspend fun nextChangeMillis(): Long? = try {
        val zone = ZoneId.systemDefault()
        val prefs = devicePrefs.first()
        val cfg = withContext(Dispatchers.IO) { readFromDisk() } ?: _config.value
        ModeResolver.nextChange(cfg, overrideOf(prefs), LocalDateTime.now(), zone)?.atZone(zone)?.toInstant()?.toEpochMilli()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The next mode change not read: ${e.javaClass.simpleName}")
        null
    }

    /**
     * For workers and widgets: the configuration on disk. A process a worker or widget started
     * still holds the defaults in [config] (settled decision 8).
     */
    suspend fun currentConfig(): ModesConfig = withContext(Dispatchers.IO) { readFromDisk() ?: _config.value }

    /** For workers and widgets: the policy right now, without waiting for the flows. */
    suspend fun currentVisibility(): Visibility = withContext(Dispatchers.IO) {
        val cfg = readFromDisk() ?: _config.value
        val prefs = devicePrefs.first()
        compute(cfg, overrideOf(prefs), prefs[KEY_SCREEN_SHARE_SAFE] ?: false)
    }

    /**
     * For a notification's poster (13.6, WM3): the mode now, read from disk; null when it can't be
     * known — the file is there but doesn't read and this process never read one (its defaults
     * would say Work), or anything fails. Null means the notification shows.
     */
    suspend fun modeAtPostTime(): ContextMode? = try {
        withContext(Dispatchers.IO) {
            val cfg = readFromDisk()
                ?: if (!loadedFromDisk && fileRepository.fileExists(PATH)) return@withContext null else _config.value
            val prefs = devicePrefs.first()
            compute(cfg, overrideOf(prefs), prefs[KEY_SCREEN_SHARE_SAFE] ?: false).mode
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The mode at post time not read: ${e.javaClass.simpleName}")
        null
    }

    /**
     * The calendar's leaves (E3): [events] replace the leaves the calendar made, typed ones untouched;
     * written only when something changed. True when it wrote.
     */
    suspend fun syncCalendarLeaves(events: List<CalendarLeaves.Event>, today: java.time.LocalDate): Boolean {
        if (CalendarLeaves.merge(currentConfig().leavePeriods, events, today) == null) return false
        updateConfig { cfg -> CalendarLeaves.merge(cfg.leavePeriods, events, today)?.let { cfg.copy(leavePeriods = it) } ?: cfg }
        return true
    }

    /** Applies [transform] to the configuration ON DISK (settled decision #8) and syncs it. */
    suspend fun updateConfig(transform: (ModesConfig) -> ModesConfig) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val base = readFromDisk() ?: if (fileRepository.fileExists(PATH)) {
                // Unreadable: move it aside before rewriting, never overwrite it.
                fileRepository.moveAsideCorrupt(PATH)
                _config.value
            } else {
                _config.value
            }
            val updated = transform(base)
            fileRepository.saveFileLocally(PATH, json.encodeToString(ModesConfig.serializer(), updated) + "\n")
            _config.value = updated
            loadedFromDisk = true
            pushScheduler.requestPush()
            // The quick-actions widget shows the toolkit's name.
            if (updated.toolkitName != base.toolkitName) widgetUpdateManager.get().triggerUpdate()
        }
        scheduleWidgetModeRender(ExistingWorkPolicy.REPLACE)
    }

    /** The folders a move took (15.0's MV, R36): written only when a work folder or a personal project moved. */
    suspend fun followMove(from: String, to: String) {
        fun moved(config: ModesConfig) = config.copy(
            workFolders = MovedPaths.followAll(config.workFolders, from, to),
            personalProjects = MovedPaths.followAll(config.personalProjects, from, to)
        )
        val onDisk = withContext(Dispatchers.IO) { readFromDisk() } ?: return
        if (moved(onDisk) == onDisk) return
        updateConfig { moved(it) }
    }

    /** A manual mode, until the next schedule change or midnight. */
    suspend fun setManualMode(mode: ContextMode) {
        val now = LocalDateTime.now()
        writeManualMode(mode, ModeResolver.overrideUntil(currentConfig(), now))
    }

    /**
     * A manual mode chosen at [at] (v14, WO2: the watch's tap, which may arrive late), until the next
     * schedule change or the midnight after [at], as a choice made then would; false, and nothing
     * written, when that choice would already have ended by [now]. The config is read from disk: a
     * process the watch's message started still holds the defaults (settled decision #8).
     */
    suspend fun setManualModeChosenAt(mode: ContextMode, at: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val until = ModeResolver.overrideUntil(currentConfig(), at)
        if (!until.isAfter(now)) return false
        writeManualMode(mode, until)
        return true
    }

    private suspend fun writeManualMode(mode: ContextMode, until: LocalDateTime) {
        val untilMillis = until.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.modesStore.edit {
            it[KEY_MANUAL_MODE] = mode.name
            it[KEY_MANUAL_UNTIL] = untilMillis
        }
        scheduleWidgetModeRender(ExistingWorkPolicy.REPLACE)
    }

    suspend fun clearManualMode() {
        context.modesStore.edit {
            it.remove(KEY_MANUAL_MODE)
            it.remove(KEY_MANUAL_UNTIL)
        }
        scheduleWidgetModeRender(ExistingWorkPolicy.REPLACE)
    }

    suspend fun setScreenShareSafe(enabled: Boolean) {
        context.modesStore.edit { it[KEY_SCREEN_SHARE_SAFE] = enabled }
        // The health, companion and mood widgets hide their figures too: rebuild and re-render them.
        widgetUpdateManager.get().scheduleSnapshotUpdate()
        widgetUpdateManager.get().triggerUpdate()
    }

    private fun compute(cfg: ModesConfig, ov: ModeOverride?, safe: Boolean): Visibility {
        val now = LocalDateTime.now()
        val resolved = ModeResolver.resolve(cfg, ov, now, ZoneId.systemDefault())
        return Visibility(
            resolved.mode, resolved.source, safe, cfg.workFolders, resolved.leave, cfg.appearance(),
            withChild = resolved.withChild,
            // The children home now by name, or who isn't (13.7: several children).
            childLabel = cfg.custody.labelAt(now, cfg.endTime()),
            personalProjects = cfg.personalProjects,
            hiddenTabs = ModeTabs.hiddenIn(cfg, resolved.mode),
            hiddenWidgets = ModeWidgets.hiddenIn(cfg, resolved.mode),
            hiddenBlocks = ModeBlocks.hiddenIn(cfg, resolved.mode)
        )
    }

    private fun overrideOf(prefs: Preferences): ModeOverride? {
        val mode = prefs[KEY_MANUAL_MODE]?.let { name -> ContextMode.entries.firstOrNull { it.name == name } } ?: return null
        return ModeOverride(mode, prefs[KEY_MANUAL_UNTIL] ?: 0L)
    }

    /** Null when the file is missing or unreadable. */
    private suspend fun readFromDisk(): ModesConfig? {
        val raw = fileRepository.readFile(PATH) ?: return null
        return try {
            ModeDefaults.applied(json.decodeFromString(ModesConfig.serializer(), raw))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Modes configuration unreadable; keeping the current one", e)
            null
        }
    }

    companion object {
        const val PATH = "10_Journal/system/context_modes.json"
        private const val TAG = "ModesRepository"
        private const val MINUTE_MS = 60_000L
        private val KEY_MANUAL_MODE = stringPreferencesKey("manual_mode")
        private val KEY_MANUAL_UNTIL = longPreferencesKey("manual_until")
        private val KEY_SCREEN_SHARE_SAFE = booleanPreferencesKey("screen_share_safe")
    }
}
