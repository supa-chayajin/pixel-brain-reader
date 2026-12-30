package cloud.wafflecommons.pixelbrainreader.ui.focus

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusRepository
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusSession
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.ui.tiles.ShadeTile
import cloud.wafflecommons.pixelbrainreader.ui.tiles.ShadeTileService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings tile (D9): starts a 50-minute focus session, or stops the running one. Shown as
 * unavailable on a read-only device (a session logs and earns XP).
 */
@AndroidEntryPoint
class FocusTileService : ShadeTileService() {

    @Inject lateinit var repository: FocusRepository
    @Inject lateinit var modes: ModesRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { render(repository.current(), hiddenIn()) }
    }

    override fun onClick() {
        super.onClick()
        if (VaultWriteGate.readOnly) return
        scope.launch {
            when {
                repository.current() != null -> repository.stop()
                // A mode that hides Focus (13.7, OH) starts none here; a running session still stops.
                hiddenIn() != null -> Unit
                else -> repository.start(FocusSession.DEFAULT_MINUTES)
            }
            render(repository.current(), hiddenIn())
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * The mode's name when it hides Focus (13.7, OH), read from disk: a process the tile started
     * holds the modes' defaults. Null when it shows Focus, or when the mode can't be read.
     */
    private suspend fun hiddenIn(): String? = try {
        modes.currentVisibility().takeIf { ModeBlocks.FOCUS in it.hiddenBlocks }?.label()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun render(session: FocusSession?, hiddenIn: String?) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_focus_label)
        when {
            VaultWriteGate.readOnly -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.subtitle = null
            }
            session != null && !session.isOver(System.currentTimeMillis()) -> {
                val left = ((session.endMillis - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1)
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "$left min left"
            }
            hiddenIn != null -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.subtitle = "Not in $hiddenIn"
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "${FocusSession.DEFAULT_MINUTES} min"
            }
        }
        tile.icon = Icon.createWithResource(this, ShadeTile.FOCUS.shown(on = tile.state == Tile.STATE_ACTIVE))
        tile.updateTile()
    }
}
