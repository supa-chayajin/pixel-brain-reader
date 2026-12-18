package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterPatternsResult
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.PartPattern
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantCounts
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantMonth
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantTags
import cloud.wafflecommons.pixelbrainreader.data.mood.QuadrantWeek
import cloud.wafflecommons.pixelbrainreader.data.mood.TagLean
import cloud.wafflecommons.pixelbrainreader.data.mood.TagQuadrantPatterns
import cloud.wafflecommons.pixelbrainreader.data.mood.Verdict
import cloud.wafflecommons.pixelbrainreader.data.mood.WordCount
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * What the Mood Meter's patterns say on the Mood tab (v14, MM6; the owner's Q11), in English: the
 * energy through the day, the tags by quadrant, the quadrant mix by week and by month, and the words
 * named most. Pure, for the tests: the labels, the TalkBack sentences and the plurals live here; the
 * cards in MoodPatternsCard only draw them. Day and month names take the locale they are given (the
 * screen's), numbers are plain digits.
 */
internal object MoodMeterPatternsLook {

    /** The mix card's two views, in the buttons' order; the card opens on [DEFAULT]. */
    enum class Period(val label: String) {
        WEEKS("Weeks"),
        MONTHS("Months");

        companion object {
            val DEFAULT = WEEKS
        }
    }

    /** One part of a period's bar: [checkIns] in [quadrant], or check-ins without a quadrant when it is null. */
    data class Segment(val quadrant: MoodQuadrant?, val checkIns: Int)

    /**
     * One period of the mix: its [label] ("7 Dec", "Nov"), its [segments] (none without a check-in),
     * its [line] ("5 of 7 check-ins", or "No check-in") and what TalkBack reads of the whole row.
     */
    data class Bar(val label: String, val segments: List<Segment>, val line: String, val description: String)

    /** A day part's energy tile: the big [value], the [note] under its label, and TalkBack's sentence. */
    data class Tile(val value: String, val note: String, val description: String)

    /** The legend's key for the check-ins without a quadrant (a thin line along the bar, never a fill). */
    const val UNPLACED = "No quadrant"

    /** A period without a check-in. */
    const val NO_CHECK_IN = "No check-in"

    /** Lets a share such as 29 / 100, which doubles hold as 28.999…, round down to its true 29 %. */
    private const val PERCENT_EPSILON = 1e-9

    /**
     * Nothing of the window is on the Mood Meter: no day part with a day to compare its energy, no
     * check-in with a quadrant and no word. The tab then shows one small card instead of the four (the
     * first days of 14.0, whose window holds only older check-ins).
     */
    fun isEmpty(meter: MoodMeterPatternsResult): Boolean =
        meter.energyParts.none { it.comparison.n > 0 } && meter.placedCheckIns == 0 && meter.words.checkIns == 0

    // --- Energy through the day ---

    /**
     * A day part's energy, as the mood's tiles read theirs: "—" and "N of 14 days" under the minimum,
     * the signed difference in energy steps once it is clear, "≈" while it can't tell. The verdict's
     * words come from [MoodPatterns.words], which reads energy's own "a little".
     */
    fun energyTile(pattern: PartPattern): Tile {
        val comparison = pattern.comparison
        val verdict = comparison.verdict
        val words = MoodPatterns.words(comparison)
        val clear = verdict != Verdict.NOT_ENOUGH && verdict != Verdict.CANT_TELL
        val difference = comparison.difference
        val value = when {
            verdict == Verdict.NOT_ENOUGH -> "—"
            clear && difference != null -> energyAmount(difference)
            else -> "≈"
        }
        val note = if (verdict == Verdict.NOT_ENOUGH) {
            "${comparison.n} of ${MoodPatterns.MIN_DAYS} days"
        } else {
            "$words · ${MoodText.days(comparison.n)}"
        }
        val description = buildString {
            append(pattern.part.label).append(" energy, ").append(words)
            if (clear) append(", ").append(value).append(" steps")
            append(", ").append(MoodText.days(comparison.n))
        }
        return Tile(value, note, description)
    }

    /**
     * A difference in energy steps (low 1, medium 2, high 3), signed: one decimal ("+0.3", "−0.5"),
     * two under 0.05 ("+0.04"), so a clear difference never reads as zero.
     */
    fun energyAmount(difference: Double): String {
        val size = abs(difference)
        val format = if (size < 0.05) "%.2f" else "%.1f"
        return (if (difference < 0) "−" else "+") + String.format(Locale.ROOT, format, size)
    }

    // --- Tags by quadrant ---

    /** One row per quadrant, in the Meter's order, a quadrant the result leaves out reading "nothing stands out". */
    fun quadrantRows(tags: TagQuadrantPatterns): List<QuadrantTags> =
        MoodQuadrant.entries.map { quadrant ->
            tags.byQuadrant.firstOrNull { it.quadrant == quadrant } ?: QuadrantTags(quadrant, emptyList())
        }

    /**
     * A share as a whole percent rounded down, as Wrapped writes its shares, so none reads as more
     * than it is: 199 of 200 reads 99 %; some days that round down to nothing read "<1%".
     */
    fun percent(share: Double): String {
        if (share.isNaN() || share <= 0.0) return "0%"
        val whole = floor(share * 100 + PERCENT_EPSILON).toInt().coerceAtMost(100)
        return if (whole <= 0) "<1%" else "$whole%"
    }

    /**
     * "72% of its check-ins with a quadrant · 40% of the others" (14.1, Q89): both shares count the
     * check-ins with a quadrant only, which the tags' card above doesn't (its "on N days" is every day).
     */
    fun shares(lean: TagLean): String =
        "${percent(lean.share)} of its check-ins with a quadrant · ${percent(lean.otherShare)} of the others"

    /**
     * A quadrant without a clear lean: 13.5's "Can't tell: only in one half of the window" while a lean
     * waits only for the Mood Meter's days to reach the window's first half, else "Nothing stands out".
     */
    fun quadrantEmptyLine(row: QuadrantTags): String =
        if (row.oneHalf > 0) ONE_HALF_LINE else "Nothing stands out"

    private const val ONE_HALF_LINE = "Can't tell: only in one half of the window"

    /**
     * A quadrant's row as TalkBack reads it: "Calm: Seaside, 72% of its check-ins with a quadrant, 40% of
     * the others"; "Tense: nothing stands out".
     */
    fun quadrantDescription(row: QuadrantTags): String {
        val name = MoodFeelings.label(row.quadrant)
        if (row.leans.isEmpty()) {
            return if (row.oneHalf > 0) "$name: can't tell yet, only in one half of the window" else "$name: nothing stands out"
        }
        return "$name: " + row.leans.joinToString("; ") { lean ->
            "${lean.tag}, ${percent(lean.share)} of its check-ins with a quadrant, ${percent(lean.otherShare)} of the others"
        }
    }

    /** "2 tags compared · 3 waiting for 14 check-ins on each side"; the waiting part only when some wait. */
    fun tagCounts(compared: Int, waiting: Int): String {
        val tags = if (compared == 1) "1 tag compared" else "$compared tags compared"
        return if (waiting > 0) "$tags · $waiting waiting for ${MoodPatterns.MIN_DAYS} check-ins on each side" else tags
    }

    /**
     * No tag compared yet. With tags waiting: what a tag needs, and how many wait. With none: no
     * activity or place tag is on the check-ins with a quadrant (no tags, People only, tags without a
     * category, which the tags' card above names), and no number of check-ins changes that.
     */
    fun noTagsLine(waiting: Int): String {
        val needed = MoodPatterns.MIN_DAYS
        val rule = "Not enough check-ins yet: a tag needs $needed check-ins with a quadrant that have it, and $needed that don't."
        return when {
            waiting <= 0 -> "No activity or place tags on your check-ins with a quadrant yet."
            waiting == 1 -> "$rule 1 tag is waiting."
            else -> "$rule $waiting tags are waiting."
        }
    }

    // --- The quadrant mix, by week and by month ---

    /**
     * A period's bar, as (quadrant, check-ins): the quadrants holding a check-in in the Meter's order,
     * so every bar stacks them the same way, then the check-ins without a quadrant; nothing without one.
     */
    fun segments(counts: QuadrantCounts): List<Segment> {
        if (counts.checkIns <= 0) return emptyList()
        val placed = MoodQuadrant.entries.mapNotNull { quadrant ->
            counts.counts[quadrant]?.takeIf { it > 0 }?.let { Segment(quadrant, it) }
        }
        val unplaced = counts.checkIns - placed.sumOf { it.checkIns }
        return if (unplaced > 0) placed + Segment(null, unplaced) else placed
    }

    /** "5 of 7 check-ins": the check-ins with a quadrant of the period's check-ins; "No check-in" without one. */
    fun checkInsLine(counts: QuadrantCounts): String {
        if (counts.checkIns <= 0) return NO_CHECK_IN
        val placed = counts.placed.coerceIn(0, counts.checkIns)
        return "$placed of ${MoodText.checkIns(counts.checkIns)}"
    }

    /** The weeks' bars, in the order given (the one under way last), each labelled by its Monday. */
    fun weekBars(weeks: List<QuadrantWeek>, today: LocalDate, locale: Locale): List<Bar> =
        weeks.map { week -> bar(weekLabel(week.start, locale), "Week of ${dayAndMonth(week.start, today, locale)}", week.counts) }

    /** The months' bars, in the order given, each labelled by its name. */
    fun monthBars(months: List<QuadrantMonth>, today: LocalDate, locale: Locale): List<Bar> =
        months.map { month -> bar(monthLabel(month.month, today, locale), monthName(month.month, today, locale), month.counts) }

    /** A week's label, its Monday: "7 Dec". Eight weeks in a row need no year. */
    fun weekLabel(monday: LocalDate, locale: Locale): String =
        "${monday.dayOfMonth} ${monday.month.getDisplayName(TextStyle.SHORT, locale)}"

    /** A month's label: "Nov", with its year when it isn't [today]'s ("Dec 2025"): a 12-month window holds two Decembers. */
    fun monthLabel(month: YearMonth, today: LocalDate, locale: Locale): String {
        val name = month.month.getDisplayName(TextStyle.SHORT, locale)
        return if (month.year != today.year) "$name ${month.year}" else name
    }

    /** True when a bar holds check-ins without a quadrant: the legend then names the track. */
    fun hasUnplaced(bars: List<Bar>): Boolean = bars.any { bar -> bar.segments.any { it.quadrant == null } }

    private fun bar(label: String, period: String, counts: QuadrantCounts): Bar =
        Bar(label, segments(counts), checkInsLine(counts), description(period, counts))

    /**
     * The row as one TalkBack item: "Week of 7 December: Calm 3 check-ins, Charged 1 check-in, 2
     * check-ins without a quadrant". The quadrants most first (a tie in the Meter's order), then the
     * check-ins without one.
     */
    private fun description(period: String, counts: QuadrantCounts): String {
        if (counts.checkIns <= 0) return "$period: no check-in"
        val ranked = counts.ranked
        val unplaced = counts.checkIns - ranked.sumOf { it.second }
        val parts = ranked.map { (quadrant, n) -> "${MoodFeelings.label(quadrant)} ${MoodText.checkIns(n)}" } +
            listOfNotNull(unplaced.takeIf { it > 0 }?.let { "${MoodText.checkIns(it)} without a quadrant" })
        return "$period: ${parts.joinToString(", ")}"
    }

    /** "7 December", with its year when it isn't [today]'s. */
    private fun dayAndMonth(date: LocalDate, today: LocalDate, locale: Locale): String {
        val words = "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, locale)}"
        return if (date.year != today.year) "$words ${date.year}" else words
    }

    /** "November", with its year when it isn't [today]'s. */
    private fun monthName(month: YearMonth, today: LocalDate, locale: Locale): String {
        val name = month.month.getDisplayName(TextStyle.FULL, locale)
        return if (month.year != today.year) "$name ${month.year}" else name
    }

    // --- The words named most ---

    /** The quadrant that offers (or offered) the word, for its tone; null for a word no word of [vocabulary] answers. */
    fun wordQuadrant(word: WordCount, vocabulary: MeterWords = MeterWords.BUILT_IN): MoodQuadrant? = vocabulary.byKey(word.key)?.quadrant

    /** "Grateful · 12 check-ins"; a word no word of [vocabulary] answers as written. */
    fun wordLabel(word: WordCount, vocabulary: MeterWords = MeterWords.BUILT_IN): String =
        "${wordName(word, vocabulary)} · ${MoodText.checkIns(word.checkIns)}"

    /** "Grateful, Calm, on 12 check-ins": the word, the quadrant its tone stands for, its check-ins. */
    fun wordDescription(word: WordCount, vocabulary: MeterWords = MeterWords.BUILT_IN): String =
        listOfNotNull(
            wordName(word, vocabulary),
            wordQuadrant(word, vocabulary)?.let { MoodFeelings.label(it) },
            "on ${MoodText.checkIns(word.checkIns)}"
        ).joinToString(", ")

    /** "12 check-ins with words". */
    fun wordCheckIns(count: Int): String = "${MoodText.checkIns(count)} with words"

    private fun wordName(word: WordCount, vocabulary: MeterWords): String = vocabulary.byKey(word.key)?.label ?: word.key.trim()
}
