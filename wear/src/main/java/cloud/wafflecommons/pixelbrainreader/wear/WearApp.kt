package cloud.wafflecommons.pixelbrainreader.wear

import android.app.Application
import android.os.SystemClock
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.wear.bridge.OutboxState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.OutboxStore
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PhoneLink
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PlayPhoneTransport
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PrefsGrantMemory
import cloud.wafflecommons.pixelbrainreader.wear.bridge.StateStore
import cloud.wafflecommons.pixelbrainreader.wear.complication.ComplicationUpdates
import cloud.wafflecommons.pixelbrainreader.wear.notify.NoticePoster
import cloud.wafflecommons.pixelbrainreader.wear.session.SessionOngoing
import cloud.wafflecommons.pixelbrainreader.wear.tile.TapLedger
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileUpdates
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.File

/** The watch app's process (v14, WO3): it holds the [graph] its activities, tile, complications and listener share. */
class WearApp : Application() {
    val graph: WearGraph by lazy { WearGraph(this) }

    override fun onCreate() {
        super.onCreate()
        // A reboot clears the notifications: the running session (14.1, WO3c) and the phone's prompts
        // (WO7) come back as the process starts.
        graph.scope.launch { graph.sessions.refresh() }
        graph.scope.launch { graph.notices.refresh() }
    }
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

    /** One outbox for the link and the running session's notification, which reads what waits in it. */
    private val outbox = OutboxStore(File(dir, "outbox.json"))

    /** The complications (WO4): asked again only when a new state changed what they show. */
    val complications = ComplicationUpdates(app)

    /** The running session's notification (14.1, WO3c): follows each new state, a clock change and a tap. */
    val sessions = SessionOngoing(app, states, outbox)

    /** The watch's own notifications (14.1, WO7): the phone's prompts, at each new state, a clock change and a tap. */
    val notices = NoticePoster(app, states, outbox)

    /** The tiles (14.1, WO3b): asked again only when what one shows changed. */
    val tiles = TileUpdates(app)

    /** The last tap each tile acted on: a tap the system names again acts once. */
    val tapLedger = TapLedger(app)

    val link = PhoneLink(
        transport = PlayPhoneTransport(app),
        outbox = outbox,
        states = states,
        versionCode = versionCode(),
        clock = System::currentTimeMillis,
        elapsed = SystemClock::elapsedRealtime,
        scope = scope,
        notificationsAllowed = { NoticePoster.notificationsAllowed(app) },
        grantMemory = PrefsGrantMemory(app),
        onStateChanged = { change ->
            complications.onStateChanged(change.before, change.after)
            scope.launch { sessions.refresh() }
            scope.launch { notices.refresh() }
            tilesMayChange()
        }
    )

    init {
        // What waits and the phone's reach change what the tiles show (the phone-away line, the marks).
        scope.launch { merge(outbox.changes.filterNotNull().map { }, link.reachable.map { }).collect { tilesMayChange() } }
    }

    /** What the tiles draw from, as it stands: the state, what waits, the phone's reach. */
    suspend fun tileInputs(): TileUpdates.Inputs {
        val box = outbox.read()
        return TileUpdates.Inputs(states.current(), box.pending, link.reachable.value, box.settled)
    }

    /** What waits in the outbox, read once and then at each change (14.1, WO5: the app's pages mark it). */
    /** The outbox, then each change: what waits and the answers kept (14.1 review: the pages' last line too). */
    fun outboxStates(): Flow<OutboxState> = flow {
        emit(outbox.read())
        emitAll(outbox.changes.filterNotNull())
    }.distinctUntilChanged()

    /** The outbox as it is now. */
    suspend fun outboxNow(): OutboxState = outbox.read()

    private fun tilesMayChange() {
        scope.launch { tiles.refresh(::tileInputs) }
    }

    /**
     * The watch's clock or zone changed (WO4): the tile and every complication count the day afresh,
     * and the running session's timers are converted to the watch's uptime again (14.1, WO3c).
     */
    fun onClockChanged() {
        tiles.requestAll()
        complications.requestAll()
        scope.launch { sessions.refresh() }
        scope.launch { notices.refresh() }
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
