package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeWidgets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings

/**
 * One-tap mood check-in. Five emoji buttons (the device's mood emoji set) log a mood entry for right now via [MoodLogCallback] —
 * no need to open the app. The header shows today's summary and deep-links into the Mood screen. v14 (MM4): after a face, the
 * widget asks that check-in's energy (Low / Medium / High, [MoodEnergyCallback]; Skip, [MoodEnergySkipCallback]) for
 * ten minutes, then shows the faces again.
 */
class MoodWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Hidden in the current mode (13.6, WM2): the mode's emblem, no data.
        val hold = WidgetLiveData.modeHold(context, ModeWidgets.MOOD)
        if (hold != null) provideContent { GlanceTheme { WidgetModePlaceholder(context, hold) } }
        val initial = WidgetLiveData.moodToday(context)
        val changes = WidgetLiveData.moodChanges(context)
        provideContent {
            // v14 (MM4): Glance keeps a session alive a while after each update and never runs provideGlance
            // again inside it: a face, an energy or a Skip made meanwhile is read here, so the question never lingers.
            val mood by changes.collectAsState(initial)
            GlanceTheme { Content(context, mood) }
        }
    }

    @Composable
    private fun Content(context: Context, mood: WidgetLiveData.WidgetMood) {
        val asking = mood.askingScore
        val openMood = actionStartActivity(WidgetNav.openIntent(context, WidgetNav.SCREEN_MOOD))
        WidgetSurface {
            Column(modifier = GlanceModifier.fillMaxSize()) {
                if (asking != null) {
                    WidgetHeader(
                        emoji = "🫧",
                        title = "How's your energy?",
                        subtitle = if (mood.hidden) "Saved" else "${mood.faces.getOrElse(asking - 1) { "" }} ${mood.words.of(asking)}  ·  saved",
                        onTitleClick = openMood,
                        trailingEmoji = "✕",
                        onTrailingClick = actionRunCallback<MoodEnergySkipCallback>(),
                        trailingDescription = "Skip"
                    )
                } else {
                    WidgetHeader(
                        emoji = "🫧",
                        title = "How are you?",
                        subtitle = when {
                            mood.hidden -> "Screen-share safe is on"
                            mood.entryCount > 0 -> "${mood.entryCount} today  ·  ${mood.emoji}"
                            else -> "Tap to check in"
                        },
                        onTitleClick = openMood
                    )
                }
                Spacer(GlanceModifier.height(14.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (asking != null) {
                        val energies = MoodEnergy.entries
                        energies.forEachIndexed { index, energy ->
                            EnergyButton(energy, GlanceModifier.defaultWeight().fillMaxHeight())
                            if (index != energies.lastIndex) Spacer(GlanceModifier.width(8.dp))
                        }
                    } else {
                        // The device's mood emoji set, score 1 to 5.
                        val faces = mood.faces.mapIndexed { index, face -> (index + 1) to face }
                        faces.forEachIndexed { index, (score, emoji) ->
                            MoodButton(score, emoji, GlanceModifier.defaultWeight().fillMaxHeight())
                            if (index != faces.lastIndex) Spacer(GlanceModifier.width(8.dp))
                        }
                    }
                }
            }
        }
    }

    /** One of the energy question's three answers (v14, MM4). */
    @Composable
    private fun EnergyButton(energy: MoodEnergy, modifier: GlanceModifier) {
        Box(
            modifier = modifier
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(18.dp)
                .padding(vertical = 14.dp)
                .clickable(actionRunCallback<MoodEnergyCallback>(actionParametersOf(WidgetKeys.MOOD_ENERGY to energy.key))),
            contentAlignment = Alignment.Center
        ) {
            Text(
                MoodFeelings.label(energy),
                maxLines = 1,
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSecondaryContainer)
            )
        }
    }

    @Composable
    private fun MoodButton(score: Int, emoji: String, modifier: GlanceModifier) {
        Box(
            modifier = modifier
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(18.dp)
                .padding(vertical = 14.dp)
                .clickable(actionRunCallback<MoodLogCallback>(actionParametersOf(WidgetKeys.MOOD_SCORE to score))),
            contentAlignment = Alignment.Center
        ) {
            Text(emoji, style = TextStyle(fontSize = 26.sp))
        }
    }
}

class MoodWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MoodWidget()
}
