package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.Context
import android.service.quicksettings.TileService
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklistSource
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Asks the shade to look again at the tiles it keeps the last words of ([ShadeTile.active]): when what one
 * says changes, when the day does, and at each start of the app, which may have missed either. A tile that
 * isn't in the shade is followed by nothing.
 */
@Singleton
class ActiveTiles @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val clock: AppClock,
    private val checklist: DayChecklistSource,
    private val modes: ModesRepository,
    private val glance: SyncGlance,
    private val coordinator: GitSyncCoordinator,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    fun start() {
        // The Sync tile's time, kept for the next start, whatever ran the sync.
        scope.launch { coordinator.lastSync.filterNotNull().collect(preferences::setLastSync) }
        ShadeTile.entries.filter { it.active }.forEach { tile ->
            scope.launch {
                whileInShade(tile, words(tile))
                    .catch { e -> Log.w(TAG, "The ${tile.key} tile is no longer followed: ${e.javaClass.simpleName}") }
                    .collect { TileService.requestListeningState(context, tile.component(context)) }
            }
        }
    }

    /** What [tile] says, as it changes. The day alone changes it too: yesterday's hour becomes a date. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun words(tile: ShadeTile): Flow<Any> = when (tile) {
        ShadeTile.TODAY -> clock.today.flatMapLatest { day -> checklist.of(day).map { Triple(it.habitsLeft, it.tasksLeft, it.any) } }
        ShadeTile.SYNC -> combine(clock.today, glance.now()) { day, now -> day to now }
        ShadeTile.SHARE_SAFE -> modes.visibility.map { it.screenShareSafe }
        else -> emptyFlow()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun whileInShade(tile: ShadeTile, words: Flow<Any>): Flow<Any> =
        preferences.tilesInShade.map { tile.key in it }.distinctUntilChanged()
            .flatMapLatest { inShade -> if (inShade) words.distinctUntilChanged() else emptyFlow() }

    private companion object {
        const val TAG = "ActiveTiles"
    }
}
