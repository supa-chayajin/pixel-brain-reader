package cloud.wafflecommons.pixelbrainreader.wear.tile

import android.content.Context
import androidx.wear.tiles.TileService
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Settled
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/** The watch's tiles, each with its service and what it draws (14.1, WO3b). */
enum class WatchTile(val service: Class<out TileService>) {
    MOOD(MoodTileService::class.java),
    TODAY(TodayTileService::class.java),
    SESSION(SessionTileService::class.java),
    WORK(WorkTileService::class.java),
    VITALS(VitalsTileService::class.java);

    /** What the tile shows from [glance] (its looks are data, so two can be compared). */
    fun look(glance: TileGlance): Any = when (this) {
        MOOD -> MoodTileLook.of(glance)
        TODAY -> TodayTileLook.of(glance)
        SESSION -> SessionTileLook.of(glance)
        WORK -> WorkTileLook.of(glance)
        VITALS -> VitalsTileLook.of(glance)
    }
}

/**
 * Asks the system to draw a tile again only when what it shows changed (14.1, WO3b; as
 * `ComplicationUpdates` does): a new state, a tap queued or answered, the phone's reach. Each look is
 * compared at one moment, so time alone never counts as a change (the timelines carry that).
 */
class TileUpdates(private val context: Context) {

    /** What the tiles draw from. */
    data class Inputs(val state: WatchState?, val pending: List<WatchAction>, val reachable: Boolean?, val settled: List<Settled> = emptyList())

    private val lock = Mutex()
    private var last: Inputs? = null

    /** Reads the [inputs] now, then asks the tiles whose look they changed; every tile the first time in a process. */
    suspend fun refresh(inputs: suspend () -> Inputs) {
        val changed = lock.withLock {
            val after = inputs()
            val before = last
            last = after
            if (before == null) WatchTile.entries else changed(before, after, Instant.now(), ZoneId.systemDefault())
        }
        changed.forEach(::request)
    }

    /** The watch's clock or zone changed: every tile counts its day afresh. */
    fun requestAll() = WatchTile.entries.forEach(::request)

    private fun request(tile: WatchTile) {
        TileService.getUpdater(context).requestUpdate(tile.service)
    }

    companion object {
        /** The tiles whose look differs between [before] and [after] at [now]. */
        fun changed(before: Inputs, after: Inputs, now: Instant, zone: ZoneId): List<WatchTile> {
            val a = TileGlance(before.state, before.pending, before.reachable, now, zone, before.settled)
            val b = TileGlance(after.state, after.pending, after.reachable, now, zone, after.settled)
            return WatchTile.entries.filter { it.look(a) != it.look(b) }
        }
    }
}
