package cloud.wafflecommons.pixelbrainreader.ui.work

import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.tiles.ShadeTileService
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav

/** Quick Settings tile: opens the mission log on a new entry (after unlocking: it is work content). */
class MissionLogTileService : ShadeTileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_log_label)
        // 15.0's SD6: the mission log stays the phone's.
        tile.state = if (VaultWriteGate.secondDevice) Tile.STATE_UNAVAILABLE else Tile.STATE_INACTIVE
        tile.subtitle = if (VaultWriteGate.secondDevice) "On your phone" else null
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_log)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (VaultWriteGate.secondDevice) return
        val pending = PendingIntent.getActivity(
            this,
            0,
            WidgetNav.openIntent(this, WidgetNav.SCREEN_LOG),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (isLocked) unlockAndRun { startActivityAndCollapse(pending) } else startActivityAndCollapse(pending)
    }
}
