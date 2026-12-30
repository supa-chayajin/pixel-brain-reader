package cloud.wafflecommons.pixelbrainreader.ui.modes

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.ui.tiles.ShadeTileService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings tile: tap to cycle Work → Personal → Off (under the user's names); long-press opens
 * the modes settings. The tile wears the icon chosen for each mode in Modes settings (13.6, E2), in
 * its button since 15.1 ([ModeTileButtons]).
 */
@AndroidEntryPoint
class ModeTileService : ShadeTileService() {

    @Inject lateinit var modesRepository: ModesRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { render(modesRepository.currentVisibility()) }
    }

    override fun onClick() {
        super.onClick()
        if (VaultWriteGate.readOnly) return // the modes live in the vault: a read-only device can't switch them
        scope.launch {
            val next = when (modesRepository.currentVisibility().mode) {
                ContextMode.WORK -> ContextMode.PERSONAL
                ContextMode.PERSONAL -> ContextMode.OFF
                ContextMode.OFF -> ContextMode.WORK
            }
            modesRepository.setManualMode(next)
            render(modesRepository.currentVisibility())
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render(visibility: Visibility) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_mode_label)
        tile.subtitle = visibility.label() + if (visibility.screenShareSafe) " · Safe" else ""
        tile.state = when {
            // Its button does nothing there: greyed out, as the other tiles that act.
            VaultWriteGate.readOnly -> Tile.STATE_UNAVAILABLE
            visibility.mode == ContextMode.WORK -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.icon = Icon.createWithResource(this, ModeTileButtons.of(visibility))
        tile.updateTile()
    }
}
