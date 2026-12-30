package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.remote.SyncResult
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.GoogleCalendarRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.GoogleTaskRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.usecase.SyncHealthDataUseCase
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.domain.gamification.AutomateHabitsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The granular sub-steps of a sync cycle, each with a user-facing label so the pull-to-refresh
 * indicator can show WHAT is being refreshed instead of a generic string.
 */
enum class SyncStep(val label: String) {
    PULLING("Fetching notes…"),
    INDEXING("Indexing vault…"),
    HEALTH("Syncing health…"),
    HABITS("Updating habits…"),
    GOOGLE("Syncing Google…"),
    PUSHING("Pushing changes…"),
    RECONCILING("Reconciling…")
}

/**
 * Represents the current state of the global sync cycle.
 */
sealed class SyncState {
    object Idle : SyncState()
    /** In progress. [step] names the current phase for the UI. */
    data class Syncing(val step: SyncStep = SyncStep.PULLING) : SyncState()
    object Success : SyncState()
    data class Error(val message: String) : SyncState()
}

/**
 * Global Sync Orchestrator.
 * Owns the strict Git→Health→Git sync sequence and exposes observable state.
 *
 * Design:
 * - Sequential execution: Pull (rebase) → Health Sync → Add/Commit/Push
 * - Mutex lock prevents concurrent sync cycles
 * - 60-second cooldown for automatic callers; user-initiated (forced) syncs bypass it
 * - All I/O runs on Dispatchers.IO
 */
@Singleton
class SyncOrchestrator @Inject constructor(
    private val jGitProvider: JGitProvider,
    private val syncHealthDataUseCase: SyncHealthDataUseCase,
    private val googleCalendarRepository: GoogleCalendarRepository,
    private val googleTaskRepository: GoogleTaskRepository,
    private val vaultDiscoveryRepository: VaultDiscoveryRepository,
    private val moodRepository: MoodRepository,
    private val moodTagRepository: MoodTagRepository,
    private val habitRepository: HabitRepository,
    private val choreRepository: ChoreRepository,
    private val gamificationRepository: GamificationRepository,
    private val automateHabitsUseCase: AutomateHabitsUseCase,
    private val dailyDashboardRepository: DailyDashboardRepository,
    private val gitSyncCoordinator: GitSyncCoordinator,
    @param:ApplicationScope private val appScope: CoroutineScope,
    private val modesRepository: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository>,
    private val syncDigestRepository: dagger.Lazy<SyncDigestRepository>,
    private val healthMetricsRepository: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository>,
    private val historyFetcher: dagger.Lazy<VaultHistoryFetcher>,
    private val meetingReminders: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingReminderScheduler>
) {
    companion object {
        private const val TAG = "SyncOrchestrator"
        private const val COOLDOWN_MS = 60_000L // 60 seconds
    }

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    // Shared with FileRepository.syncRepository so explicit saves and the foreground
    // cycle can't interleave their commit→pull→push sequences.
    private val syncMutex get() = gitSyncCoordinator.mutex

    @Volatile
    private var lastSyncTimestamp: Long = 0L

    /**
     * Fire-and-forget entry point for the UI (pull-to-refresh). The cycle runs in the APPLICATION
     * scope, not the caller's viewModelScope: leaving the screen mid-sync used to cancel the cycle
     * between its commit and its push.
     */
    fun requestSync(force: Boolean = false) {
        appScope.launch {
            try {
                executeFullSyncCycle(force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sync cycle crashed", e)
            }
        }
    }

    /**
     * Executes the full sync cycle: Pull (rebase) → Health Sync → Add/Commit/Push.
     *
     * - Skips when a cycle is already running.
     * - Automatic callers skip when the git lock is busy or during the cooldown; a user-initiated
     *   ([force]) sync waits for the lock (e.g. a background push) instead of silently no-op'ing.
     * - Health / Google failures are non-fatal and logged.
     *
     * @return true if the full cycle completed successfully.
     */
    suspend fun executeFullSyncCycle(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (_syncState.value is SyncState.Syncing) {
            Log.d(TAG, "Sync skipped: a cycle is already running")
            return@withContext false
        }
        if (force) {
            // Show progress right away: a user-initiated sync may first wait for a background git
            // writer (batched push, foreground health refresh) to release the lock.
            _syncState.value = SyncState.Syncing(SyncStep.PULLING)
            try {
                syncMutex.lock()
            } catch (e: CancellationException) {
                if (_syncState.value is SyncState.Syncing) _syncState.value = SyncState.Idle
                throw e
            }
        } else if (!syncMutex.tryLock()) {
            Log.d(TAG, "Sync skipped: git lock busy")
            return@withContext false
        }

        val endedBefore = lastSyncTimestamp
        try {
            runCycle(force)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Sync cycle failed unexpectedly", e)
            _syncState.value = SyncState.Error("Sync failed: ${e.message}")
            lastSyncTimestamp = System.currentTimeMillis()
            false
        } finally {
            // A cancelled (or crashed) cycle must never leave the UI spinning forever.
            if (_syncState.value is SyncState.Syncing) _syncState.value = SyncState.Idle
            // A cycle that was skipped or cancelled ended nothing.
            if (lastSyncTimestamp != endedBefore) gitSyncCoordinator.syncEnded(ok = _syncState.value is SyncState.Success, atMillis = lastSyncTimestamp)
            syncMutex.unlock()
        }
    }

    private suspend fun runCycle(force: Boolean): Boolean {
        // Cooldown check — bypassed for user-initiated (force) refreshes so a manual
        // pull-to-refresh always does something instead of silently no-op'ing.
        val now = System.currentTimeMillis()
        if (!force && now - lastSyncTimestamp < COOLDOWN_MS) {
            Log.d(TAG, "Sync skipped: cooldown active (${(COOLDOWN_MS - (now - lastSyncTimestamp)) / 1000}s remaining)")
            return false
        }

        // Guard: repo must be initialized
        if (!jGitProvider.isReady()) {
            Log.w(TAG, "Sync skipped: repository not initialized")
            return false
        }

        _syncState.value = SyncState.Syncing(SyncStep.PULLING)
        Log.i(TAG, "=== Starting Full Sync Cycle ===")

        // A read-only device only follows GitHub: no burn, no commit, no Health or Google, no push.
        if (VaultWriteGate.readOnlyDevice) return runReadOnlyCycle()
        // A second device (15.0's SD3) commits, pulls and pushes its own changes, without the phone's
        // phases: no burn, no Health Connect, no Google; today's board and health are the phone's.
        val phone = !VaultWriteGate.secondDevice

        // Phase 0a: Burn today's Room-only board (dashboard/timeline/tasks/scraps/gratitude)
        // to its markdown file BEFORE we commit, so the vault copy is always fresh and ships
        // in the same commit as everything else. Non-fatal.
        if (phone) {
            Log.i(TAG, "Phase 0a: Eager burn of today's board...")
            runCatching { dailyDashboardRepository.burnToDisk(LocalDate.now()) }
                .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Phase 0a: Eager burn failed (non-fatal)", it) }
        }

        // Phase 0: Commit any pending local edits BEFORE the pull. JGit's rebase requires a
        // clean working tree; commit() self-stages and is a no-op when nothing changed.
        // A commit held by the confidentiality guard stops the cycle here: the edits stay staged,
        // so the rebase couldn't run anyway, and the user has something to review.
        Log.i(TAG, "Phase 0: Pre-pull commit of local edits...")
        val preCommit = jGitProvider.commit("Auto-sync: local edits before pull")
        when (val failure = preCommit.exceptionOrNull()) {
            null -> Unit
            is CancellationException -> throw failure
            is CommitHeldException -> {
                Log.w(TAG, "Phase 0: commit held (the confidentiality guard, or a second device's places); sync stopped before the pull")
                _syncState.value = SyncState.Error(failure.message.orEmpty())
                lastSyncTimestamp = System.currentTimeMillis()
                return false
            }
            else -> Log.w(TAG, "Phase 0: Pre-pull commit failed (non-fatal)", failure)
        }

        // Phase 1: Git Pull (Rebase). HEAD before it feeds the sync digest (what the pull brought).
        Log.i(TAG, "Phase 1: Pull (rebase)...")
        val headBeforePull = jGitProvider.headId()
        when (val pullResult = jGitProvider.pull()) {
            is SyncResult.Success -> {
                Log.i(TAG, "Phase 1: Pull OK")
                syncDigestRepository.get().recordPull(headBeforePull)
            }
            is SyncResult.ResolvedWithConflicts -> {
                // pull() already aborted the rebase and backed up the conflicting local files:
                // local now DIVERGES from remote, so a push could never fast-forward. Stop with
                // an actionable state instead of pushing into diverged history.
                Log.w(TAG, "Phase 1: Pull hit ${pullResult.backedUpFilesCount} conflict(s); local backed up, manual merge needed")
                _syncState.value = SyncState.Error(SyncConflicts.STOPPED_MESSAGE)
                lastSyncTimestamp = System.currentTimeMillis()
                return false
            }
            is SyncResult.ConflictPending -> {
                // A conflict waits for the owner's choices (S1): nothing pulled, nothing pushed.
                Log.w(TAG, "Phase 1: Pull paused, ${pullResult.paths.size} conflicted file(s) wait for a choice")
                _syncState.value = SyncState.Error(SyncConflicts.PAUSED_MESSAGE)
                lastSyncTimestamp = System.currentTimeMillis()
                return false
            }
            is SyncResult.Error -> {
                Log.e(TAG, "Phase 1: Pull FAILED", pullResult.exception)
                _syncState.value = SyncState.Error("Pull failed: ${pullResult.exception.message}")
                lastSyncTimestamp = System.currentTimeMillis()
                return false
            }
        }

        // Phase 1.5: Reindex Room from vault FS — keeps the index honest after the pull.
        _syncState.value = SyncState.Syncing(SyncStep.INDEXING)
        Log.i(TAG, "Phase 1.5: Reindexing Room (post-pull)...")
        runCatching { vaultDiscoveryRepository.reindexAll(0L) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Post-pull reindex failed (non-fatal)", it) }

        if (phone) {
            readTodaysNoteIfNew()
            runPhonePhases()
        } else {
            afterSecondDevicePull()
        }

        // Phase 3: Commit + Push (commit() stages everything itself)
        _syncState.value = SyncState.Syncing(SyncStep.PUSHING)
        Log.i(TAG, "Phase 3: Commit/Push...")
        // What the middle phases wrote can be held too; the commits already recorded passed the
        // guard, so they are still pushed, and the cycle ends on the hold instead of Success.
        var held: CommitHeldException? = null
        try {
            held = jGitProvider.commit("Auto-sync: lifecycle foreground cycle").exceptionOrNull() as? CommitHeldException
            val pushResult = jGitProvider.push()
            if (pushResult.isSuccess) {
                Log.i(TAG, "Phase 3: Push OK")
            } else {
                // A failed or REJECTED push is a Result.failure, not an exception — surface it,
                // never fall through to Success.
                val msg = pushResult.exceptionOrNull()?.message ?: "unknown push failure"
                Log.e(TAG, "Phase 3: Push FAILED: $msg")
                _syncState.value = SyncState.Error("Push failed: $msg")
                lastSyncTimestamp = System.currentTimeMillis()
                return false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Phase 3: Commit/Push failed", e)
            _syncState.value = SyncState.Error("Push failed: ${e.message}")
            lastSyncTimestamp = System.currentTimeMillis()
            return false
        }

        // Phase 3.5: Reindex Room from vault FS so post-write state is reflected in the index.
        Log.i(TAG, "Phase 3.5: Reindexing Room (post-push)...")
        runCatching { vaultDiscoveryRepository.reindexAll(0L) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Post-push reindex failed (non-fatal)", it) }

        // Phase 4: Reconcile the JSON-backed domains (newly pulled from git) into Room inline,
        // so the UI sees freshly synced state before this method returns.
        _syncState.value = SyncState.Syncing(SyncStep.RECONCILING)
        Log.i(TAG, "Phase 4: Inline vault JSON → Room reconcile...")
        reconcileVaultIntoRoom()

        lastSyncTimestamp = System.currentTimeMillis()
        if (held != null) {
            Log.w(TAG, "=== Sync Cycle Complete, new changes held by the confidentiality guard ===")
            _syncState.value = SyncState.Error(held.message.orEmpty())
            return false
        }
        Log.i(TAG, "=== Full Sync Cycle Complete ===")
        _syncState.value = SyncState.Success
        historyFetcher.get().continueInBackground() // the rest of a shallow clone's history, if any
        return true
    }

    /**
     * Today's note as the pull left it, when Room holds no board for today: since 15.1 a sync no longer needs
     * the app opened that day (the Sync tile), and a note written on the desktop may have just come in. Google's
     * import would create an empty board, which the next burn writes over that note. What the note holds outside
     * the board's sections joins its Notes. A no-op once Room holds the day.
     */
    private suspend fun readTodaysNoteIfNew() {
        runCatching { dailyDashboardRepository.rehydrateTodayFromDiskIfEmpty() }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Phase 1.6: today's note couldn't be read (non-fatal)", it) }
    }

    /**
     * The phone's middle phases, between the pull and the push: today's Health Connect metrics, the
     * habits they tick, and the Google import. Each non-fatal.
     */
    private suspend fun runPhonePhases() {
        // Phase 2: Health Data Sync (non-fatal)
        _syncState.value = SyncState.Syncing(SyncStep.HEALTH)
        Log.i(TAG, "Phase 2: Health data sync...")
        try {
            val healthResult = syncHealthDataUseCase.invoke()
            if (healthResult.isSuccess) {
                Log.i(TAG, "Phase 2: Health sync OK")
            } else {
                Log.w(TAG, "Phase 2: Health sync failed (non-fatal): ${healthResult.exceptionOrNull()?.message}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Phase 2: Health sync exception (non-fatal)", e)
        }

        // Phase 2.6: Habit automation — propagate the freshly-written health metrics into habit
        // logs BEFORE the push, so the same commit ships both. Non-fatal.
        _syncState.value = SyncState.Syncing(SyncStep.HABITS)
        Log.i(TAG, "Phase 2.6: Habit automation (health → habits)...")
        runCatching { automateHabitsUseCase(LocalDate.now()) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Phase 2.6: Habit automation failed (non-fatal)", it) }

        // Phase 2.5: Google Ecosystem Sync (non-fatal)
        _syncState.value = SyncState.Syncing(SyncStep.GOOGLE)
        Log.i(TAG, "Phase 2.5: Google Ecosystem sync...")
        try {
            val calRes = googleCalendarRepository.syncTodayEvents()
            val taskRes = googleTaskRepository.syncPendingTasks()
            calRes.fold(
                onSuccess = { Log.i(TAG, "Phase 2.5: Calendar import returned $it event(s)") },
                onFailure = { Log.w(TAG, "Phase 2.5: Calendar import failed", it) }
            )
            // Today's meetings still to come get their prep notification (when switched on).
            if (calRes.isSuccess) meetingReminders.get().reschedule()
            // An all-day "Congés" in the owner's calendars becomes a leave (E3, 12.21).
            if (calRes.isSuccess) {
                googleCalendarRepository.upcomingLeaves().onSuccess { leaves ->
                    if (modesRepository.get().syncCalendarLeaves(leaves, LocalDate.now())) {
                        Log.i(TAG, "Phase 2.5: leaves from the calendar updated (${leaves.size})")
                    }
                }
            }
            taskRes.fold(
                onSuccess = { Log.i(TAG, "Phase 2.5: Tasks import returned $it task(s)") },
                onFailure = { Log.w(TAG, "Phase 2.5: Tasks import failed", it) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Phase 2.5: Google sync threw (non-fatal)", e)
        }
    }

    /**
     * A second device's middle phase (15.0's SD3): today's board and health follow the files the
     * phone wrote, as on a read-only device; nothing of the phone's is written here.
     */
    private suspend fun afterSecondDevicePull() {
        runCatching { dailyDashboardRepository.reloadTodayFromDiskReadOnly() }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Second device: board reload failed (non-fatal)", it) }
        healthMetricsRepository.get().notifyChanged()
    }

    private val _readOnlyDrift = MutableStateFlow<List<String>>(emptyList())

    /**
     * The read-only tripwire: what a read-only device's copy holds that GitHub doesn't, although
     * nothing may write it. Empty on a healthy device; the Daily screen offers a reset otherwise.
     */
    val readOnlyDrift: StateFlow<List<String>> = _readOnlyDrift.asStateFlow()

    /**
     * A read-only device's cycle: fast-forward from GitHub (JGitProvider.pull), then refresh what
     * the screens read (file index, then Room from the vault JSON). Nothing is burnt, written,
     * committed or pushed; a copy that changed anyway stops the cycle on the tripwire.
     */
    private suspend fun runReadOnlyCycle(): Boolean {
        Log.i(TAG, "=== Read-only cycle: follow GitHub ===")
        val headBeforePull = jGitProvider.headId()
        val pullError = when (val pullResult = jGitProvider.pull()) {
            is SyncResult.Success -> {
                syncDigestRepository.get().recordPull(headBeforePull)
                null
            }
            is SyncResult.ResolvedWithConflicts -> "Pull stopped on a conflict."
            is SyncResult.ConflictPending -> SyncConflicts.PAUSED_MESSAGE
            is SyncResult.Error -> pullResult.exception.message ?: "Pull failed"
        }
        checkReadOnlyDrift()
        // Today's board follows the note the phone wrote (the device has no edits of its own).
        runCatching { dailyDashboardRepository.reloadTodayFromDiskReadOnly() }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Read-only board reload failed (non-fatal)", it) }
        if (pullError != null) {
            _syncState.value = SyncState.Error(pullError)
            lastSyncTimestamp = System.currentTimeMillis()
            return false
        }
        _syncState.value = SyncState.Syncing(SyncStep.INDEXING)
        runCatching { vaultDiscoveryRepository.reindexAll(0L) }
            .onFailure { if (it is CancellationException) throw it; Log.w(TAG, "Read-only reindex failed (non-fatal)", it) }
        _syncState.value = SyncState.Syncing(SyncStep.RECONCILING)
        reconcileVaultIntoRoom()
        healthMetricsRepository.get().notifyChanged() // the phone's health files, re-read
        lastSyncTimestamp = System.currentTimeMillis()
        val drift = _readOnlyDrift.value
        if (drift.isNotEmpty()) {
            _syncState.value = SyncState.Error("This read-only device changed ${drift.size} file(s): reset it to GitHub.")
            return false
        }
        _syncState.value = SyncState.Success
        historyFetcher.get().continueInBackground() // the rest of a shallow clone's history, if any
        return true
    }

    /**
     * What a read-only device does after a pull that didn't come from [runReadOnlyCycle] (the file
     * list's refresh): the tripwire, then today's board and health from the files the phone wrote.
     */
    suspend fun afterReadOnlyPull() {
        if (!VaultWriteGate.readOnly) return
        checkReadOnlyDrift()
        runCatching { dailyDashboardRepository.reloadTodayFromDiskReadOnly() }
            .onFailure { if (it is CancellationException) throw it }
        healthMetricsRepository.get().notifyChanged()
    }

    /** Re-reads the tripwire (empty when the device writes, or when its copy is still GitHub's). */
    suspend fun checkReadOnlyDrift() {
        // The read-only device's tripwire alone: a second device's local changes are its own writes.
        if (!VaultWriteGate.readOnlyDevice) {
            _readOnlyDrift.value = emptyList()
            return
        }
        val changes = jGitProvider.localChanges()
        _readOnlyDrift.value = when {
            changes.unreadable -> listOf("(the copy could not be read)")
            else -> changes.files + if (changes.unpushedCommits > 0) listOf("${changes.unpushedCommits} local commit(s)") else emptyList()
        }
    }

    /**
     * Makes a read-only device's copy GitHub's again (JGitProvider.resetToRemote: it holds nothing
     * of its own), then refreshes the screens. Refused on a device that writes.
     */
    suspend fun resetToGitHub(): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val result = jGitProvider.resetToRemote()
            if (result.isSuccess) {
                runCatching { vaultDiscoveryRepository.reindexAll(0L) }
                    .onFailure { if (it is CancellationException) throw it }
                reconcileVaultIntoRoom()
                runCatching { dailyDashboardRepository.reloadTodayFromDiskReadOnly() }
                    .onFailure { if (it is CancellationException) throw it }
                healthMetricsRepository.get().notifyChanged()
                syncDigestRepository.get().afterReset()
            }
            checkReadOnlyDrift()
            result
        }
    }

    /**
     * Rebuilds the state derived from the vault JSON — Room's Mood / Habit / Chore tables, the
     * gamification profile and the mood-tag list. Shared by the sync cycle, the file-list refresh,
     * cold start and first login (whose clone used to leave these tables empty until the next
     * restart). Each step is independent, non-fatal, and writes nothing when the vault is unchanged.
     */
    suspend fun reconcileVaultIntoRoom() {
        reconcileStep("Mood") { moodRepository.syncWithFileSystem() }
        reconcileStep("Mood tags") { moodTagRepository.reload() }
        reconcileStep("Habit") { habitRepository.syncWithFileSystem() }
        reconcileStep("Chore") { choreRepository.syncWithFileSystem() }
        reconcileStep("Gamification") { gamificationRepository.loadState() }
        reconcileStep("Modes") { modesRepository.get().reload() }
    }

    private suspend fun reconcileStep(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$name reconcile failed (non-fatal)", e)
        }
    }
}
