package cloud.wafflecommons.pixelbrainreader.wear.complication

import android.util.Log
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import cloud.wafflecommons.pixelbrainreader.wear.WearApp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

/**
 * One of the watch's complications as a data source (v14, WO4; RFC-010 §3): the system asks it when
 * a face shows it, and again when the phone's state changes what it shows ([ComplicationUpdates]).
 * It answers from the last state the phone sent, kept in the watch's own file, so the phone needn't be
 * near, with a timeline that moves on by itself at the watch's midnight and at a meeting's start.
 */
abstract class WatchComplicationService : SuspendingTimelineComplicationDataSourceService() {

    protected abstract val complication: WatchComplication

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline {
        val graph = (application as WearApp).graph
        // The face asks often: what the outbox holds goes, even after the app's process ended.
        graph.scope.launch { graph.link.onGlanceRequest() }
        val state = try {
            graph.states.current()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The last state couldn't be read: ${e.javaClass.simpleName}")
            null
        }
        val stretches = complication.timeline(state, Instant.now(), ZoneId.systemDefault())
        return ComplicationRender.timeline(stretches, request.complicationType, ComplicationLook.of(this, complication))
    }

    /** The picker's sample: a made-up day, never the owner's data. */
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        complication.preview()?.let { ComplicationRender.data(it, type, ComplicationLook.of(this, complication, withTap = false)) }

    private companion object {
        const val TAG = "WatchComplication"
    }
}

/** Today's last check-in, its face and time; a tap opens the Mood screen (WO4). */
class MoodComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.MOOD
}

/** Today's tasks, done of all (WO4). */
class TasksComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.TASKS
}

/** Today's habits, done of all (WO4). */
class HabitsComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.HABITS
}

/** Last night's sleep, toward 8 hours (WO4). */
class VitalsComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.VITALS
}

/** The next meeting, in Work mode only (WO4). */
class MeetingComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.MEETING
}

/** The running session's timer, else a Start shortcut (14.1, WO3c; Q51, Q80): for faces other than Orbit. */
class SessionComplicationService : WatchComplicationService() {
    override val complication = WatchComplication.SESSION
}
