package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeWidgets
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodPalette
import cloud.wafflecommons.pixelbrainreader.ui.mood.WidgetCheckInActivity

/**
 * The mood check-in in one row (15.0, the owner's look of 2026-12-26): a pill with the device's five
 * faces, each on a Material shape of its own in the Mood tab's colours, warm when low, green when
 * high. A tap saves that face at once and opens the app's own check-in sheet over the home screen
 * ([WidgetCheckInActivity]). It shows nothing else, no count and no past check-in, so there is nothing
 * to hide under screen-share safe. On a device that leaves the mood to the phone, the faces only show.
 */
class MoodWidget : GlanceAppWidget() {

    /** Drawn for the very size the launcher gives, so the shapes fill the row ([MoodWidgetLayout]). */
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Hidden in the current mode (13.6, WM2): the mode's emblem, no data.
        val hold = WidgetLiveData.modeHold(context, ModeWidgets.MOOD)
        if (hold != null) provideContent { GlanceTheme { Hidden(context, hold) } }
        val initial = WidgetLiveData.moodFaces(context)
        val changes = WidgetLiveData.moodFaceChanges(context)
        provideContent {
            // Glance keeps a session alive a while after each update and never runs provideGlance again
            // inside it: a new set of faces or new words chosen meanwhile is read here.
            val mood by changes.collectAsState(initial)
            GlanceTheme { Faces(context, mood) }
        }
    }

    @Composable
    private fun Faces(context: Context, mood: WidgetLiveData.WidgetMood) {
        val room = LocalSize.current
        val layout = MoodWidgetLayout.of(room.width, room.height, mood.faces.size)
        Pill(layout.pill) {
            mood.faces.forEachIndexed { index, face ->
                val score = index + 1
                Face(context, score, face, mood.words.of(score), layout, GlanceModifier.defaultWeight().fillMaxHeight())
            }
        }
    }

    /** One face on its shape. The whole cell is the tap: there is no gap between two faces to miss. */
    @Composable
    private fun Face(context: Context, score: Int, face: String, word: String, layout: MoodWidgetLayout, modifier: GlanceModifier) {
        val light = MoodPalette.of(score, dark = false)
        val dark = MoodPalette.of(score, dark = true)
        var cell = modifier
            .cornerRadius(layout.pill / 2)
            .semantics { contentDescription = "Check in: $word, $score out of 5" }
        if (!VaultWriteGate.readOnly) cell = cell.clickable(actionStartActivity(WidgetCheckInActivity.intent(context, score)))
        Box(modifier = cell, contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(shapeOf(score)),
                contentDescription = null,
                modifier = GlanceModifier.size(layout.shape),
                colorFilter = ColorFilter.tint(ColorProvider(day = light.container, night = dark.container))
            )
            Text(
                face,
                modifier = GlanceModifier.padding(bottom = layout.lift),
                maxLines = 1,
                style = TextStyle(
                    fontSize = context.fixedSize(layout.face),
                    color = ColorProvider(day = light.content, night = dark.content)
                )
            )
        }
    }

    /** [WidgetModePlaceholder] in the pill: the mode's emblem beside its name, for a widget one row high. */
    @Composable
    private fun Hidden(context: Context, hold: WidgetLiveData.ModeHold) {
        val room = LocalSize.current
        Pill(MoodWidgetLayout.of(room.width, room.height, SHAPES.size).pill, onClick = actionStartActivity(WidgetNav.appIntent(context))) {
            WidgetModeEmblem(hold, badge = 40.dp, emblem = 22.dp)
            Spacer(GlanceModifier.width(12.dp))
            WidgetModeName(hold)
        }
    }

    /** The widget's surface: a pill [height] high across the width, in the middle of the room it has. */
    @Composable
    private fun Pill(height: Dp, onClick: Action? = null, content: @Composable RowScope.() -> Unit) {
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            var pill = GlanceModifier
                .fillMaxWidth()
                .height(height)
                .background(GlanceTheme.colors.surface)
                .cornerRadius(height / 2)
                .padding(horizontal = MoodWidgetLayout.EDGE)
            if (onClick != null) pill = pill.clickable(onClick)
            Row(
                modifier = pill,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }

    private companion object {
        /** The shape behind each score's face, 1 to 5: Material's, exported as drawables. */
        val SHAPES = listOf(
            R.drawable.widget_mood_shape_1,
            R.drawable.widget_mood_shape_2,
            R.drawable.widget_mood_shape_3,
            R.drawable.widget_mood_shape_4,
            R.drawable.widget_mood_shape_5
        )

        fun shapeOf(score: Int): Int = SHAPES[(score - 1).coerceIn(0, SHAPES.lastIndex)]

        /** [size] as a text size whatever the system's font size: a face is a picture and stays inside its shape. */
        fun Context.fixedSize(size: Dp): TextUnit {
            val metrics = resources.displayMetrics
            return TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, size.value * metrics.density, metrics).sp
        }
    }
}

class MoodWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MoodWidget()
}
