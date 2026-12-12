package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.experiments.Experiments
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** A period's days by the quadrant each day shows ([MoodDay.quadrant]); [days] counts every day with a check-in. */
data class QuadrantCounts(val counts: Map<MoodQuadrant, Int>, val days: Int) {
    /** The days with a quadrant. */
    val placed: Int get() = counts.values.sum()

    /** The quadrants holding a day, most first, a tie in the Meter's order. */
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
 * A tag whose days fall in a quadrant more often than the window's other days do: [share] of its
 * days with a quadrant against [otherShare] of the others'. [comparison] is the difference of the
 * two shares, its interval and halves as the tags' own.
 */
data class TagLean(val tag: String, val category: MoodTagCategory, val share: Double, val otherShare: Double, val comparison: Comparison)

/**
 * A quadrant's clear [leans], and [oneHalf]: the leans whose interval leaves out zero but whose days
 * fill only one half of the window ("Can't tell: only in one half of the window", 13.5's words),
 * the first months of 14.0, before the Mood Meter's days reach back past the window's middle.
 */
data class QuadrantTags(val quadrant: MoodQuadrant, val leans: List<TagLean>, val oneHalf: Int = 0)

/**
 * [byQuadrant]: each quadrant in the Meter's order with its clear leans (none: nothing stands out).
 * [compared]: the tags with 14 days with a quadrant on each side; [waiting]: the others among the
 * Activities and Places tags seen on such days.
 */
data class TagQuadrantPatterns(val byQuadrant: List<QuadrantTags>, val compared: Int, val waiting: Int)

/** A word and the days it was named on. */
data class WordCount(val key: String, val days: Int)

/** The words named most, by days; [days]: the window's days with a word. */
data class WordPatterns(val words: List<WordCount>, val days: Int)

data class MoodMeterPatternsResult(
    val energyParts: List<PartPattern>,
    val weeks: List<QuadrantWeek>,
    val months: List<QuadrantMonth>,
    val tags: TagQuadrantPatterns,
    val words: WordPatterns,
    /** The window's days with a quadrant: none, and the Mood Meter's cards say only that. */
    val placedDays: Int
) {
    companion object {
        val EMPTY = MoodMeterPatternsResult(emptyList(), emptyList(), emptyList(), TagQuadrantPatterns(emptyList(), 0, 0), WordPatterns(emptyList(), 0), 0)
    }
}

/**
 * What moves my mood on the Mood Meter (v14, MM6, the owner's Q11), as pure code, under 13.5's
 * rules: the window ends yesterday, each day first (a day counts once, by the quadrant it shows, as
 * Daily's halo does), 14 days a side, the seeded studentized bootstrap and the halves' check before
 * anything reads as clear.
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

    /**
     * One day in the quadrant and one out, added to each side of a share (Agresti–Caffo): a side at 0 %
     * or 100 % has no spread of its own, and the bootstrap would read a lean on almost nothing as clear.
     */
    private val PSEUDO_DAYS = listOf(1.0, 0.0)

    fun of(days: Map<LocalDate, MoodDay>, book: MoodTagBook, today: LocalDate, from: LocalDate, to: LocalDate): MoodMeterPatternsResult =
        MoodMeterPatternsResult(
            energyParts = energyParts(days, from, to),
            weeks = weeks(days, today),
            months = months(days, from, to),
            tags = tags(days, book, from, to),
            words = words(days, from, to),
            placedDays = MoodPatterns.daysIn(days, from, to).count { it.quadrant != null }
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

    /** The days with a check-in in [start, end], each by its quadrant. */
    fun counts(days: Map<LocalDate, MoodDay>, start: LocalDate, end: LocalDate): QuadrantCounts {
        val inPeriod = MoodPatterns.daysIn(days, start, end)
        val counts = inPeriod.mapNotNull { it.quadrant }.groupingBy { it }.eachCount()
        return QuadrantCounts(counts, inPeriod.size)
    }

    // --- Tags by quadrant ---

    /**
     * For each Activities or Places tag (People never, MD11; a tag without a set category waits, as
     * the tags' card says) and each quadrant: the share of the tag's days that show the quadrant
     * against the share of the window's other days that do, over the days with a quadrant only, 14 a
     * side. Only a clear lean towards a quadrant is kept: a positive difference whose interval (of the
     * shares with [PSEUDO_DAYS]) stays above zero and whose halves agree. The halves come first: when
     * they disagree nothing is kept, so no bootstrap runs. A lean held back only by a half without
     * days counts in [QuadrantTags.oneHalf].
     */
    fun tags(days: Map<LocalDate, MoodDay>, book: MoodTagBook, from: LocalDate, to: LocalDate): TagQuadrantPatterns {
        val placed = MoodPatterns.daysIn(days, from, to).filter { it.quadrant != null }
        val half = MoodPatterns.halfOf(from, to)
        val namesByDay = placed.map { day -> day to day.checkIns.flatMapTo(HashSet<String>()) { point -> point.tags.map(book::resolve) } }
        val candidates = MoodPatterns.comparableTags(namesByDay.flatMapTo(LinkedHashSet<String>()) { it.second }, book).candidates
        val leans = MoodQuadrant.entries.associateWith { mutableListOf<TagLean>() }
        val oneHalf = MoodQuadrant.entries.associateWith { 0 }.toMutableMap()
        var compared = 0
        var waiting = 0
        candidates.forEach { (name, category) ->
            val with = namesByDay.filter { name in it.second }.map { it.first }
            val without = namesByDay.filter { name !in it.second }.map { it.first }
            if (with.size < MoodPatterns.MIN_DAYS || without.size < MoodPatterns.MIN_DAYS) {
                waiting++
                return@forEach
            }
            compared++
            MoodQuadrant.entries.forEach { quadrant ->
                val shows = { day: MoodDay -> if (day.quadrant == quadrant) 1.0 else 0.0 }
                val withShares = with.map(shows)
                val withoutShares = without.map(shows)
                val difference = withShares.average() - withoutShares.average()
                if (difference <= 0.0) return@forEach
                val first = shareDifference(with, without, shows) { !it.isAfter(half) }
                val second = shareDifference(with, without, shows) { it.isAfter(half) }
                val halves = MoodPatterns.halves(first, second, difference)
                if (halves == Halves.OPPOSITE) return@forEach
                val bounds = MoodPatterns.interval(
                    a = withoutShares + PSEUDO_DAYS,
                    b = withShares + PSEUDO_DAYS,
                    seed = Experiments.seedOf("mood:tag-quadrant:$name:${quadrant.key}:$from:$to")
                )
                // The pseudo-days can move a side at 100 % below the other: only an interval above zero counts.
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

    /** One half's share difference (with − without); null when that half has no day on a side. */
    private fun shareDifference(
        with: List<MoodDay>,
        without: List<MoodDay>,
        shows: (MoodDay) -> Double,
        inHalf: (LocalDate) -> Boolean
    ): Double? {
        val withHalf = with.filter { inHalf(it.date) }.map(shows)
        val withoutHalf = without.filter { inHalf(it.date) }.map(shows)
        if (withHalf.isEmpty() || withoutHalf.isEmpty()) return null
        return withHalf.average() - withoutHalf.average()
    }

    // --- The words named most ---

    /** The words the window's check-ins named, each counted once per day; most days first, a tie to the word named latest. */
    fun words(days: Map<LocalDate, MoodDay>, from: LocalDate, to: LocalDate, max: Int = TOP_WORDS): WordPatterns {
        val counts = HashMap<String, Int>()
        val lastDay = HashMap<String, LocalDate>()
        var daysWithWords = 0
        MoodPatterns.daysIn(days, from, to).forEach { day ->
            val words = day.checkIns.flatMapTo(LinkedHashSet<String>()) { it.words }
            if (words.isNotEmpty()) daysWithWords++
            words.forEach { key ->
                counts[key] = (counts[key] ?: 0) + 1
                lastDay[key] = day.date
            }
        }
        val ranked = counts.keys.sortedWith(
            compareByDescending<String> { counts.getValue(it) }
                .thenByDescending { lastDay.getValue(it) }
                .thenBy { it }
        )
        return WordPatterns(ranked.take(max.coerceAtLeast(0)).map { WordCount(it, counts.getValue(it)) }, daysWithWords)
    }
}
