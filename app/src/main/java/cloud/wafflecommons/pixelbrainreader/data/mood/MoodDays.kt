package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/**
 * One check-in as the patterns read it: minute of the day, score, tags through the mapping; v14
 * (MM6): its energy (null when skipped or unknown) and its words (every key named, a typed word's
 * included: 15.0's MW).
 */
data class CheckInPoint(
    val minute: Int,
    val score: Int,
    val tags: Set<String>,
    val energy: MoodEnergy? = null,
    val words: Set<String> = emptySet(),
    /** The check-in's own quadrant, as its row shows it ([MoodMeter.quadrantOf]); null without one (14.1, Q89). */
    val quadrant: MoodQuadrant? = null
)

/**
 * One day's check-ins. Its average is the mean of its check-ins ("each day first", MD16). [quadrant]:
 * the quadrant the day shows (v14, MM6: [MoodMix.dominant], as Daily's halo), null without one.
 */
data class MoodDay(val date: LocalDate, val checkIns: List<CheckInPoint>, val quadrant: MoodQuadrant? = null) {
    val average: Double get() = checkIns.map { it.score }.average()
    val count: Int get() = checkIns.size

    /** MD6's dot: a check-in of 1 or 2 that day. */
    val hadLow: Boolean get() = checkIns.any { it.score <= 2 }
}

/** A day against the usual day (MD6): better, usual or lower; unknown without enough days before it. */
enum class DayBand { BETTER, USUAL, LOWER, UNKNOWN }

/**
 * Each day first (MD16): a figure over several days is a mean of day averages, so a day with five
 * check-ins weighs what a day with one does. Pure.
 */
object MoodDays {

    /** Rows by day (a row whose date doesn't parse is skipped); tags resolved through [book]. Days in date order. */
    fun of(rows: List<MoodEntity>, book: MoodTagBook = MoodTagBook()): Map<LocalDate, MoodDay> =
        byDate(rows).mapValues { (date, dayRows) ->
            val entries = dayRows.map(MoodRows::toEntry)
            MoodDay(
                date,
                dayRows.zip(entries) { row, entry ->
                    CheckInPoint(
                        minuteOf(row.time),
                        row.score,
                        MoodRows.tagsOf(row).mapTo(LinkedHashSet(), book::resolve),
                        energy = MoodEnergy.fromKey(entry.energy),
                        words = entry.feelings.mapNotNullTo(LinkedHashSet()) { MeterWords.key(it).takeIf(String::isNotEmpty) },
                        quadrant = MoodMeter.quadrantOf(entry)
                    )
                },
                quadrant = MoodMix.dominant(entries)
            )
        }

    /** Each day's mean score, in date order. */
    fun averages(rows: List<MoodEntity>): Map<LocalDate, Double> =
        byDate(rows).mapValues { (_, dayRows) -> dayRows.map { it.score }.average() }

    /** The mean of the day averages with from <= date <= to; null without one. */
    fun meanOfDays(averages: Map<LocalDate, Double>, from: LocalDate, to: LocalDate): Double? =
        averages.filterKeys { !it.isBefore(from) && !it.isAfter(to) }.values.takeIf { it.isNotEmpty() }?.average()

    /** The rows by day in date order, the rows' own order kept within a day; unparseable dates left out. */
    private fun byDate(rows: List<MoodEntity>): Map<LocalDate, List<MoodEntity>> =
        rows.mapNotNull { row -> parseDate(row.date)?.let { it to row } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()

    private fun parseDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()

    /** The row's minute of the day; an unreadable time reads as noon, as Room's rows do. */
    private fun minuteOf(time: String): Int {
        val parsed = LocalTime.parse(MoodRows.normalizedTime(time))
        return parsed.hour * 60 + parsed.minute
    }
}

/**
 * The day against the usual day (MD6, default 14): its place among the 90 days before it that have
 * a check-in. Your middle 60 % is "usual": a day whose mid-rank falls between 0.2 and 0.8. The
 * mid-rank counts half of the equal days, so whole-score days, often tied, still spread over the
 * three bands; a baseline of one repeated value ranks every day 0.5. Under 14 baseline days a day
 * has no band rather than a noisy one.
 */
object MoodBands {

    const val BASELINE_DAYS = 90L
    const val MIN_BASELINE_DAYS = 14 // HealthInsights.MIN_DAYS
    const val LOW_RANK = 0.2
    const val HIGH_RANK = 0.8

    /** Two averages closer than this are equal (a day's mean of whole scores, computed twice). */
    const val EPSILON = 1e-9

    /** Every day of [averages] with its band against the days in [date−90, date−1] that have a check-in. */
    fun of(averages: Map<LocalDate, Double>): Map<LocalDate, DayBand> =
        averages.mapValues { (date, average) ->
            val baseline = (1..BASELINE_DAYS).mapNotNull { averages[date.minusDays(it)] }
            bandOf(average, baseline)
        }

    /**
     * UNKNOWN under MIN_BASELINE_DAYS baseline days. Else by [rank]: LOWER when it is under
     * LOW_RANK, BETTER when it is over HIGH_RANK, USUAL otherwise.
     */
    fun bandOf(average: Double, baseline: List<Double>): DayBand {
        if (baseline.size < MIN_BASELINE_DAYS) return DayBand.UNKNOWN
        val rank = rank(average, baseline)
        return when {
            rank < LOW_RANK -> DayBand.LOWER
            rank > HIGH_RANK -> DayBand.BETTER
            else -> DayBand.USUAL
        }
    }

    /**
     * The day's mid-rank in its baseline, 0 to 1: (days below + half the days equal) / n, "equal"
     * within EPSILON. A day like none before it is 0 or 1; a day equal to every one is 0.5.
     */
    fun rank(average: Double, baseline: List<Double>): Double {
        if (baseline.isEmpty()) return 0.5
        var below = 0
        var equal = 0
        baseline.forEach { value ->
            when {
                abs(value - average) <= EPSILON -> equal++
                value < average -> below++
            }
        }
        return (below + equal / 2.0) / baseline.size
    }
}
