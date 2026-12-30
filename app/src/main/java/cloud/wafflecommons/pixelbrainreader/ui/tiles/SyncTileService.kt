package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.workers.SyncNowWorker
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject

/**
 * The Sync tile (15.1's QT): when the last sync was, and one at a tap, the locked phone's too: it shows
 * nothing of the vault. A sync stays the owner's own gesture (settled decision #6). What waits for them, a
 * conflict or a held commit, is said, and a tap opens its page instead: another sync would stop there again.
 */
@AndroidEntryPoint
class SyncTileService : LookTileService() {

    @Inject lateinit var glance: SyncGlance

    override val tile = ShadeTile.SYNC

    override fun looks(): Flow<TileLook> = glance.now().map(::look)

    private fun look(now: SyncGlance.Now) =
        TileWords.sync(name, now.syncing, now.need, now.last, LocalDateTime.now(), ZoneId.systemDefault())

    override fun onClick() {
        super.onClick()
        if (elsewhere) return
        scope.launch {
            val now = glance.now().first()
            when (now.need) {
                TileWords.SyncNeed.CONFLICT -> unlocked { open(WidgetNav.openIntent(this@SyncTileService, WidgetNav.SCREEN_SYNC_CONFLICT)) }
                TileWords.SyncNeed.HELD -> unlocked { open(WidgetNav.openIntent(this@SyncTileService, WidgetNav.SCREEN_CONFIDENTIALITY)) }
                null -> {
                    SyncNowWorker.start(this@SyncTileService)
                    show(look(now.copy(syncing = true)))
                }
            }
        }
    }
}
