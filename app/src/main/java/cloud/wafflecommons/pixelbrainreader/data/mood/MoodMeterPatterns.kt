package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.experiments.Experiments
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * A period's check-ins by their own quadrant (14.1, the owner's Q89: check-ins everywhere, where 14.0
 * counted each day once); [checkIns] counts every check-in of the period.
 */
data class QuadrantCounts(val counts: Map<MoodQuadrant, Int>, val checkIns: Int) {
    /** The check-ins with a quadrant. */
    val placed: Int get() = counts.values.sum()

    /** The quadrants holding a check-in, most first, a tie in the Meter's order. */
    val ranked: List<Pair<MoodQuadrant, Int>>
        get() = MoodQuadrant.entries.mapNotNull { q -> counts[q]?.takeIf { it > 0 }?.let { q to it } }.sortedByDescending { it.second }

    companion object {
        val EMPTY = QuadrantCounts(emptyMap(), 0)
    }
}

/** One Monday-to-Sunday week, cut at yesterday ([end]) for the week under way. */
data class QuadrantWeek(val start: LocalDate, val end: LocalDate, val counts: QuadrantCounts)

/** One month the window touches, its days inside the window only. */
data class QuadrantMonth(val month: YearMonth, val counts: QuadrantCounts)

/**
 * A tag whose check-ins fall in a quadrant more often than the window's other check-ins do (14.1,
 * Q89): [share] of its check-ins with a quadrant against [otherShare] of the others'. [comparison] is
 * the difference of the two shares, its interval and halves as the tags' own.
 */
data class TagLean(val tag: String, val category: MoodTagCategory, val share: Double, val otherShare: Double, val comparison: Comparison)

/**
 * A quadrant's clear [leans], and [oneHalf]: the leans whose interval leaves out zero but whose
 * check-ins fill only one half of the window ("Can't tell: only in one half of the window", 13.5's words),
 * the first months of 14.0, before the Mood Meter's days reach back past the window's middle.
 */
data class QuadrantTags(val quadrant: MoodQuadrant, val leans: List<TagLean>, val oneHalf: Int = 0)

/**
 * [byQuadrant]: each quadrant in the Meter's order with its clear leans (none: nothing stands out).
 * [compared]: the tags with 14 check-ins with a quadrant on each side; [waiting]: the others among the
 * Activities and Places tags seen on such check-ins.
 */
data class TagQuadrantPatterns(val byQuadrant: List<QuadrantTags>, val compared: Int, val waiting: Int)

/** A word and the check-ins that named it (14.1, Q89). */
data class WordCount(val key: String, val checkIns: Int)

/** The words named most, by check-ins; [checkIns]: the window's check-ins naming a word. */
data class WordPatterns(val words: List<WordCount>, val checkIns: Int)

data class MoodMeterPatternsResult(
    val energyParts: List<PartPattern>,
    val weeks: List<QuadrantWeek>,
    val months: List<QuadrantMonth>,
    val tags: TagQuadrantPatterns,
    val words: WordPatterns,
    /** The window's check-ins with a quadrant: none, and the Mood Meter's cards say only that. */
    val placedCheckIns: Int
) {
    companion object {
        val EMPTY = MoodMeterPatternsResult(emptyList(), emptyList(), emptyList(), TagQuadrantPatterns(emptyList(), 0, 0), WordPatterns(emptyList(), 0), 0)
    }
}

/**
 * What moves my mood on the Mood Meter (v14, MM6, the owner's Q11), as pure code, under 13.5's
 * rules: the window ends yesterday, 14 a side, the seeded studentized bootstrap and the halves' check
 * before anything reads as clear. Since 14.1 (the owner's Q89) the mix, the tags by quadrant and the
 * words count check-ins, each by its own quadrant, where 14.0 counted each day once by the quadrant
 * it shows; the energy through the day still compares each part with the rest of its own day.
 */
object MoodMeterPatterns {

    /** The weeks the mix shows, the one under way last. */
    const val WEEKS = 8

    /** The words listed at most. */
    const val TOP_WORDS = 8

    /**
     * An energy step is 1 (low, medium, high), a face step 0.8: "a little" stays under 35 % of a step,
     * so the tile's one decimal never straddles it ("+0.3" is a little, "+0.4" is higher).
     */
    const val ENERGY_A_LITTLE = 0.35


    fun of(days: Map<LocalDate, MoodDay>, book: MoodTagBook, today: LocalDate, from: LocalDate, to: LocalDate): MoodMeterPatternsResult =
        MoodMeterPatternsResult(
            energyParts = energyParts(days, from, to),
            weeks = weeks(days, today),
            months = months(days, from, to),
            tags = tags(days, book, from, to),
            words = words(days, from, to),
            placedCheckIns = MoodPatterns.daysIn(days, from, to).sumOf { day -> day.checkIns.count { it.quadrant != null } }
        )

    /** Energy as a number: low 1, medium 2, high 3. */
    fun level(energy: MoodEnergy): Int = when (energy) {
        MoodEnergy.LOW -> 1
        MoodEnergy.MEDIUM -> 2
        MoodEnergy.HIGH -> 3
    }

    // --- Energy through the day ---

    /**
     * Each part against the rest of the same day, as the mood's parts: for every day holding a
     * check-in with an energy in the part AND one outside it, mean(level in part) − mean(level of the
     * rest); 14 such days at least. A check-in without an energy counts on neither side.
     */
    fun energyParts(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): List<PartPattern> {
        val window = MoodPatterns.daysIn(days, from, to)
        val half = MoodPatterns.halfOf(from, to)
        return DayPart.entries.map { part ->
            val pairs = window.mapNotNull { day ->
                val withEnergy = day.checkIns.mapNotNull { point -> point.energy?.let { point.minute to level(it) } }
                val inPart = withEnergy.filter { MoodPatterns.partOf(it.first) == part }.map { it.second }
                val rest = withEnergy.filter { MoodPatterns.partOf(it.first) != part }.map { it.second }
                if (inPart.isEmpty() || rest.isEmpty()) null else day.date to (inPart.average() - rest.average())
            }
            val comparison = MoodPatterns.paired(pairs, half, Experiments.seedOf("mood:energy-part:${part.key}:$from:$to"))
            PartPattern(part, comparison.copy(little = ENERGY_A_LITTLE))
        }
    }

    // --- The quadrant mix, by week and by month ---

    /** The last [WEEKS] Monday-to-Sunday weeks, the one under way last and cut at yesterday. */
    fun weeks(days: Map<LocalDate, MoodDay>, today: LocalDate): List<QuadrantWeek> {
        val yesterday = today.minusDays(1)
        val monday = yesterday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (WEEKS - 1 downTo 0).map { back ->
            val start = monday.minusWeeks(back.toLong())
            val end = minOf(start.plusDays(6), yesterday)
            QuadrantWeek(start, end, counts(days, start, end))
        }
    }

    /** Every month the window touches, its days inside the window. */
    fun months(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate): List<QuadrantMonth> {
        val result = mutableListOf<QuadrantMonth>()
        var month = YearMonth.from(from)
        val last = YearMonth.from(to)
        while (!month.isAfter(last)) {
            val start = maxOf(month.atDay(1), from)
            val end = minOf(month.atEndOfMonth(), to)
            result += QuadrantMonth(month, counts(days, start, end))
            month = month.plusMonths(1)
        }
        return result
    }

    /** The check-ins in [start, end], each by its own quadrant. */
    fun counts(days: Map<LocalDate, MoodDay>, start: LocalDate, end: LocalDate): QuadrantCounts {
        val inPeriod = MoodPatterns.daysIn(days, start, end).flatMap { it.checkIns }
        val counts = inPeriod.mapNotNull { it.quadrant }.groupingBy { it }.eachCount()
        return QuadrantCounts(counts, inPeriod.size)
    }

    // --- Tags by quadrant ---

    /** A check-in with a quadrant, as the tags by quadrant compare them: its day, quadrant and resolved tags. */
    private class Placed(val date: LocalDate, val quadrant: MoodQuadrant, val tags: Set<String>)

    /**
     * For each Activities or Places tag (People never, MD11; a tag without a set category waits, as
     * the tags' card says) and each quadrant: the share of the tag's check-ins that show the quadrant
     * against the share of the window's other check-ins that do, over the check-ins with a quadrant
     * only, 14 a side (14.1, Q89: check-ins, where 14.0 compared days). Only a clear lean towards a
     * quadrant is kept: a positive difference whose interval stays above zero and whose halves agree.
     * The interval resamples whole days ([MoodPatterns.dayShareInterval], 14.1 review: a day's
     * check-ins share their mood and often the tag), with one pseudo check-in in and one out on each
     * side. The halves come first: when they disagree nothing is
     * kept, so no bootstrap runs. A lean held back only by a half without check-ins counts in
     * [QuadrantTags.oneHalf].
     */
    fun tags(days: Map<LocalDate, MoodDay>, book: MoodTagBook, from: LocalDate, to: LocalDate): TagQuadrantPatterns {
        val placed = MoodPatterns.daysIn(days, from, to).flatMap { day ->
            day.checkIns.mapNotNull { point -> point.quadrant?.let { Placed(day.date, it, point.tags.mapTo(HashSet(), book::resolve)) } }
        }
        val byDay = placed.groupBy { it.date }.values.toList()
        val half = MoodPatterns.halfOf(from, to)
        val candidates = MoodPatterns.comparableTags(placed.flatMapTo(LinkedHashSet<String>()) { it.tags }, book).candidates
        val leans = MoodQuadrant.entries.associateWith { mutableListOf<TagLean>() }
        val oneHalf = MoodQuadrant.entries.associateWith { 0 }.toMutableMap()
        var compared = 0
        var waiting = 0
        candidates.forEach { (name, category) ->
            val with = placed.filter { name in it.tags }
            val without = placed.filter { name !in it.tags }
            if (with.size < MoodPatterns.MIN_DAYS || without.size < MoodPatterns.MIN_DAYS) {
                waiting++
                return@forEach
            }
            compared++
            MoodQuadrant.entries.forEach { quadrant ->
                val shows = { point: Placed -> if (point.quadrant == quadrant) 1.0 else 0.0 }
                val withShares = with.map(shows)
                val withoutShares = without.map(shows)
                val difference = withShares.average() - withoutShares.average()
                if (difference <= 0.0) return@forEach
                val first = shareDifference(with, without, shows) { !it.isAfter(half) }
                val second = shareDifference(with, without, shows) { it.isAfter(half) }
                val halves = MoodPatterns.halves(first, second, difference)
                if (halves == Halves.OPPOSITE) return@forEach
                // Whole days resampled (14.1 review): a day's check-ins share their mood, and often the tag.
                val shares = byDay.map { day ->
                    MoodPatterns.DayShares(
                        inWith = day.count { name in it.tags && it.quadrant == quadrant },
                        with = day.count { name in it.tags },
                        inWithout = day.count { name !in it.tags && it.quadrant == quadrant },
                        without = day.count { name !in it.tags }
                    )
                }
                val bounds = MoodPatterns.dayShareInterval(shares, Experiments.seedOf("mood:tag-quadrant:$name:${quadrant.key}:$from:$to"))
                // The pseudo check-ins can move a side at 100 % below the other: only an interval above zero counts.
                if (bounds == null || bounds.first <= 0.0) return@forEach
                val comparison = Comparison(with.size, without.size, difference, bounds.first, bounds.second, halves)
                when {
                    MoodPatterns.isClear(comparison) ->
                        leans.getValue(quadrant) += TagLean(name, category, withShares.average(), withoutShares.average(), comparison)
                    MoodPatterns.isOneHalfOnly(comparison) -> oneHalf[quadrant] = oneHalf.getValue(quadrant) + 1
                }
            }
        }
        val byName = compareBy<TagLean> { it.tag.lowercase() }.thenBy { it.tag }
        return TagQuadrantPatterns(
            byQuadrant = MoodQuadrant.entries.map { quadrant ->
                QuadrantTags(
                    quadrant,
                    leans.getValue(quadrant).sortedWith(compareByDescending<TagLean> { it.comparison.difference ?: 0.0 }.then(byName)),
                    oneHalf.getValue(quadrant)
                )
            },
            compared = compared,
            waiting = waiting
        )
    }

    /** One half's share difference (with − without); null when that half has no check-in on a side. */
    private fun shareDifference(
        with: List<Placed>,
        without: List<Placed>,
        shows: (Placed) -> Double,
        inHalf: (LocalDate) -> Boolean
    ): Double? {
        val withHalf = with.filter { inHalf(it.date) }.map(shows)
        val withoutHalf = without.filter { inHalf(it.date) }.map(shows)
        if (withHalf.isEmpty() || withoutHalf.isEmpty()) return null
        return withHalf.average() - withoutHalf.average()
    }

    // --- The words named most ---

    /**
     * The words the window's check-ins named, each check-in counting each of its words once (14.1,
     * Q89); most check-ins first, a tie to the word named latest (by day, then time).
     */
    fun words(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate, max: Int = TOP_WORDS): WordPatterns {
        val counts = HashMap<String, Int>()
        val lastNamed = HashMap<String, Int>()
        var checkInsWithWords = 0
        var order = 0
        MoodPatterns.daysIn(days, from, to).forEach { day ->
            day.checkIns.sortedBy { it.minute }.forEach { point ->
                order++
                if (point.words.isNotEmpty()) checkInsWithWords++
                point.words.forEach { key ->
                    counts[key] = (counts[key] ?: 0) + 1
                    lastNamed[key] = order
                }
            }
        }
        val ranked = counts.keys.sortedWith(
            compareByDescending<String> { counts.getValue(it) }
                .thenByDescending { lastNamed.getValue(it) }
                .thenBy { it }
        )
        return WordPatterns(ranked.take(max.coerceAtLeast(0)).map { WordCount(it, counts.getValue(it)) }, checkInsWithWords)
    }
}
