package cloud.wafflecommons.pixelbrainreader

import cloud.wafflecommons.pixelbrainreader.data.device.DeviceRole
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import androidx.work.WorkManager
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchCardRetirement
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderScheduler
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.ForegroundRefresher
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.workers.DailyExportWorker
import cloud.wafflecommons.pixelbrainreader.data.workers.DailyWorkScheduler
import cloud.wafflecommons.pixelbrainreader.data.workers.SecurityWatchWorker
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltAndroidApp
class PixelBrainApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var appClock: AppClock

    // dagger.Lazy on purpose: Application.onCreate runs on the main thread for EVERY process start —
    // including the ones WorkManager and widget taps trigger — so the repository graph is only built
    // inside the background coroutines that actually use it.
    @Inject lateinit var vaultDiscoveryRepository: dagger.Lazy<VaultDiscoveryRepository>
    @Inject lateinit var dailyDashboardRepository: dagger.Lazy<DailyDashboardRepository>
    @Inject lateinit var reminderScheduler: dagger.Lazy<ReminderScheduler>
    @Inject lateinit var watchCardRetirement: dagger.Lazy<WatchCardRetirement>
    @Inject lateinit var gamificationRepository: dagger.Lazy<GamificationRepository>
    @Inject lateinit var syncOrchestrator: dagger.Lazy<SyncOrchestrator>
    @Inject lateinit var vaultPingScheduler: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.sync.VaultPingScheduler>
    @Inject lateinit var widgetUpdateManager: dagger.Lazy<WidgetUpdateManager>
    @Inject lateinit var foregroundRefresher: dagger.Lazy<ForegroundRefresher>
    @Inject lateinit var objectiveRepository: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.work.ObjectiveRepository>
    @Inject lateinit var gamesSyncScheduler: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.workers.GamesSyncScheduler>
    @Inject lateinit var gameSessionController: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController>
    @Inject lateinit var vaultPasswordBinding: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.privatevault.VaultPasswordBinding>
    @Inject lateinit var privateVaultRekey: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultRekey>
    @Inject lateinit var watchStatePublisher: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.wear.WatchStatePublisher>
    @Inject lateinit var secondDevicePolicy: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePolicy>
    @Inject lateinit var pulledMoveFollower: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.repository.PulledMoveFollower>
    @Inject lateinit var activeTiles: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.ui.tiles.ActiveTiles>
    @Inject lateinit var sharedScreenReminders: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.meetings.SharedScreenReminders>

    /** Application-scoped coroutine scope — survives Activity recreation. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors.handler)

    override fun onCreate() {
        // The device's role first, before Hilt builds anything that could write the vault
        // (VaultWriteGate) or start the AI (LocalAiManager).
        VaultWriteGate.follow(DeviceRole.load(this))
        ReadOnlyIndexing.switchedOn = ReadOnlyIndexing.load(this)
        super.onCreate()
        // CrashActivity runs in a separate `:crash` process (see manifest);
        // that process boots its own Application instance. Skip all of the
        // main-process init for it: no point scheduling workers / running
        // reconciles in a process whose only job is to show the crash UI,
        // and an exception inside that init would crash-loop the dialog.
        if (!isMainProcess()) {
            return
        }
        // 13.0 (X3): the privacy ledger counts from here, before anything talks to the network.
        cloud.wafflecommons.pixelbrainreader.data.privacy.PrivacyLedger.install(this, appScope)

        Thread.setDefaultUncaughtExceptionHandler(
            cloud.wafflecommons.pixelbrainreader.ui.crash.GlobalExceptionHandler(
                this,
                Thread.getDefaultUncaughtExceptionHandler()
            )
        )
        appClock.start()
        showRefusalNotices()
        // 15.0 (SD2): where a second device may write; only a second device asks, so it goes in whatever the role
        // (a login can make this device one).
        VaultWriteGate.places = secondDevicePolicy.get()
        // 15.0 (SD6): what its screens offer reads the mission log's folder as last read, once here off the main thread.
        if (VaultWriteGate.secondDevice) appScope.launch(Dispatchers.IO) { safely("Second device's places") { secondDevicePolicy.get().refresh() } }
        // 12.18 (V3): the private journal's password, readable until 12.17, goes behind the biometric
        // key at once (a device setting: a read-only device too). The first unlock deletes the old copy.
        appScope.launch { safely("Private vault binding") { vaultPasswordBinding.get().migrateLegacy() } }
        // 12.18 (V1): a change of password a crash interrupted is finished (or dropped) before anything commits.
        if (!VaultWriteGate.readOnly) appScope.launch { safely("Private vault password change") { privateVaultRekey.get().resumeAtStart() } }
        // 15.0 (SD7): moves a pull brought that a stop left before they were followed.
        appScope.launch(Dispatchers.IO) { safely("Pulled moves") { pulledMoveFollower.get().resume() } }
        // Today's health numbers + health-driven habits, refreshed each time the app is opened.
        appScope.launch { safely("Foreground refresher") { foregroundRefresher.get().start() } }
        if (!VaultWriteGate.readOnly) scheduleDailyBurnWork()
        if (!VaultWriteGate.readOnly) scheduleGamesSync()
        scheduleSecurityWatch()
        // 15.0 (VP): the vault pings look on every device, the read-only one too (decisions 6 and 18).
        appScope.launch { safely("Vault pings scheduling") { vaultPingScheduler.get().update() } }
        appScope.launch { safely("Vault pings' notice") { vaultPingScheduler.get().followVisibility() } }
        cancelLegacyGoogleOutboxWorkers()
        // Hydrate the gamification profile from disk first thing so the level/XP shown across the
        // app (and the mutation baseline) is the real saved state from the first frame.
        appScope.launch { safely("Gamification hydrate") { gamificationRepository.get().loadState() } }
        runStartupReconcile()
        // No embeddings (AI) on a read-only device, unless its debug switch (IX, 15.0).
        if (ReadOnlyIndexing.indexes) scheduleVaultIndexing()
        registerBackgroundObserver()
        // (Re)schedule reminder notifications from the saved preferences. Also
        // creates the notification channels. Cheap; runs off the main thread.
        if (!VaultWriteGate.readOnly) appScope.launch { safely("Reminder scheduling") { reminderScheduler.get().reschedule() } }
        // 14.1 (Q8): 13.7's watch mood card is gone, the watch posting its own check-in: its jobs,
        // notification, channel and settings go too, a face still waiting on it logged first (never on a
        // read-only device). Each step is a no-op once done.
        appScope.launch { safely("Watch card retirement") { watchCardRetirement.get().run() } }
        if (!VaultWriteGate.readOnly) appScope.launch { safely("Objectives slot scheduling") { objectiveRepository.get().scheduleSlot() } }
        // v14 (WO2): the watch companion's state, sent when it changes while a watch is nearby. A
        // read-only device sends it too (marked read-only): it shows, and refuses every action.
        appScope.launch { safely("Watch state") { watchStatePublisher.get().start(appScope) } }
        // 15.1 (QT): the tiles whose last words the shade keeps, told when they change.
        appScope.launch { safely("Quick Settings tiles") { activeTiles.get().start() } }
        // 15.1 (MT): a meeting's reminder in the shade loses its title as the screen starts being shared.
        appScope.launch { safely("Shared screen's reminders") { sharedScreenReminders.get().follow() } }
    }

    /**
     * A write refused on a read-only device (VaultWriteGate) shows one short notice, whatever asked
     * for it: a screen, a widget, a tile, a shortcut. A burst of refusals shows it once.
     */
    private fun showRefusalNotices() {
        appScope.launch(Dispatchers.Main) {
            var lastShown = 0L
            VaultWriteGate.refusals.collect {
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastShown == 0L || now - lastShown > REFUSAL_NOTICE_GAP_MS) {
                    lastShown = now
                    android.widget.Toast.makeText(
                        this@PixelBrainApplication, VaultWriteGate.refusalMessage, android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    /**
     * Backfill RAG embeddings in the background. IndexingWorker only embeds files
     * that changed or have no embedding row yet and returns early (no model load)
     * when there's nothing to do — so this is a near-noop once the index is warm.
     * Shares the manual button's unique name with KEEP so an in-flight index isn't disturbed.
     */
    private fun scheduleVaultIndexing() {
        WorkManager.getInstance(this).enqueueUniqueWork(
            cloud.wafflecommons.pixelbrainreader.data.workers.IndexingWorker.UNIQUE_WORK_NAME,
            androidx.work.ExistingWorkPolicy.KEEP,
            cloud.wafflecommons.pixelbrainreader.data.workers.IndexingWorker.request()
        )
    }

    /**
     * Whenever the app goes to the background (ProcessLifecycle ON_STOP):
     *  - burn today's board to its markdown file, so a destructive Room migration can never lose
     *    more than the current moment's edits (see DailyDashboardRepository.rehydrateTodayFromDiskIfEmpty);
     *  - rebuild the widget snapshot, so the home-screen widgets reflect what was just done in the app.
     */
    private fun registerBackgroundObserver() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    // A running game session's notification and check come back (13.1): a reboot or
                    // a swipe removes the notification, and a session started before 13.1 has no check.
                    if (!VaultWriteGate.readOnly) appScope.launch {
                        safely("Game session restore (ON_START)") { gameSessionController.get().restore() }
                    }
                }

                override fun onStop(owner: LifecycleOwner) {
                    appScope.launch {
                        if (!VaultWriteGate.readOnly) safely("Background burn (ON_STOP)") {
                            dailyDashboardRepository.get().burnToDisk(LocalDate.now())
                        }
                        safely("Widget snapshot (ON_STOP)") {
                            widgetUpdateManager.get().scheduleSnapshotUpdate()
                        }
                        cloud.wafflecommons.pixelbrainreader.data.privacy.PrivacyLedger.checkpoint()
                    }
                }
            }
        )
    }

    /** True only inside the default app process (excludes `:crash`). */
    private fun isMainProcess(): Boolean {
        return getProcessName() == packageName
    }

    /**
     * Local-only reconcile that runs every cold start. Distinct from RAG indexing — this only
     * rebuilds derived Room state from on-disk vault files (file index, today's board after a
     * destructive migration, Mood/Habit/Chore tables, gamification profile).
     * Cheap: no embeddings, no network, no Health Connect, no Google.
     */
    private fun runStartupReconcile() {
        appScope.launch {
            // Cold-start recovery: if a destructive Room migration wiped today's board but
            // the last burn is still on disk, rebuild today's dashboard/scraps/gratitude
            // from that markdown. No-op on a normal launch (guarded on an empty Room).
            // Runs FIRST so no scan or UI initialization can insert a blank today row ahead of it.
            safely("Startup today-rehydrate") {
                // A read-only device rebuilds today from the note the phone wrote; a writing one only
                // when Room lost its board (the destructive-migration safety net).
                if (VaultWriteGate.readOnly) dailyDashboardRepository.get().reloadTodayFromDiskReadOnly()
                else dailyDashboardRepository.get().rehydrateTodayFromDiskIfEmpty()
            }
            safely("Startup file reindex") { vaultDiscoveryRepository.get().reindexAll(0L) }
            syncOrchestrator.get().reconcileVaultIntoRoom()
            // The read-only tripwire, armed at every start: a copy that changed shows at once.
            if (VaultWriteGate.readOnly) safely("Read-only tripwire") { syncOrchestrator.get().checkReadOnlyDrift() }
        }
    }

    /** The Games sync's two daily slots (12.17), kept while PlayStation, Xbox (13.3) or Steam (15.1) is connected. */
    private fun scheduleGamesSync() {
        appScope.launch { safely("Games sync scheduling") { gamesSyncScheduler.get().update() } }
    }

    /**
     * The security watch (13.6, WM1), pinned each day like the burn (KEEP-based). A read-only device
     * runs no job: one left from before the switch goes.
     */
    private fun scheduleSecurityWatch() {
        appScope.launch {
            safely("Security watch scheduling") {
                val workManager = WorkManager.getInstance(this@PixelBrainApplication)
                if (VaultWriteGate.readOnly) {
                    workManager.cancelUniqueWork(SecurityWatchWorker.UNIQUE_WORK_NAME)
                } else {
                    SecurityWatchWorker.ensureScheduled(workManager)
                }
            }
        }
    }

    /**
     * Pins the nightly 23:50 burn. KEEP-based at startup (never replaces a run that may be due
     * right now); the worker re-pins itself after each run so the schedule never drifts.
     */
    private fun scheduleDailyBurnWork() {
        appScope.launch {
            safely("Daily burn scheduling") {
                DailyWorkScheduler.ensureScheduled(
                    WorkManager.getInstance(this@PixelBrainApplication),
                    DailyExportWorker.UNIQUE_WORK_NAME,
                    DailyExportWorker.BURN_TIME
                ) { DailyExportWorker.buildRequest() }
            }
        }
    }

    /**
     * Google sync is now import-only and runs inside SyncOrchestrator's
     * foreground cycle. The previous outbox-drain workers ("TaskSyncWorker",
     * "CalendarSyncWorker") have been removed, but devices upgrading from an
     * older build may still have them enqueued in WorkManager's database.
     * Cancel by name so they don't keep firing against a class that no longer exists.
     */
    private fun cancelLegacyGoogleOutboxWorkers() {
        val wm = WorkManager.getInstance(this)
        wm.cancelUniqueWork("TaskSyncWorker")
        wm.cancelUniqueWork("CalendarSyncWorker")
    }

    private suspend fun safely(label: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("PixelBrainApp", "$label failed", e)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    private companion object {
        /** Refusals closer together than this show one notice. */
        const val REFUSAL_NOTICE_GAP_MS = 3_000L
    }
}
