package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.RagRanking
import java.time.LocalDate
import kotlin.math.sqrt

/**
 * A stored day's vector: [PUBLIC] is the day's document; [WITH_PRIVATE] adds its private notes, kept
 * only while private notes may reach the AI (settled decision #20). The codes are persisted in
 * Room's `day_vectors.variant`: never change one.
 */
enum class DayVariant(val code: Int) {
    PUBLIC(0),
    WITH_PRIVATE(1);

    companion object {
        fun of(code: Int): DayVariant? = entries.firstOrNull { it.code == code }
    }
}

/** A past day's vector as the table keeps it. */
class StoredDayVector(val day: LocalDate, val variant: DayVariant, val vector: FloatArray)

/** A day found like the asked one, and how alike (cosine). */
data class DayMatch(val day: LocalDate, val score: Float)

/**
 * Days like this (13.6, SB4): the past days most like a day. Pure.
 *
 * Cosine on the days' mean vectors with the notes' floor ([RagRanking.MIN_SIMILARITY], settled
 * decision #2: never lowered, no score boost), so fewer than [MAX_DAYS] days may come back, or none.
 * The asked day itself and today or later never come back (today is never stored, settled decision
 * #3). A day's private variant is read only when [allowPrivate]; else its public one.
 */
object DayRanking {

    const val MAX_DAYS = 5

    /** The passages' vectors' mean, scaled to length 1; null without a usable vector. */
    fun meanVector(vectors: List<FloatArray>): FloatArray? {
        val usable = vectors.filter { it.isNotEmpty() }
        if (usable.isEmpty()) return null
        val size = usable.first().size
        if (usable.any { it.size != size }) return null
        val mean = FloatArray(size)
        usable.forEach { vector -> vector.forEachIndexed { i, x -> mean[i] += x } }
        var norm = 0.0
        mean.forEach { norm += it.toDouble() * it }
        val length = sqrt(norm).toFloat()
        if (length == 0f || length.isNaN()) return null
        for (i in mean.indices) mean[i] /= length
        return mean
    }

    /**
     * The days of [stored] most like [query] (the vector of [queryDay]), best first and the newest
     * first among equal scores; at most [limit].
     */
    fun rank(
        query: FloatArray,
        queryDay: LocalDate,
        today: LocalDate,
        stored: List<StoredDayVector>,
        allowPrivate: Boolean,
        limit: Int = MAX_DAYS
    ): List<DayMatch> {
        val perDay = stored
            .filter { it.day != queryDay && it.day.isBefore(today) }
            .filter { allowPrivate || it.variant == DayVariant.PUBLIC }
            .groupBy { it.day }
            .mapValues { (_, rows) -> rows.firstOrNull { it.variant == DayVariant.WITH_PRIVATE } ?: rows.first() }
        return perDay.values
            .filter { it.vector.size == query.size }
            .map { DayMatch(it.day, RagRanking.cosine(query, it.vector)) }
            .filter { !it.score.isNaN() && it.score >= RagRanking.MIN_SIMILARITY }
            .sortedWith(compareByDescending<DayMatch> { it.score }.thenByDescending { it.day })
            .take(limit)
    }
}
