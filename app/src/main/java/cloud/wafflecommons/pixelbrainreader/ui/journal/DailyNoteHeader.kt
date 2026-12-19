@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.journal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.wafflecommons.pixelbrainreader.data.health.DailyHealthMetrics
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.WeatherData
import cloud.wafflecommons.pixelbrainreader.ui.daily.DailyMoodPoint
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodMeterLook
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodQuadrantTones
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagLine
import cloud.wafflecommons.pixelbrainreader.ui.mood.NoCheckInMark
import androidx.compose.ui.text.intl.Locale as ComposeLocale

/**
 * The day's summary card: Daily's vitals block, and the reader's header above a daily note. 13.5
 * (MD15, MD18): a day without a check-in shows the one "no check-in" mark instead of a neutral
 * face; screen-share safe shows a hidden mark instead (never read as "no check-in"); the day's top
 * tags wear the tag look of the Mood tab; on Daily a tap on the face opens the Mood tab. v14 (MM5,
 * the owner's Q19): the halo takes the tone of the day's quadrant, the accent when no check-in has
 * one, and the day's top words join its top tags; both hide with the mood.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailyNoteHeader(
    /** The day's face; null: the "no check-in" mark in the halo (or the hidden mark, see [moodHidden]). */
    emoji: String?,
    lastUpdate: String?,
    /** The day's top tags as current names (through the mapping), drawn with the tag look. */
    topDailyTags: List<String>,
    modifier: Modifier = Modifier,
    healthMetrics: DailyHealthMetrics? = null,
    moodTrend: List<DailyMoodPoint> = emptyList(),
    /** Last night's recovery against the usual (12.11.0); null when there is no verdict to give. */
    recovery: String? = null,
    /** Space above and below the card; the two-column Daily screen sets 0 so its top lines up with its neighbour's. */
    verticalMargin: Dp = 8.dp,
    /** The tag list and its mapping (MD13), for the tags' icons and colours. */
    tagBook: MoodTagBook = MoodTagBook(),
    /** Daily: a tap on the face opens the Mood tab (MD15). Null: not tappable (the reader). */
    onOpenMood: (() -> Unit)? = null,
    /** Screen-share safe hides the mood: a neutral hidden mark, never the "no check-in" one. */
    moodHidden: Boolean = false,
    /** The day's quadrant (v14, MM5, Q19): the halo takes its tone. Null: the accent, as before v14. */
    quadrant: MoodQuadrant? = null,
    /** The day's top words as English labels (Q19), shown with the top tags; never while [moodHidden]. */
    topWords: List<String> = emptyList(),
    /** False on a past daily note in the reader: the heading then says "Top …", not "Today's top …". */
    isToday: Boolean = true,
    /** 15.0's EC: the day's places, in the order first seen; the callers pass none under screen-share safe. */
    places: List<String> = emptyList(),
    /** Daily on the phone: a long-press removes a wrong place, after a confirmation. Null: not removable (the reader). */
    onRemovePlace: ((String) -> Unit)? = null
) {

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = verticalMargin),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
             // Top Row: Emoji + Summary Stats
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: the day's mood on a turning sunny shape (13.2, Material 3 Expressive). On Daily a
                // tap opens the Mood tab (MD15).
                val openMood = onOpenMood
                val scheme = MaterialTheme.colorScheme
                // The day's quadrant tone (Q19), the accent when no check-in has a quadrant; a check-in that
                // moves the day's quadrant fades the halo to its new tone. Hidden: neutral at once, never a fade.
                val dayTone by animateColorAsState(
                    quadrant?.let { MoodQuadrantTones.of(it, scheme).container } ?: scheme.primaryContainer,
                    label = "dayQuadrant"
                )
                cloud.wafflecommons.pixelbrainreader.ui.components.ExpressiveHalo(
                    color = if (moodHidden) scheme.surfaceContainerHighest else dayTone,
                    size = 92.dp,
                    shape = androidx.compose.material3.MaterialShapes.Sunny,
                    modifier = Modifier
                        .padding(end = 20.dp)
                        .then(
                            if (openMood != null) {
                                Modifier
                                    .clip(CircleShape)
                                    .clickable(onClickLabel = "Open Mood", role = Role.Button, onClick = openMood)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    when {
                        // Hidden, not missing: a hidden mood must never read, nor be announced, as "No check-in".
                        moodHidden -> Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = "Mood hidden by screen-share safe",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        emoji == null -> NoCheckInMark(40.dp)
                        else -> Text(text = emoji, fontSize = 48.sp)
                    }
                }

                // Right: Content
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = "Daily Summary",
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            
                            if (lastUpdate != null) {
                                Text(
                                    text = "Last update: $lastUpdate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    
                    // The day's top words join its top tags (v14, MM5, Q19); they hide with the mood.
                    val shownWords = topWords.takeUnless { moodHidden }.orEmpty()
                    val tagsHeading = MoodMeterLook.topHeading(hasTags = topDailyTags.isNotEmpty(), hasWords = shownWords.isNotEmpty(), isToday = isToday)
                    if (tagsHeading != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(tagsHeading, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(4.dp))
                        if (topDailyTags.isNotEmpty()) {
                            // The Mood tab's tag look (MD15): each tag's icon in its category's colour, its current name.
                            MoodTagLine(names = topDailyTags, book = tagBook, modifier = Modifier.fillMaxWidth())
                        }
                        if (shownWords.isNotEmpty()) {
                            if (topDailyTags.isNotEmpty()) Spacer(modifier = Modifier.height(4.dp))
                            // In the tags' label style, listed as the Mood tab's rows list a check-in's words.
                            Text(shownWords.joinToString(", "), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    // 15.0's EC: the day's places, under the tags.
                    if (places.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        DayPlacesLine(places = places, onRemove = onRemovePlace)
                    }
                }
            }

            AnimatedVisibility(visible = healthMetrics != null) {
                Column {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (healthMetrics != null) {
                            Text(
                                text = "👟 ${String.format(ComposeLocale.current.platformLocale, "%,d", healthMetrics.steps)} steps",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val hours = healthMetrics.sleepDurationMinutes / 60
                            val minutes = healthMetrics.sleepDurationMinutes % 60
                            Text(
                                text = "🌙 ${hours}h ${minutes}m",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (recovery != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Recovery · $recovery",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(16.dp))

                cloud.wafflecommons.pixelbrainreader.ui.components.MoodTrendsCard(
                    moodTrend = moodTrend,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}

/**
 * The day's places (15.0's EC, the owner's R44): a pin, then each place on a tonal pill in the order
 * first seen ("Marseille · Le Panier", then "Paris"). With [onRemove], a long-press on a pill (or
 * TalkBack's "Remove from today's places") asks before taking it out; without, the pills only show.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayPlacesLine(places: List<String>, modifier: Modifier = Modifier, onRemove: ((String) -> Unit)? = null) {
    var asking by remember { mutableStateOf<String?>(null) }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Place,
            contentDescription = "Places",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        places.forEach { place ->
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = if (onRemove == null) {
                    Modifier
                } else {
                    Modifier
                        .pointerInput(place) { detectTapGestures(onLongPress = { asking = place }) }
                        // One node with the name: TalkBack offers an action only on the node it focuses.
                        .semantics(mergeDescendants = true) {
                            customActions = listOf(
                                CustomAccessibilityAction("Remove from today's places") {
                                    asking = place
                                    true
                                }
                            )
                        }
                }
            ) {
                Text(
                    place,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
    val remove = onRemove
    val place = asking
    if (remove != null && place != null) {
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Remove “$place”?") },
            text = { Text("It leaves today's places, and today's next looks leave it out.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = null
                        remove(place)
                    },
                    shapes = ButtonDefaults.shapes()
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { asking = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            }
        )
    }
}
