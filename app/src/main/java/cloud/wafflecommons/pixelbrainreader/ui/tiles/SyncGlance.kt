package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.guard.ConfidentialityGuard
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.LastSync
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.workers.SyncNowWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where the sync stands, for its tile (15.1's QT): whether one runs, whichever of the app's two sync paths
 * runs it, or was just asked for by the tile, what waits for the owner, and how the last one ended.
 */
@Singleton
class SyncGlance @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val orchestrator: SyncOrchestrator,
    private val files: FileRepository,
    private val git: JGitProvider,
    private val guard: ConfidentialityGuard,
    private val coordinator: GitSyncCoordinator,
    private val preferences: UserPreferencesRepository
) {
    data class Now(val syncing: Boolean, val need: TileWords.SyncNeed?, val last: LastSync?)

    fun now(): Flow<Now> =
        combine(
            combine(orchestrator.syncState, files.syncStatus, SyncNowWorker.pending(context)) { state, step, asked ->
                asked || state is SyncState.Syncing || step != null
            },
            guard.held,
            git.conflictStops.onStart { emit(Unit) },
            // This process's own is the newer one; the kept one speaks until a sync ends here.
            combine(coordinator.lastSync, preferences.lastSync) { live, kept -> live ?: kept }
        ) { syncing, held, _, last ->
            val need = when {
                git.pendingConflict() != null -> TileWords.SyncNeed.CONFLICT
                held.isNotEmpty() -> TileWords.SyncNeed.HELD
                else -> null
            }
            Now(syncing, need, last)
        }.distinctUntilChanged()
}
