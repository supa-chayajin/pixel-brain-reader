@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.mood.DayBand
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.mood.Verdict
import cloud.wafflecommons.pixelbrainreader.data.mood.WeekPattern
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/*
 * The pieces every mood page shares (13.5, MD7, MD15): the Mood tab, Daily, the reader, Life Stats
 * and Settings › Moods draw a missing check-in, a face and a check-in's tags the same way.
 */

/** Opens the Mood tab (MD15: Daily's face). MainScreen provides it around its NavHost; the default does nothing. */
val LocalOpenMoodTab: ProvidableCompositionLocal<() -> Unit> = staticCompositionLocalOf { {} }

/** The one "no check-in" mark (MD15): an empty Cookie9Sided outlined in `outline`, 2 dp, where a face would be. */
@Composable
fun NoCheckInMark(size: Dp, modifier: Modifier = Modifier, contentDescription: String? = "No check-in") {
    val shape = MaterialShapes.Cookie9Sided.toShape()
    Box(
        modifier = modifier
            .size(size)
            .border(2.dp, MaterialTheme.colorScheme.outline, shape)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
    )
}

/** A score's face on its mood-colour cookie (MoodPalette.of(score, isSystemInDarkTheme())). */
@Composable
fun MoodFace(score: Int, set: MoodEmojiSet, size: Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val tone = MoodPalette.of(score, isSystemInDarkTheme())
    FaceOnCookie(set.forScore(score), tone.container, size, modifier, contentDescription)
}

/** A day's face on its band's tone (§4.4); NoCheckInMark when [average] is null. */
@Composable
fun MoodDayFace(average: Double?, band: DayBand, set: MoodEmojiSet, size: Dp, modifier: Modifier = Modifier) {
    if (average == null) {
        NoCheckInMark(size, modifier, contentDescription = null)
        return
    }
    FaceOnCookie(set.forAverage(average), moodBandTone(band).container, size, modifier, contentDescription = null)
}

/**
 * A band's tone (§4.4, the owner's answer 1): better wears Great's green (5), usual Okay's yellow
 * (3), lower Awful's soft salmon (1), the palette's two ends and its middle; no band yet is neutral.
 */
@Composable
fun moodBandTone(band: DayBand): MoodPalette.Tone {
    val dark = isSystemInDarkTheme()
    return when (band) {
        DayBand.BETTER -> MoodPalette.of(5, dark)
        DayBand.USUAL -> MoodPalette.of(3, dark)
        DayBand.LOWER -> MoodPalette.of(1, dark)
        DayBand.UNKNOWN -> MoodPalette.Tone(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface)
    }
}

/** A face (an emoji) centred on a cookie of [color]; the face itself is never read, [contentDescription] is. */
@Composable
private fun FaceOnCookie(face: String, color: Color, size: Dp, modifier: Modifier, contentDescription: String?) {
    val shape = MaterialShapes.Cookie9Sided.toShape()
    // The face scales with its cookie, never with the font size: it would overflow the shape.
    val fontSize = with(LocalDensity.current) { (size * FACE_SCALE).toSp() }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(color)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(text = face, fontSize = fontSize, lineHeight = fontSize, modifier = Modifier.clearAndSetSemantics { })
    }
}

private const val FACE_SCALE = 0.55f

/**
 * Tags (MD7, MD15), in the order given, as a `FlowRow` that wraps onto as many lines as it needs
 * (never cut, never an ellipsis), 8 dp between tags and 4 dp between lines: each its icon in its
 * category's strong colour (MoodTagCategories.colors(MoodTagCategories.of(tag), scheme).strong) and
 * its current name.
 * - A name no tag answers to shows as written, with the generic icon, neutral (onSurfaceVariant).
 * - [counts] adds "×N".
 * - [onTagClick] makes each tag a 48 dp target.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoodTagLine(
    names: List<String>,
    book: MoodTagBook,
    modifier: Modifier = Modifier,
    counts: Map<String, Int>? = null,
    onTagClick: ((String) -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val textColor = LocalContentColor.current
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        names.forEach { name ->
            val tag = book.tagFor(name)
            val shown = tag?.name ?: name
            val icon = if (tag != null) MoodTagIcons.resolve(tag) else MoodTagIcons.GENERIC
            val tint = if (tag != null) MoodTagCategories.colors(MoodTagCategories.of(tag), scheme).strong else scheme.onSurfaceVariant
            val count = counts?.get(name)
            val label = if (count != null) "$shown ×$count" else shown
            val target = if (onTagClick != null) {
                Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Show its days on the calendar") { onTagClick(name) }
                    .padding(horizontal = 8.dp)
            } else {
                Modifier
            }
            Row(
                modifier = target,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(icon.image, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (tag != null) textColor else scheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * What · who · where (MD7): resolved names, distinct, Activities then People then Places (each
 * category in the owner's tag-list order), then the names no tag answers to, as written, in the
 * order they came.
 */
object MoodTagLook {

    fun byCategory(names: List<String>, book: MoodTagBook): List<String> {
        val known = LinkedHashSet<String>()
        val unknown = LinkedHashSet<String>()
        names.filter { it.isNotBlank() }.forEach { name ->
            val tag = book.tagFor(name)
            if (tag != null) known += tag.name else unknown += name
        }
        val ordered = MoodTagCategories.ORDER.flatMap { category ->
            book.tags.filter { it.name in known && MoodTagCategories.of(it) == category }.map { it.name }
        }.distinct()
        return ordered + unknown
    }
}

/**
 * The mood pages' words. Day and month names use the device's language (`Locale.getDefault()`),
 * which the English UI matches; numbers use `Locale.ENGLISH`. Every sentence that names a day goes
 * through [dayInSentence] (or [noCheckIn], [addTo]); [dayTitle] is for headings only.
 */
object MoodText {

    /** An average, one decimal: "4.2". */
    fun average(value: Double): String = String.format(Locale.ENGLISH, "%.1f", value)

    /** The tab's pill (default 9): "No check-in yet today" | "<n> today · <average>". */
    fun pill(count: Int, average: Double?): String =
        if (count <= 0 || average == null) "No check-in yet today" else "$count today · ${MoodText.average(average)}"

    /** A heading: "Today" | "Yesterday" | "Saturday 14 November" (+ " 2025" outside this year). */
    fun dayTitle(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> dateWords(date, today)
    }

    /** Inside a sentence: "today" | "yesterday" | "on Saturday 14 November" (+ " 2025" outside this year). */
    fun dayInSentence(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> "on ${dateWords(date, today)}"
    }

    /** "Add a check-in to yesterday" | "Add a check-in to Saturday 14 November". */
    fun addTo(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Add a check-in to today"
        today.minusDays(1) -> "Add a check-in to yesterday"
        else -> "Add a check-in to ${dateWords(date, today)}"
    }

    /** "No check-in yet today" | "No check-in yesterday" | "No check-in on Saturday 14 November". */
    fun noCheckIn(date: LocalDate, today: LocalDate): String =
        if (date == today) "No check-in yet today" else "No check-in ${dayInSentence(date, today)}"

    /** "Better than your usual day", "A usual day for you", "Lower than your usual day" (+ " so far" today); UNKNOWN → null. */
    fun bandWords(band: DayBand, isToday: Boolean): String? {
        val words = when (band) {
            DayBand.BETTER -> "Better than your usual day"
            DayBand.USUAL -> "A usual day for you"
            DayBand.LOWER -> "Lower than your usual day"
            DayBand.UNKNOWN -> return null
        }
        return if (isToday) "$words so far" else words
    }

    /** "Saturday 14 November", with its year when it isn't [today]'s. */
    internal fun dateWords(date: LocalDate, today: LocalDate): String {
        val locale = Locale.getDefault()
        val words = "${date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, locale)}"
        return if (date.year != today.year) "$words ${date.year}" else words
    }

    /** "14 November", with its year when it isn't [today]'s: a window's ends, a month's dates. */
    internal fun shortDate(date: LocalDate, today: LocalDate): String {
        val words = "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, Locale.getDefault())}"
        return if (date.year != today.year) "$words ${date.year}" else words
    }

    /** "1 check-in" | "<n> check-ins". */
    internal fun checkIns(count: Int): String = if (count == 1) "1 check-in" else "$count check-ins"

    /** "1 day" | "<n> days". */
    internal fun days(count: Int): String = if (count == 1) "1 day" else "$count days"

    /**
     * The week card's headline (§3.5): the verdict once both sides hold WEEK_MIN_DAYS days; else
     * which side is short, so a week that follows a sparse one says it is last week that can't be
     * compared, not that more days this week would do.
     */
    fun weekHeadline(week: WeekPattern): String {
        val comparison = week.comparison
        return when {
            comparison != null -> when (comparison.verdict) {
                Verdict.HIGHER -> "Higher than last week"
                Verdict.A_LITTLE_HIGHER -> "A little higher than last week"
                Verdict.A_LITTLE_LOWER -> "A little lower than last week"
                Verdict.LOWER -> "Lower than last week"
                Verdict.CANT_TELL, Verdict.NOT_ENOUGH -> "Can't tell from last week"
            }
            week.lastDay == null -> "Too early to tell: the week has just started"
            week.daysThis < MoodPatterns.WEEK_MIN_DAYS -> "Too early to tell: ${days(week.daysThis)} so far"
            else -> "Can't compare yet: last week has ${days(week.daysLast)} on these weekdays"
        }
    }
}
