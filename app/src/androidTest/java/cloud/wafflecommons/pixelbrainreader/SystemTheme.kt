package cloud.wafflecommons.pixelbrainreader

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * A test page in the device's own theme, as the app's pages are: for the tests that compare colours.
 * On a dark device whose "expanded dark theme" is on (the tablet), Android inverts a page drawn light.
 */
@Composable
internal fun SystemTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(), content = content)
}
