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

    /** When the look changes by itself after [glance]'s moment: an event's start, a session's end. */
    private fun changesAfter(glance: TileGlance): List<Instant> = when (this) {
        MOOD -> emptyList()
        TODAY -> TodayTileLook.changesAfter(glance)
        SESSION -> SessionTileLook.changesAfter(glance)
        WORK -> WorkTileLook.changesAfter(glance)
        VITALS -> VitalsTileLook.changesAfter(glance)
    }

    /** The day this tile draws at once from [glance]: now, then each change of its look before midnight. */
    fun moments(glance: TileGlance): TileMoments {
        val midnight = glance.now.atZone(glance.zone).toLocalDate().plusDays(1).atStartOfDay(glance.zone).toInstant()
        val changes = (changesAfter(glance) + listOfNotNull(glance.awayChange()))
            .filter { it.isAfter(glance.now) && it.isBefore(midnight) }
            .distinct()
            .sorted()
        return TileMoments(
            starts = listOf(glance.now) + changes.take(TileMoments.MAX - 1),
            until = changes.getOrNull(TileMoments.MAX - 1) ?: midnight
        )
    }

    /**
     * The looks the tile moves to later that day, from the phone's state alone: a tap waiting or the phone's
     * reach changes the look at once, and their line a minute on would ask every tile at each tap.
     */
    internal fun later(glance: TileGlance): List<Pair<Instant, Any>> {
        val told = glance.copy(pending = emptyList(), settled = emptyList(), reachable = true)
        return moments(told).starts.drop(1).map { it to look(told.at(it)) }
    }
}

/**
 * A tile's timeline: a look from each of [starts], the last one until [until], when the tile is asked again:
 * midnight (a day's counts are no longer today's after it), or the first change that didn't fit.
 */
data class TileMoments(val starts: List<Instant>, val until: Instant) {
    companion object {
        /** A timeline's entries at most: the first and the changes after it. */
        const val MAX = 12
    }
}

/**
 * Asks the system to draw a tile again only when what it shows changed (14.1, WO3b; as
 * `ComplicationUpdates` does): a new state, a tap queued or answered, the phone's reach. Both are compared
 * from one moment, so time alone never counts as a change (the timelines carry that), and so are the looks a
 * tile already holds for later that day: an event added after the next one is only in those (15.0).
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
        /** The tiles whose look differs between [before] and [after], at [now] or later that day. */
        fun changed(before: Inputs, after: Inputs, now: Instant, zone: ZoneId): List<WatchTile> {
            val a = TileGlance(before.state, before.pending, before.reachable, now, zone, before.settled)
            val b = TileGlance(after.state, after.pending, after.reachable, now, zone, after.settled)
            return WatchTile.entries.filter { it.look(a) != it.look(b) || it.later(a) != it.later(b) }
        }
    }
}
