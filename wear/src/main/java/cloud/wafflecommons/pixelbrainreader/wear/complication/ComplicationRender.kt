package cloud.wafflecommons.pixelbrainreader.wear.complication

import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.GoalProgressComplicationData
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R

/** How a complication looks besides its text: its monochrome [icon] and its [tap], each when it has one. */
class ComplicationLook(val icon: MonochromaticImage?, val tap: PendingIntent?) {

    companion object {
        /**
         * Each complication's look: a check for the tasks, a flame for the habits, a moon for the sleep
         * (the watch face draws them under the value). The mood's tap opens the Mood screen on its
         * face page; the others have none in 14.0, whose app is the Mood screen alone (Q36).
         */
        fun of(context: Context, complication: WatchComplication, withTap: Boolean = true): ComplicationLook = when (complication) {
            WatchComplication.MOOD -> ComplicationLook(icon = null, tap = if (withTap) MainActivity.checkInIntent(context) else null)
            WatchComplication.TASKS -> ComplicationLook(icon(context, R.drawable.ic_complication_tasks), tap = null)
            WatchComplication.HABITS -> ComplicationLook(icon(context, R.drawable.ic_complication_habits), tap = null)
            WatchComplication.VITALS -> ComplicationLook(icon(context, R.drawable.ic_complication_vitals), tap = null)
            WatchComplication.MEETING -> ComplicationLook(icon = null, tap = null)
        }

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
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(shown.text), description)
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
                    .setText(plain(shown.text))
                    .setTitle(title)
                    .setMonochromaticImage(look.icon)
                    .setTapAction(look.tap)
                    .build()
            }
            ComplicationType.GOAL_PROGRESS -> shown.progress?.let { progress ->
                GoalProgressComplicationData.Builder(progress.value.coerceAtLeast(0).toFloat(), progress.max.toFloat(), description)
                    .setText(plain(shown.text))
                    .setTitle(title)
                    .setMonochromaticImage(look.icon)
                    .setTapAction(look.tap)
                    .build()
            }
            else -> null
        }
    }

    private fun plain(text: String): ComplicationText = PlainComplicationText.Builder(text).build()
}
