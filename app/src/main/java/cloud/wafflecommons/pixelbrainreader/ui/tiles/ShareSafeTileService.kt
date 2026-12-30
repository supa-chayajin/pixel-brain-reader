package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The Screen-share safe tile (15.1's QT): on or off, this device's own setting. The locked phone turns it on
 * at a tap, and asks for the unlock before it turns it off: that shows again what it hid.
 */
@AndroidEntryPoint
class ShareSafeTileService : LookTileService() {

    @Inject lateinit var modes: ModesRepository

    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override val tile = ShadeTile.SHARE_SAFE

    override fun looks(): Flow<TileLook> = modes.visibility.map { look(modes.currentVisibility().screenShareSafe) }

    private fun look(on: Boolean) = TileLook(name, if (on) "On" else "Off", if (on) TileLook.State.ON else TileLook.State.OFF)

    override fun onClick() {
        super.onClick()
        scope.launch {
            if (modes.currentVisibility().screenShareSafe) unlocked { turn(on = false) } else turn(on = true)
        }
    }

    private fun turn(on: Boolean) {
        show(look(on))
        // The app's scope: the tile may be gone before it is written.
        appScope.launch { modes.setScreenShareSafe(on) }
    }
}
