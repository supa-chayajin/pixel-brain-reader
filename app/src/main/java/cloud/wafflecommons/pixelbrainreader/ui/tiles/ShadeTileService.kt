package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * What every tile of the app does (15.1's QT): it notes that it is in the shade, or left it, which
 * Settings › Quick Settings tiles shows and [ActiveTiles] follows. Android has no way to ask.
 */
abstract class ShadeTileService : TileService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts {
        fun preferences(): UserPreferencesRepository

        @ApplicationScope
        fun appScope(): CoroutineScope
    }

    override fun onTileAdded() {
        super.onTileAdded()
        note(inShade = true)
    }

    override fun onTileRemoved() {
        super.onTileRemoved()
        note(inShade = false)
    }

    /** The shade shows it: it was added, before 15.1 perhaps. */
    override fun onStartListening() {
        super.onStartListening()
        note(inShade = true)
    }

    protected val parts: Parts by lazy { EntryPointAccessors.fromApplication(applicationContext, Parts::class.java) }

    private fun note(inShade: Boolean) {
        val tile = ShadeTile.of(javaClass.name) ?: return
        parts.appScope().launch { parts.preferences().setTileInShade(tile.key, inShade) }
    }
}

/** What a tile shows: two short lines, and whether it is lit. A null [line] leaves the name alone. */
data class TileLook(val title: String, val line: String? = null, val state: State = State.OFF) {
    enum class State { ON, OFF, UNAVAILABLE }
}

/**
 * A tile that follows its [looks] while the shade is open (15.1's QT). When the shade closes, a tile that
 * isn't active goes back to its name: what it says is never old when the shade opens again, and no title
 * nor mood waits there for a locked phone.
 *
 * Android connects to three of the shade's tiles at a time, every app's together, and gives each its turn
 * by ending the service of another while the shade is still open. That one keeps its words, or it would
 * blink; they go too, a few seconds later, unless its turn comes back first.
 */
abstract class LookTileService : ShadeTileService() {

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var following: Job? = null
    private var ending = false

    protected abstract val tile: ShadeTile

    /** The tile's looks, the first one at once, as they change. Collected on the main thread. */
    protected abstract fun looks(): Flow<TileLook>

    protected val name: String get() = getString(tile.label)

    /** Not on this device: the shade greys it out, and a tap does nothing. */
    protected val elsewhere: Boolean get() = tile.phoneOnly && VaultWriteGate.readOnly

    override fun onStartListening() {
        super.onStartListening()
        resting.remove(tile)?.cancel()
        following?.cancel()
        if (elsewhere) {
            show(TileLook(name, "On your phone", TileLook.State.UNAVAILABLE))
            return
        }
        following = scope.launch {
            looks()
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "The ${tile.key} tile couldn't be read: ${e.javaClass.simpleName}")
                    emit(TileLook(name))
                }
                .collect(::show)
        }
    }

    override fun onStopListening() {
        following?.cancel()
        if (!tile.active && !elsewhere) if (ending) restSoon() else show(TileLook(name))
        super.onStopListening()
    }

    /** The framework stops a tile it still listens to from here: its turn is over, the shade isn't closed. */
    override fun onDestroy() {
        ending = true
        super.onDestroy()
        scope.cancel()
    }

    private fun restSoon() {
        val bare = TileLook(name)
        resting[tile] = parts.appScope().launch(Dispatchers.Main) {
            delay(TURN_MS)
            resting.remove(tile)
            show(bare)
        }
    }

    protected fun show(look: TileLook) {
        val shown = qsTile ?: return
        shown.label = look.title
        shown.subtitle = look.line
        shown.icon = Icon.createWithResource(this, tile.shown(on = look.state == TileLook.State.ON))
        shown.state = when (look.state) {
            TileLook.State.ON -> Tile.STATE_ACTIVE
            TileLook.State.OFF -> Tile.STATE_INACTIVE
            TileLook.State.UNAVAILABLE -> Tile.STATE_UNAVAILABLE
        }
        shown.updateTile()
    }

    /** Runs [action] now, or once the locked phone is unlocked. */
    protected fun unlocked(action: () -> Unit) {
        if (isLocked) unlockAndRun(action) else action()
    }

    /** Closes the shade and opens [intent]: a panel over what is on screen, or a page of the app. */
    protected fun open(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(
            PendingIntent.getActivity(this, tile.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
    }

    private companion object {
        const val TAG = "ShadeTile"

        /** A turn lasts about 5 s; the system may freeze an app no tile is connected to after 10. */
        const val TURN_MS = 7_000L

        /** The tiles whose words wait to go, by the instance that wrote them. On the main thread only. */
        val resting = mutableMapOf<ShadeTile, Job>()
    }
}
