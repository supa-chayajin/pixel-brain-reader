package cloud.wafflecommons.pixelbrainreader.wear

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.wear.tiles.TileService
import cloud.wafflecommons.pixelbrainreader.wear.bridge.OutboxStore
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PhoneLink
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PlayPhoneTransport
import cloud.wafflecommons.pixelbrainreader.wear.bridge.StateStore
import cloud.wafflecommons.pixelbrainreader.wear.complication.ComplicationUpdates
import cloud.wafflecommons.pixelbrainreader.wear.tile.MoodTileService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** The watch app's process (v14, WO3): it holds the [graph] its activities, tile, complications and listener share. */
class WearApp : Application() {
    val graph: WearGraph by lazy { WearGraph(this) }
}

/**
 * What the watch's parts share (v14, WO3): a plain holder, since the watch has no Hilt (settled
 * decision #9). The outbox and the last state live in the watch's own files, never in a cloud store (Q25).
 */
class WearGraph(private val app: Application) {

    /** Work that outlives a screen (a check-in queued as the screen closes, the outbox's retry): logged, never fatal. */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Bridge work failed: ${e.javaClass.simpleName}") }
    )

    private val dir = File(app.filesDir, "bridge")

    val states = StateStore(File(dir, "state.json"))

    /** The complications (WO4): asked again only when a new state changed what they show. */
    val complications = ComplicationUpdates(app)

    val link = PhoneLink(
        transport = PlayPhoneTransport(app),
        outbox = OutboxStore(File(dir, "outbox.json")),
        states = states,
        versionCode = versionCode(),
        clock = System::currentTimeMillis,
        elapsed = SystemClock::elapsedRealtime,
        scope = scope,
        onStateChanged = { change ->
            TileService.getUpdater(app).requestUpdate(MoodTileService::class.java)
            complications.onStateChanged(change.before, change.after)
        }
    )

    /** The watch's clock or zone changed (WO4): the tile and every complication count the day afresh. */
    fun onClockChanged() {
        TileService.getUpdater(app).requestUpdate(MoodTileService::class.java)
        complications.requestAll()
    }

    private fun versionCode(): Long = try {
        app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
    } catch (e: Exception) {
        0L
    }

    private companion object {
        const val TAG = "WearGraph"
    }
}
