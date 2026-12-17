package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.experiments.Experiments
import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.data.wrapped.Wrapped
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.random.Random

enum class Verdict { NOT_ENOUGH, CANT_TELL, HIGHER, A_LITTLE_HIGHER, A_LITTLE_LOWER, LOWER }

/** How the window's two halves read (parts and tags): the same way as the whole, the other way, or one half without days on both sides. */
enum class Halves { SAME, OPPOSITE, ONE_HALF }

/**
 * [n]: days on the measured side (the paired days of a part, the days with a tag, this week's
 * days); [nOther]: days on the other side, null for a paired one. [halves]: null where it isn't
 * checked (the week) or there are too few days. [exactP]: the week's exact check, null elsewhere.
 * [difference] is null under the minimum of days; [low] and [high] are its 95 % interval. [little]:
 * under it a clear difference reads "a little" (v14, MM6: energy has its own, its steps being 1).
 */
data class Comparison(
    val n: Int,
    val nOther: Int?,
    val difference: Double?,
    val low: Double?,
    val high: Double?,
    val halves: Halves? = null,
    val exactP: Double? = null,
    val little: Double = MoodPatterns.A_LITTLE
) {
    val verdict: Verdict get() = MoodPatterns.verdictOf(this)
}

/** The four fixed parts of the day (MD10), on the clock: equal, nameable blocks. */
enum class DayPart(val key: String, val label: String, val fromHour: Int, val toHour: Int) {
    NIGHT("night", "Night", 0, 6),
    MORNING("morning", "Morning", 6, 12),
    AFTERNOON("afternoon", "Afternoon", 12, 18),
    EVENING("evening", "Evening", 18, 24)
}

data class PartPattern(val part: DayPart, val comparison: Comparison)

data class TagPattern(val tag: String, val category: MoodTagCategory, val comparison: Comparison)

/**
 * [fewWith]: fewer than 14 days with the tag; [fewWithout]: 14 or more with it but fewer than 14
 * without it (a tag on nearly every day). Each is ordered by its own short count, most first.
 * [notCompared]: the old names no tag answers to and the tags without a set category seen in the
 * window (never a people tag), A to Z.
 */
data class TagPatterns(
    val compared: List<TagPattern>,
    val fewWith: List<TagPattern>,
    val fewWithout: List<TagPattern>,
    val notCompared: List<String>
)

/** A month the window touches: the mean of its day averages inside the window (NaN without a day), and its days. */
data class MonthAverage(val month: YearMonth, val average: Double, val days: Int)

/** Every month the window touches, in order; one under MONTH_MIN_DAYS days is a gap and never ranked. */
data class MonthPattern(val months: List<MonthAverage>, val highest: MonthAverage?, val lowest: MonthAverage?)

/** This week (Monday to yesterday) against the same weekdays of last week. [lastDay]: yesterday, null on a Monday. */
data class WeekPattern(
    val thisWeek: Double?,
    val lastWeek: Double?,
    val daysThis: Int,
    val daysLast: Int,
    val lastDay: LocalDate?,
    val comparison: Comparison?,
    val usualMove: Double?
)

data class MoodPatternsResult(
    val from: LocalDate,
    val to: LocalDate,
    val parts: List<PartPattern>,
    val tags: TagPatterns,
    val months: MonthPattern,
    val week: WeekPattern,
    val streak: Int,
    /** The Mood Meter's patterns (v14, MM6). */
    val meter: MoodMeterPatternsResult = MoodMeterPatternsResult.EMPTY
)

/**
 * What moves my mood (MD10–MD12), as pure code. The window ends yesterday and spans 3, 6 or 12
 * months. Each day's average comes first: every figure is a mean of day averages, or of per-day
 * differences, never a mean over raw check-ins.
 *
 * The intervals are a seeded 95 % bootstrap of 2,000 resamples (Experiments' seeds and count), in
 * its studentized form: Experiments' percentile form is too narrow at these sizes. A result is
 * clear only when its interval leaves out zero and, for the parts and the tags, when both halves
 * of the window lean the same way; the week also needs its exact permutation check. At least 14
 * days a side (MD12). These go with the mood; they never say why.
 */
object MoodPatterns {

    val WINDOWS = listOf(3, 6, 12)
    const val DEFAULT_WINDOW_MONTHS = 6
    const val MIN_DAYS = HealthInsights.MIN_DAYS
    const val WEEK_MIN_DAYS = 4

    /** Wrapped.BEST_MONTH_MIN_DAYS: the tab's highest month and Wrapped's best agree. */
    const val MONTH_MIN_DAYS = Wrapped.BEST_MONTH_MIN_DAYS

    /** Under this a difference reads "a little": under 40 % of a face step (MoodEmojiSet.forAverage's 0.8). */
    const val A_LITTLE = 0.3

    const val RESAMPLES = Experiments.RESAMPLES

    private const val EXACT_ALPHA = 0.05
    private const val EXACT_TOLERANCE = 1e-9
    private const val MAX_EXACT_DAYS = 14
    private const val SE_EPSILON = 1e-12
    private const val TIE_EPSILON = 1e-9
    private const val USUAL_MOVE_MIN_PAIRS = 4

    /** [raw] if it is one of WINDOWS, else 6. */
    fun windowMonths(raw: Int?): Int = raw?.takeIf { it in WINDOWS } ?: DEFAULT_WINDOW_MONTHS

    /** `to = today − 1`, `from = to.minusMonths(months).plusDays(1)`. */
    fun window(today: LocalDate, months: Int): ClosedRange<LocalDate> {
        val to = today.minusDays(1)
        val from = to.minusMonths(months.toLong()).plusDays(1)
        return from..to
    }

    fun of(days: Map<LocalDate, MoodDay>, book: MoodTagBook, today: LocalDate, months: Int): MoodPatternsResult {
        val range = window(today, windowMonths(months))
        val from = range.start
        val to = range.endInclusive
        return MoodPatternsResult(
            from = from,
            to = to,
            parts = partsOfDay(days, from, to),
            tags = tags(days, book, from, to),
            months = MoodPatterns.months(days, from, to),
            week = week(days, today, from, to),
            streak = streak(days.filterValues { it.count > 0 }.keys, today),
            meter = MoodMeterPatterns.of(days, book, today, from, to)
        )
    }

    // --- Through the day (MD10) ---

    /**
     * Each part against the rest of the same day: for every day of the window holding a check-in in
     * the part AND one outside it, mean(part) − mean(rest); 14 such days at least.
     */
    fun partsOfDay(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): List<PartPattern> {
        val window = daysIn(days, from, to)
        val half = halfOf(from, to)
        return DayPart.entries.map { part ->
            val pairs = window.mapNotNull { day ->
                val inPart = day.checkIns.filter { partOf(it.minute) == part }
                val rest = day.checkIns.filter { partOf(it.minute) != part }
                if (inPart.isEmpty() || rest.isEmpty()) null
                else day.date to (inPart.map { it.score }.average() - rest.map { it.score }.average())
            }
            PartPattern(part, paired(pairs, half, Experiments.seedOf("mood:part:${part.key}:$from:$to")))
        }
    }

    // --- Your tags (MD10, MD11, MD12) ---

    /**
     * The current tags with an explicit Activities or Places category used in the window, each one's
     * days with it against the window's other days with a check-in. Old names count as the tag they
     * map to. People tags are never compared nor listed (MD11); tags without a set category and old
     * names no tag answers to wait in [TagPatterns.notCompared].
     */
    fun tags(days: Map<LocalDate, MoodDay>, book: MoodTagBook, from: LocalDate, to: LocalDate): TagPatterns {
        val window = daysIn(days, from, to)
        val half = halfOf(from, to)
        val namesByDay = window.map { day -> day to day.checkIns.flatMapTo(HashSet<String>()) { point -> point.tags.map(book::resolve) } }
        val (candidates, waiting) = comparableTags(namesByDay.flatMapTo(LinkedHashSet<String>()) { it.second }, book)
        val compared = mutableListOf<TagPattern>()
        val fewWith = mutableListOf<TagPattern>()
        val fewWithout = mutableListOf<TagPattern>()
        candidates.forEach { (name, category) ->
            val withDays = namesByDay.filter { name in it.second }.map { it.first }
            val withoutDays = namesByDay.filter { name !in it.second }.map { it.first }
            val with = withDays.map { it.average }
            val without = withoutDays.map { it.average }
            when {
                with.size < MIN_DAYS -> fewWith += TagPattern(name, category, Comparison(with.size, without.size, null, null, null))
                without.size < MIN_DAYS -> fewWithout += TagPattern(name, category, Comparison(with.size, without.size, null, null, null))
                else -> {
                    val difference = with.average() - without.average()
                    val bounds = interval(a = without, b = with, seed = Experiments.seedOf("mood:tag:$name:$from:$to"))
                    val first = halfDifference(withDays, withoutDays) { !it.isAfter(half) }
                    val second = halfDifference(withDays, withoutDays) { it.isAfter(half) }
                    compared += TagPattern(
                        name,
                        category,
                        Comparison(with.size, without.size, difference, bounds?.first, bounds?.second, halves(first, second, difference))
                    )
                }
            }
        }
        val byName = compareBy<TagPattern> { it.tag.lowercase() }.thenBy { it.tag }
        return TagPatterns(
            compared = compared.sortedWith(
                compareBy<TagPattern>(
                    { if (isClear(it.comparison)) 0 else 1 },
                    { if (isClear(it.comparison)) -abs(it.comparison.difference ?: 0.0) else -it.comparison.n.toDouble() }
                ).then(byName)
            ),
            fewWith = fewWith.sortedWith(compareByDescending<TagPattern> { it.comparison.n }.then(byName)),
            fewWithout = fewWithout.sortedWith(compareByDescending<TagPattern> { it.comparison.nOther ?: 0 }.then(byName)),
            notCompared = waiting.sortedWith(compareBy<String> { it.lowercase() }.thenBy { it })
        )
    }

    /** [names] split: the tags with an explicit Activities or Places category, and the names that wait. */
    internal data class ComparableTags(val candidates: Map<String, MoodTagCategory>, val waiting: Set<String>)

    /**
     * The tags [names] answer to that can be compared: a current tag with an explicit Activities or
     * Places category. People are never compared nor listed (MD11); an old name no tag answers to and
     * a tag without a set category wait. Shared by the tags and the Mood Meter's tags by quadrant.
     */
    internal fun comparableTags(names: Set<String>, book: MoodTagBook): ComparableTags {
        val candidates = LinkedHashMap<String, MoodTagCategory>()
        val waiting = HashSet<String>()
        names.forEach { name ->
            val tag = book.tagFor(name)
            if (tag == null) {
                waiting += name
                return@forEach
            }
            val category = MoodTagCategory.of(tag.category)
            if (category == null) waiting += tag.name
            else if (category != MoodTagCategory.PEOPLE) candidates[tag.name] = category
        }
        return ComparableTags(candidates, waiting)
    }

    // --- Month by month ---

    /**
     * Each month the window touches, the mean of its day averages inside the window. The highest
     * (ties to the later month, as Wrapped breaks them) and the lowest (ties to the earlier month)
     * among the months of at least MONTH_MIN_DAYS days, named only when two or more qualify and
     * their averages differ.
     */
    fun months(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): MonthPattern {
        val byMonth = daysIn(days, from, to).groupBy { YearMonth.from(it.date) }
        val months = mutableListOf<MonthAverage>()
        var month = YearMonth.from(from)
        val last = YearMonth.from(to)
        while (!month.isAfter(last)) {
            val averages = byMonth[month].orEmpty().map { it.average }
            months += MonthAverage(month, if (averages.isEmpty()) Double.NaN else averages.average(), averages.size)
            month = month.plusMonths(1)
        }
        val ranked = months.filter { it.days >= MONTH_MIN_DAYS }
        val highest = ranked.maxWithOrNull(compareBy<MonthAverage> { it.average }.thenBy { it.month })
        val lowest = ranked.minWithOrNull(compareBy<MonthAverage> { it.average }.thenBy { it.month })
        val named = ranked.size >= 2 && highest != null && lowest != null && highest.average - lowest.average > TIE_EPSILON
        return MonthPattern(months, highest.takeIf { named }, lowest.takeIf { named })
    }

    // --- This week against last week (§3.5) ---

    /**
     * ISO weeks, Monday first. This week = Monday to yesterday (none yet on a Monday); last week =
     * the same weekdays 7 days before. Each side holds its days with a check-in.
     */
    fun week(days: Map<LocalDate, MoodDay>, today: LocalDate, from: LocalDate, to: LocalDate): WeekPattern {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val span = generateSequence(monday) { it.plusDays(1) }.takeWhile { it.isBefore(today) }.toList()
        val thisWeek = span.mapNotNull { averageOn(days, it) }
        val lastWeek = span.mapNotNull { averageOn(days, it.minusDays(7)) }
        return WeekPattern(
            thisWeek = thisWeek.takeIf { it.isNotEmpty() }?.average(),
            lastWeek = lastWeek.takeIf { it.isNotEmpty() }?.average(),
            daysThis = thisWeek.size,
            daysLast = lastWeek.size,
            lastDay = span.lastOrNull(),
            comparison = weekComparison(lastWeek, thisWeek, Experiments.seedOf("mood:week:$monday")),
            usualMove = usualWeekMove(days, from, to)
        )
    }

    /** The week's comparison from both sides' day averages: null under WEEK_MIN_DAYS on a side. */
    fun weekComparison(lastWeek: List<Double>, thisWeek: List<Double>, seed: Long): Comparison? {
        if (lastWeek.size < WEEK_MIN_DAYS || thisWeek.size < WEEK_MIN_DAYS) return null
        val difference = thisWeek.average() - lastWeek.average()
        val bounds = interval(a = lastWeek, b = thisWeek, seed = seed)
        return Comparison(
            n = thisWeek.size,
            nOther = lastWeek.size,
            difference = difference,
            low = bounds?.first,
            high = bounds?.second,
            halves = null,
            exactP = exactP(lastWeek, thisWeek)
        )
    }

    /**
     * "Your weeks usually move by X": the median change between consecutive full ISO weeks (Monday
     * to Sunday) inside [from, to], each with at least WEEK_MIN_DAYS days with a check-in; null under
     * 4 pairs. Context only, never a gate.
     */
    fun usualWeekMove(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): Double? {
        val weeks = mutableListOf<Pair<LocalDate, Double>>()
        var monday = from.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
        while (!monday.plusDays(6).isAfter(to)) {
            val start = monday
            val averages = (0L..6L).mapNotNull { averageOn(days, start.plusDays(it)) }
            if (averages.size >= WEEK_MIN_DAYS) weeks += start to averages.average()
            monday = monday.plusWeeks(1)
        }
        val moves = weeks.zipWithNext()
            .filter { (earlier, later) -> later.first == earlier.first.plusWeeks(1) }
            .map { (earlier, later) -> abs(later.second - earlier.second) }
        if (moves.size < USUAL_MOVE_MIN_PAIRS) return null
        val sorted = moves.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    /** Habits' rule (HabitStatsCalculator.currentStreak): from today when it has a check-in, else from yesterday. */
    fun streak(logged: Set<LocalDate>, today: LocalDate): Int {
        var day = if (today in logged) today else today.minusDays(1)
        var count = 0
        while (day in logged) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    // --- The intervals and the checks ---

    /**
     * The studentized bootstrap interval of mean(b) − mean(a): d = mean(b) − mean(a), se from both
     * sample variances; each of RESAMPLES resamples draws a.size values of [a], then b.size of [b],
     * with replacement, and keeps t* = (d* − d) / se* (a resample with se* = 0 is skipped). The
     * interval is [d − t*(97.5 %)·se, d − t*(2.5 %)·se]. No spread on either side: (d, d). Null when
     * a side holds fewer than 2 values or fewer than half the resamples could be kept.
     */
    fun interval(a: List<Double>, b: List<Double>, seed: Long): Pair<Double, Double>? {
        if (a.size < 2 || b.size < 2) return null
        val valuesA = a.toDoubleArray()
        val valuesB = b.toDoubleArray()
        val meanA = a.average()
        val meanB = b.average()
        val difference = meanB - meanA
        val se = sqrt(variance(valuesA, meanA) / a.size + variance(valuesB, meanB) / b.size)
        if (se <= SE_EPSILON) return difference to difference
        val random = Random(seed)
        val drawA = Moments()
        val drawB = Moments()
        val t = DoubleArray(RESAMPLES)
        var kept = 0
        repeat(RESAMPLES) {
            drawA.draw(valuesA, random)
            drawB.draw(valuesB, random)
            val seStar = sqrt(drawA.sampleVariance() / a.size + drawB.sampleVariance() / b.size)
            if (seStar > SE_EPSILON) t[kept++] = ((drawB.mean - drawA.mean) - difference) / seStar
        }
        return studentized(difference, se, t, kept)
    }

    /** The same for one sample's mean (a part's per-day differences): t* = (mean* − d) / se*. At least 2 values. */
    fun pairedInterval(x: List<Double>, seed: Long): Pair<Double, Double>? {
        if (x.size < 2) return null
        val values = x.toDoubleArray()
        val mean = x.average()
        val se = sqrt(variance(values, mean) / x.size)
        if (se <= SE_EPSILON) return mean to mean
        val random = Random(seed)
        val draw = Moments()
        val t = DoubleArray(RESAMPLES)
        var kept = 0
        repeat(RESAMPLES) {
            draw.draw(values, random)
            val seStar = sqrt(draw.sampleVariance() / x.size)
            if (seStar > SE_EPSILON) t[kept++] = (draw.mean - mean) / seStar
        }
        return studentized(mean, se, t, kept)
    }

    /**
     * One day's check-ins with a quadrant on each side of a tag (14.1 review): [inWith] of the [with]
     * that carry the tag show the quadrant, [inWithout] of the [without] that don't.
     */
    class DayShares(val inWith: Int, val with: Int, val inWithout: Int, val without: Int)

    /**
     * The studentized bootstrap interval of a difference of two shares counted over check-ins, whole
     * days resampled (14.1 review: a day's check-ins share their mood and often their tags, so they
     * aren't independent, and resampling them one by one gave intervals too narrow). Each side's
     * share is r = (Σk + 1) / (Σn + 2): one pseudo check-in in the quadrant and one out (Agresti–
     * Caffo), so a side at 0 % or 100 % keeps a spread. d = r(with) − r(without); se from each day's
     * contribution u = (k_with − r_with·n_with) / N_with − (k_without − r_without·n_without) / N_without,
     * se² = m / (m − 1) · Σu² over the m days (N = Σn + 2). Each of RESAMPLES resamples draws m days
     * with replacement and keeps t* = (d* − d) / se*; the interval is [d − t*(97.5 %)·se,
     * d − t*(2.5 %)·se]. Null under 2 days or when fewer than half the resamples could be kept.
     */
    fun dayShareInterval(days: List<DayShares>, seed: Long): Pair<Double, Double>? {
        val m = days.size
        if (m < 2) return null
        val inWith = IntArray(m) { days[it].inWith }
        val with = IntArray(m) { days[it].with }
        val inWithout = IntArray(m) { days[it].inWithout }
        val without = IntArray(m) { days[it].without }
        val whole = ShareDifference()
        whole.of(inWith, with, inWithout, without, IntArray(m) { it })
        if (whole.se <= SE_EPSILON) return whole.difference to whole.difference
        val random = Random(seed)
        val drawn = IntArray(m)
        val star = ShareDifference()
        val t = DoubleArray(RESAMPLES)
        var kept = 0
        repeat(RESAMPLES) {
            for (i in 0 until m) drawn[i] = random.nextInt(m)
            star.of(inWith, with, inWithout, without, drawn)
            if (star.se > SE_EPSILON) t[kept++] = (star.difference - whole.difference) / star.se
        }
        return studentized(whole.difference, whole.se, t, kept)
    }

    /** One resample's share difference and its day-level spread ([dayShareInterval]); reused, so no list is allocated. */
    private class ShareDifference {
        var difference = 0.0
            private set
        var se = 0.0
            private set

        fun of(inWith: IntArray, with: IntArray, inWithout: IntArray, without: IntArray, days: IntArray) {
            var kWith = 0
            var nWith = 0
            var kWithout = 0
            var nWithout = 0
            for (i in days) {
                kWith += inWith[i]
                nWith += with[i]
                kWithout += inWithout[i]
                nWithout += without[i]
            }
            val totalWith = nWith + 2.0
            val totalWithout = nWithout + 2.0
            val shareWith = (kWith + 1) / totalWith
            val shareWithout = (kWithout + 1) / totalWithout
            var squares = 0.0
            for (i in days) {
                val u = (inWith[i] - shareWith * with[i]) / totalWith - (inWithout[i] - shareWithout * without[i]) / totalWithout
                squares += u * u
            }
            difference = shareWith - shareWithout
            se = sqrt(squares * days.size / (days.size - 1))
        }
    }

    /**
     * The halves' check: [first], [second] each half's difference, null when that half lacks days on
     * a side. ONE_HALF when either is null; SAME when both are nonzero and share the sign of
     * [whole]; else OPPOSITE.
     */
    fun halves(first: Double?, second: Double?, whole: Double): Halves {
        if (first == null || second == null) return Halves.ONE_HALF
        val sign = whole.sign
        return if (first != 0.0 && second != 0.0 && first.sign == sign && second.sign == sign) Halves.SAME else Halves.OPPOSITE
    }

    /**
     * The week's exact two-sided permutation p of mean(b) − mean(a): every split of the pooled day
     * averages into sides of the same sizes, and the share whose |difference| reaches the observed
     * one (within 1e-9). Pure, no seed. a.size + b.size ≤ 14.
     */
    fun exactP(a: List<Double>, b: List<Double>): Double {
        require(a.size + b.size <= MAX_EXACT_DAYS) { "The exact check enumerates at most $MAX_EXACT_DAYS days" }
        if (a.isEmpty() || b.isEmpty()) return 1.0
        val pooled = (a + b).toDoubleArray()
        val total = pooled.sum()
        val observed = abs(b.average() - a.average())
        var splits = 0
        var reached = 0
        for (mask in 0 until (1 shl pooled.size)) {
            if (mask.countOneBits() != b.size) continue
            var sumB = 0.0
            for (i in pooled.indices) if ((mask and (1 shl i)) != 0) sumB += pooled[i]
            splits++
            if (abs(sumB / b.size - (total - sumB) / a.size) >= observed - EXACT_TOLERANCE) reached++
        }
        return reached.toDouble() / splits
    }

    fun words(comparison: Comparison): String = when (stepOf(comparison)) {
        Step.NOT_ENOUGH -> "Not enough days yet"
        Step.NO_INTERVAL, Step.HOLDS_ZERO, Step.NOT_EXACT -> "Can't tell"
        Step.HALVES_DISAGREE -> "Can't tell: the two halves of the window disagree"
        Step.ONE_HALF -> "Can't tell: only in one half of the window"
        Step.CLEAR -> when (verdictOf(comparison)) {
            Verdict.A_LITTLE_HIGHER -> "A little higher"
            Verdict.HIGHER -> "Higher"
            Verdict.A_LITTLE_LOWER -> "A little lower"
            Verdict.LOWER -> "Lower"
            else -> "Can't tell"
        }
    }

    /** The verdict (§3.1): the first row of the ladder that matches. */
    internal fun verdictOf(comparison: Comparison): Verdict = when (stepOf(comparison)) {
        Step.NOT_ENOUGH -> Verdict.NOT_ENOUGH
        Step.CLEAR -> {
            val difference = comparison.difference ?: 0.0
            val little = abs(difference) < comparison.little
            when {
                difference > 0 -> if (little) Verdict.A_LITTLE_HIGHER else Verdict.HIGHER
                else -> if (little) Verdict.A_LITTLE_LOWER else Verdict.LOWER
            }
        }
        else -> Verdict.CANT_TELL
    }

    /** Which row of the verdict's ladder decides it, in its order. */
    private enum class Step { NOT_ENOUGH, NO_INTERVAL, HOLDS_ZERO, HALVES_DISAGREE, ONE_HALF, NOT_EXACT, CLEAR }

    private fun stepOf(comparison: Comparison): Step {
        val difference = comparison.difference ?: return Step.NOT_ENOUGH
        val low = comparison.low
        val high = comparison.high
        return when {
            low == null || high == null -> Step.NO_INTERVAL
            low <= 0.0 && 0.0 <= high -> Step.HOLDS_ZERO
            comparison.halves == Halves.OPPOSITE -> Step.HALVES_DISAGREE
            comparison.halves == Halves.ONE_HALF -> Step.ONE_HALF
            comparison.exactP != null && comparison.exactP >= EXACT_ALPHA -> Step.NOT_EXACT
            // An interval that leaves out zero around no difference at all: nothing to say.
            difference == 0.0 -> Step.HOLDS_ZERO
            else -> Step.CLEAR
        }
    }

    internal fun isClear(comparison: Comparison): Boolean = stepOf(comparison) == Step.CLEAR

    /** Clear by its interval, held back only because one half of the window has no day on a side. */
    internal fun isOneHalfOnly(comparison: Comparison): Boolean = stepOf(comparison) == Step.ONE_HALF

    // --- Helpers ---

    /** The window's days with a check-in, in date order. */
    internal fun daysIn(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): List<MoodDay> =
        days.values.filter { it.count > 0 && !it.date.isBefore(from) && !it.date.isAfter(to) }.sortedBy { it.date }

    /** The window's middle day: the first half is [from, half], the second [half + 1, to]. */
    internal fun halfOf(from: LocalDate, to: LocalDate): LocalDate = from.plusDays(ChronoUnit.DAYS.between(from, to) / 2)

    internal fun partOf(minute: Int): DayPart {
        val hour = (minute / 60).coerceIn(0, 23)
        return DayPart.entries.first { hour >= it.fromHour && hour < it.toHour }
    }

    private fun averageOn(days: Map<LocalDate, MoodDay>, date: LocalDate): Double? = days[date]?.takeIf { it.count > 0 }?.average

    /** A part's comparison from its paired days: 14 at least, the halves from each half's mean. */
    internal fun paired(pairs: List<Pair<LocalDate, Double>>, half: LocalDate, seed: Long): Comparison {
        if (pairs.size < MIN_DAYS) return Comparison(pairs.size, null, null, null, null)
        val values = pairs.map { it.second }
        val difference = values.average()
        val bounds = pairedInterval(values, seed)
        val first = pairs.filter { !it.first.isAfter(half) }.map { it.second }.takeIf { it.isNotEmpty() }?.average()
        val second = pairs.filter { it.first.isAfter(half) }.map { it.second }.takeIf { it.isNotEmpty() }?.average()
        return Comparison(pairs.size, null, difference, bounds?.first, bounds?.second, halves(first, second, difference))
    }

    /** mean(with) − mean(without) over one half's days; null when that half has none on a side. */
    private fun halfDifference(with: List<MoodDay>, without: List<MoodDay>, inHalf: (LocalDate) -> Boolean): Double? {
        val withHalf = with.filter { inHalf(it.date) }.map { it.average }
        val withoutHalf = without.filter { inHalf(it.date) }.map { it.average }
        if (withHalf.isEmpty() || withoutHalf.isEmpty()) return null
        return withHalf.average() - withoutHalf.average()
    }

    private fun variance(values: DoubleArray, mean: Double): Double {
        var sum = 0.0
        values.forEach { sum += (it - mean) * (it - mean) }
        return sum / (values.size - 1)
    }

    /** The studentized interval from the kept t*: null under half the resamples. */
    private fun studentized(difference: Double, se: Double, t: DoubleArray, kept: Int): Pair<Double, Double>? {
        if (kept < RESAMPLES / 2) return null
        t.sort(0, kept)
        val upper = t[(kept * 0.975).toInt() - 1]
        val lower = t[(kept * 0.025).toInt()]
        return (difference - upper * se) to (difference - lower * se)
    }

    /** One resample's mean and spread in one pass (Welford), drawn with replacement; reused, so no list is allocated. */
    private class Moments {
        var mean = 0.0
            private set
        private var m2 = 0.0
        private var n = 0

        fun draw(values: DoubleArray, random: Random) {
            mean = 0.0
            m2 = 0.0
            n = values.size
            for (i in 1..values.size) {
                val x = values[random.nextInt(values.size)]
                val delta = x - mean
                mean += delta / i
                m2 += delta * (x - mean)
            }
        }

        fun sampleVariance(): Double = m2 / (n - 1)
    }
}
