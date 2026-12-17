package cloud.wafflecommons.pixelbrainreader.wear.complication

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import java.time.Instant
import java.time.ZoneId

/**
 * Asks the system for fresh complication data (v14, WO4): after a new state, only for the
 * complications whose content it changed ([WatchComplication.changed]); after the watch's clock or
 * zone moved, for all of them, since their timelines count the day by the watch's midnight. A request
 * is best effort, and only its start can be caught here: on the watches this app installs on (API 36
 * and later) the library hands it to the Wear SDK in a coroutine scope of its own, so a failure after
 * that is out of this class's reach. One that fails to start is logged.
 */
class ComplicationUpdates(private val context: Context) {

    fun onStateChanged(before: WatchState?, after: WatchState?) {
        WatchComplication.changed(before, after, Instant.now(), ZoneId.systemDefault()).forEach(::request)
    }

    fun requestAll() {
        WatchComplication.entries.forEach(::request)
    }

    private fun request(complication: WatchComplication) {
        try {
            ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, serviceOf(complication))).requestUpdateAll()
        } catch (e: RuntimeException) {
            Log.w(TAG, "An update of the ${complication.name.lowercase()} complication wasn't asked: ${e.javaClass.simpleName}")
        }
    }

    private fun serviceOf(complication: WatchComplication): Class<out WatchComplicationService> = when (complication) {
        WatchComplication.MOOD -> MoodComplicationService::class.java
        WatchComplication.TASKS -> TasksComplicationService::class.java
        WatchComplication.HABITS -> HabitsComplicationService::class.java
        WatchComplication.VITALS -> VitalsComplicationService::class.java
        WatchComplication.MEETING -> MeetingComplicationService::class.java
        WatchComplication.SESSION -> SessionComplicationService::class.java
    }

    private companion object {
        const val TAG = "ComplicationUpdates"
    }
}
