package cloud.wafflecommons.pixelbrainreader.wear.complication

import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountDownTimeReference
import androidx.wear.watchface.complications.data.CountUpTimeReference
import androidx.wear.watchface.complications.data.GoalProgressComplicationData
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodActivity
import java.util.concurrent.TimeUnit

/** How a complication looks besides its text: its monochrome [icon] and its [tap], each when it has one. */
class ComplicationLook(val icon: MonochromaticImage?, val tap: PendingIntent?) {

    companion object {
        /**
         * Each complication's look: a check for the tasks, a flame for the habits, a moon for the sleep
         * (the watch face draws them under the value). The mood's tap opens the Mood screen on its
         * face page; the session's (14.1) the app's Session page; the others (14.1, WO5) its Today page.
         */
        fun of(context: Context, complication: WatchComplication, withTap: Boolean = true): ComplicationLook = when (complication) {
            WatchComplication.MOOD -> ComplicationLook(icon = null, tap = if (withTap) MoodActivity.facesIntent(context) else null)
            WatchComplication.TASKS -> ComplicationLook(icon(context, R.drawable.ic_complication_tasks), tap = today(context, withTap))
            WatchComplication.HABITS -> ComplicationLook(icon(context, R.drawable.ic_complication_habits), tap = today(context, withTap))
            WatchComplication.VITALS -> ComplicationLook(icon(context, R.drawable.ic_complication_vitals), tap = today(context, withTap))
            WatchComplication.MEETING -> ComplicationLook(icon = null, tap = today(context, withTap))
            WatchComplication.SESSION -> ComplicationLook(
                icon(context, R.drawable.ic_complication_session),
                tap = if (withTap) MainActivity.sessionIntent(context) else null
            )
        }

        private fun today(context: Context, withTap: Boolean): PendingIntent? = if (withTap) MainActivity.todayIntent(context) else null

        private fun icon(context: Context, resource: Int): MonochromaticImage =
            MonochromaticImage.Builder(Icon.createWithResource(context, resource)).build()
    }
}

/**
 * The complication data a watch face asked for (v14, WO4), from what a complication shows: a short
 * text (the app's face), a long text (a wide slot), a ranged value, and a goal for the sleep. A type
 * a complication can't fill, or nothing to show, is NoData.
 */
object ComplicationRender {

    /** The timeline for [type]: what each stretch shows, laid out by [Timelines.layout]. */
    fun timeline(stretches: List<Stretch>, type: ComplicationType, look: ComplicationLook): ComplicationDataTimeline {
        val layout = Timelines.layout(stretches)
        val default = layout.default?.let { data(it, type, look) } ?: return ComplicationDataTimeline(NoDataComplicationData(), emptyList())
        val entries = layout.entries.map { slot ->
            TimelineEntry(TimeInterval(slot.start, slot.end), slot.shown?.let { data(it, type, look) } ?: NoDataComplicationData())
        }
        return ComplicationDataTimeline(default, entries)
    }

    /** [shown] as [type]; null when [type] isn't one it can fill (a ring without a value). */
    fun data(shown: Shown, type: ComplicationType, look: ComplicationLook): ComplicationData? {
        val description = plain(shown.description)
        val title = shown.title?.let(::plain)
        val text = shown.timer?.let(::timerText) ?: plain(shown.text)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, description)
                .setTitle(title)
                .setMonochromaticImage(look.icon)
                .setTapAction(look.tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(plain(shown.longText), description)
                .setMonochromaticImage(look.icon)
                .setTapAction(look.tap)
                .build()
            ComplicationType.RANGED_VALUE -> shown.progress?.let { progress ->
                RangedValueComplicationData.Builder(progress.value.coerceIn(0, progress.max).toFloat(), 0f, progress.max.toFloat(), description)
                    .setText(text)
                    .setTitle(title)
                    .setMonochromaticImage(look.icon)
                    .setTapAction(look.tap)
                    .build()
            }
            ComplicationType.GOAL_PROGRESS -> shown.progress?.let { progress ->
                GoalProgressComplicationData.Builder(progress.value.coerceAtLeast(0).toFloat(), progress.max.toFloat(), description)
                    .setText(text)
                    .setTitle(title)
                    .setMonochromaticImage(look.icon)
                    .setTapAction(look.tap)
                    .build()
            }
            else -> null
        }
    }

    private fun plain(text: String): ComplicationText = PlainComplicationText.Builder(text).build()

    /**
     * A time the face moves on by itself (14.1, WO3c), in a stopwatch's style down to the minute,
     * "0:42", "1:05", rounded up; never "Now" in the first minute.
     */
    private fun timerText(timer: Timer): ComplicationText {
        val builder = if (timer.countDown) {
            TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.STOPWATCH, CountDownTimeReference(timer.reference))
        } else {
            TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.STOPWATCH, CountUpTimeReference(timer.reference))
        }
        return builder.setMinimumTimeUnit(TimeUnit.MINUTES).setDisplayAsNow(false).build()
    }
}
