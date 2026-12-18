package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.runtime.compositionLocalOf
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords

/**
 * The Mood Meter's words as the owner set them (15.0's MW), provided once at the app root
 * (MainActivity) from `MoodTagRepository.meterWords`: the check-in sheet, the Mood tab's rows, the
 * patterns and the daily headers read them; outside a provider, the built-in words.
 */
val LocalMeterWords = compositionLocalOf { MeterWords.BUILT_IN }
