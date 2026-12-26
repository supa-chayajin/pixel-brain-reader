@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherData
import cloud.wafflecommons.pixelbrainreader.data.repository.skyEmoji
import cloud.wafflecommons.pixelbrainreader.data.repository.skyWords
import kotlin.math.roundToInt

/** How much of the card's end the sky's shape takes; the words stop there. */
private val SHAPE_SHOWN = 170.dp

/** The shape beside the card's height: always taller, so that its edge never shows above or below it. */
private const val SHAPE_OVER_CARD = 1.35f
private val PICTURE_SIZE = 100.dp

/** The system's emojis are drawn this much larger than the font size asked for. */
private const val EMOJI_EM = 1.17f

/**
 * The day's forecast on Daily (15.0, the owner's look "The sky fills the card"): its high first, then
 * the sky, the system's own picture as on the watch, on a large shape that runs off the card's end.
 */
@Composable
fun PremiumWeatherCard(weather: WeatherData?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 164.dp)) {
            when {
                weather == null || weather.temperature == "--°C" -> {
                    Sky { LoadingIndicator(Modifier.size(56.dp), color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    Words("Loading…", "Fetching fresh weather data")
                }
                // Code -2 (ui.daily.WEATHER_UNAVAILABLE), apart from loading so that the card never spins
                // for good when the location is denied or the network fails.
                weather.code == -2 -> {
                    Sky {
                        Icon(
                            Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                    Words("Weather unavailable", weather.location ?: "Check location permission")
                }
                else -> Forecast(weather)
            }
        }
    }
}

@Composable
private fun BoxScope.Forecast(weather: WeatherData) {
    val sky = skyWords(weather.code) ?: "Unknown"
    val place = weather.location ?: "Unknown place"
    Sky { SkyPicture(weather.code) }
    Column(
        Modifier
            .align(Alignment.CenterStart)
            .padding(start = 28.dp, end = SHAPE_SHOWN, top = 20.dp, bottom = 20.dp)
            .clearAndSetSemantics { contentDescription = "Weather: $sky, high of ${weather.temperature}, $place" }
    ) {
        val high = MaterialTheme.typography.displayLargeEmphasized
        Text(
            text = weather.temperature,
            style = high,
            maxLines = 1,
            // "-12°C", or a larger font: smaller rather than cut.
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = high.fontSize),
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Text(sky, style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Text(
            // A long name goes to the next line at its hyphens, never inside a word.
            place.replace("-", "-\u200B"),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
        )
    }
}

/** What the card says when it has no forecast to show. */
@Composable
private fun BoxScope.Words(title: String, detail: String) {
    Column(
        Modifier
            .align(Alignment.CenterStart)
            .padding(start = 28.dp, end = SHAPE_SHOWN, top = 20.dp, bottom = 20.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        val heading = MaterialTheme.typography.headlineSmallEmphasized
        Text(
            title,
            // Its lines as close once it's smaller.
            style = heading.copy(lineHeight = 1.3.em),
            // At most a line a word: smaller rather than a word cut in two.
            maxLines = title.count { it == ' ' } + 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = heading.fontSize),
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
    }
}

/** [content] on the turning shape, at the card's end; it takes no part in the card's height. */
@Composable
private fun BoxScope.Sky(content: @Composable () -> Unit) {
    ExpressiveHalo(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.matchParentSize().layout { shape, card ->
            val side = (card.maxHeight * SHAPE_OVER_CARD).roundToInt()
            val placed = shape.measure(Constraints.fixed(side, side))
            layout(card.maxWidth, card.maxHeight) {
                placed.placeRelative(card.maxWidth - SHAPE_SHOWN.roundToPx(), (card.maxHeight - side) / 2)
            }
        },
        shape = MaterialShapes.Cookie9Sided
    ) {}
    Box(Modifier.matchParentSize().wrapContentSize(Alignment.CenterEnd)) {
        Box(Modifier.size(SHAPE_SHOWN - 28.dp, PICTURE_SIZE), contentAlignment = Alignment.Center) { content() }
    }
}

/** The sky as the system draws it, floating a little. Decorative: its words are beside it. */
@Composable
private fun SkyPicture(code: Int) {
    val drift by rememberInfiniteTransition(label = "sky").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3_200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "drift"
    )
    Text(
        text = skyEmoji(code),
        // As large whatever the font size: its shape is fixed.
        fontSize = with(LocalDensity.current) { (PICTURE_SIZE / EMOJI_EM).toSp() },
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clearAndSetSemantics {}
            .wrapContentSize(unbounded = true)
            .graphicsLayer { translationY = drift * 3.dp.toPx() }
    )
}
