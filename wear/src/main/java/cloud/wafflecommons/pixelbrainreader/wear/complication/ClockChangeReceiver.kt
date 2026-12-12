package cloud.wafflecommons.pixelbrainreader.wear.complication

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.wear.WearApp

/**
 * The watch's clock or zone changed (v14, WO4): the complications' timelines and the Mood tile count
 * the day by the watch's midnight as it was when they were sent, so both are asked again. Not exported:
 * Android delivers its own TIME_SET and TIMEZONE_CHANGED to it all the same (both exempt from the
 * limits on implicit broadcasts), and no other app can reach it.
 */
class ClockChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED && intent.action != Intent.ACTION_TIME_CHANGED) return
        Log.i(TAG, "The watch's clock or zone changed: the complications and the tile are asked again")
        (context.applicationContext as WearApp).graph.onClockChanged()
    }

    private companion object {
        const val TAG = "ClockChange"
    }
}
