package cloud.wafflecommons.pixelbrainreader.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherData
import cloud.wafflecommons.pixelbrainreader.data.repository.skyWords
import androidx.compose.material3.Card

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PremiumWeatherCard(
    weather: WeatherData?,
    modifier: Modifier = Modifier
) {
    // 13.2, Material 3 Expressive: a tonal hero, the illustration on a turning cookie shape.
    Card(
        modifier = modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Row(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (weather == null || weather.temperature == "--°C") {
                // Loading State
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingIndicator(
                        modifier = Modifier.size(32.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Column {
                    Text(
                        text = "Loading...",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Fetching fresh weather data",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    )
                }
            } else if (weather.code == -2) {
                // Unavailable State (code -2, see ui.daily.WEATHER_UNAVAILABLE):
                // distinct from loading so the card never spins forever when location is
                // denied or the network/parse fails.
                AliveWeatherIcon(R.drawable.weather_offline, "Weather unavailable")
                Column {
                    Text(
                        text = "Weather unavailable",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = weather.location ?: "Check location permission",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    )
                }
            } else {
                val condition = mapWeatherCode(weather.code).second

                // 13.2: the weather drawn from Material 3 Expressive shapes, right on the card (the
                // owner's call: no shape around it), in the card's own contrasting colours.
                ExpressiveWeather(
                    weatherKindOf(weather.code),
                    size = 112.dp,
                    ink = MaterialTheme.colorScheme.onSecondaryContainer,
                    sun = MaterialTheme.colorScheme.primary
                )

                Column {
                    Text(
                        text = weather.temperature,
                        style = MaterialTheme.typography.displayMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "$condition • ${weather.location ?: "Unknown"}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

/**
 * A weather illustration that "breathes" — a gentle vertical bob + subtle scale pulse on an
 * infinite loop so the card feels alive without being distracting.
 */
@Composable
private fun AliveWeatherIcon(
    @DrawableRes resId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "weather")
    val bob by transition.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe"
    )
    Image(
        painter = painterResource(resId),
        contentDescription = contentDescription,
        modifier = modifier
            .size(64.dp)
            .graphicsLayer {
                translationY = bob.dp.toPx()
                scaleX = breathe
                scaleY = breathe
            }
    )
}

/** The code's picture, and its words as the watch says them too ([skyWords]). */
private fun mapWeatherCode(code: Int): Pair<Int, String> {
    val picture = when (code) {
        0 -> R.drawable.weather_sunny
        1, 2, 3 -> R.drawable.weather_partly_cloudy
        45, 48 -> R.drawable.weather_fog
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> R.drawable.weather_rain
        71, 73, 75, 77, 85, 86 -> R.drawable.weather_snow
        95, 96, 99 -> R.drawable.weather_storm
        else -> R.drawable.weather_unknown
    }
    return picture to (skyWords(code) ?: "Unknown")
}
