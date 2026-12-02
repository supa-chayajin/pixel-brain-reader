package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.RagRanking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class DayRankingTest {

    private val today = LocalDate.of(2026, 12, 2)

    /** A unit vector at [degrees] from the query in the first plane: its cosine is cos(degrees). */
    private fun at(degrees: Double): FloatArray {
        val r = Math.toRadians(degrees)
        return floatArrayOf(cos(r).toFloat(), sin(r).toFloat(), 0f)
    }

    private val query = floatArrayOf(1f, 0f, 0f)

    private fun stored(day: LocalDate, degrees: Double, variant: DayVariant = DayVariant.PUBLIC) =
        StoredDayVector(day, variant, at(degrees))

    @Test
    fun `the closest days come first, five at most`() {
        val rows = (1..8).map { stored(today.minusDays(it.toLong()), degrees = it * 5.0) }
        val ranked = DayRanking.rank(query, today, today, rows, allowPrivate = false)
        assertEquals(DayRanking.MAX_DAYS, ranked.size)
        assertEquals((1..5).map { today.minusDays(it.toLong()) }, ranked.map { it.day })
    }

    @Test
    fun `the floor keeps every day under it out, even when fewer than five remain`() {
        // cos(65°) ≈ 0.42 clears 0.35; cos(70°) ≈ 0.34 doesn't.
        val rows = listOf(stored(today.minusDays(1), 65.0), stored(today.minusDays(2), 70.0), stored(today.minusDays(3), 120.0))
        val ranked = DayRanking.rank(query, today, today, rows, allowPrivate = false)
        assertEquals(listOf(today.minusDays(1)), ranked.map { it.day })
        assertTrue(ranked.all { it.score >= RagRanking.MIN_SIMILARITY })
    }

    @Test
    fun `the asked day, today and later never come back`() {
        val asked = today.minusDays(10)
        val rows = listOf(
            stored(asked, 0.0),
            stored(today, 0.0),
            stored(today.plusDays(1), 0.0),
            stored(today.minusDays(4), 10.0)
        )
        assertEquals(listOf(today.minusDays(4)), DayRanking.rank(query, asked, today, rows, allowPrivate = false).map { it.day })
    }

    @Test
    fun `a day's private vector counts only when private notes may`() {
        val day = today.minusDays(3)
        val rows = listOf(stored(day, 60.0, DayVariant.PUBLIC), stored(day, 5.0, DayVariant.WITH_PRIVATE))

        val shut = DayRanking.rank(query, today, today, rows, allowPrivate = false).single()
        val open = DayRanking.rank(query, today, today, rows, allowPrivate = true).single()

        assertEquals(cos(Math.toRadians(60.0)).toFloat(), shut.score, 1e-4f)
        assertEquals(cos(Math.toRadians(5.0)).toFloat(), open.score, 1e-4f)
        // A day with a private vector only never shows while private notes may not count.
        val privateOnly = listOf(stored(today.minusDays(5), 0.0, DayVariant.WITH_PRIVATE))
        assertEquals(emptyList<DayMatch>(), DayRanking.rank(query, today, today, privateOnly, allowPrivate = false))
    }

    @Test
    fun `equal scores put the newest day first`() {
        val rows = listOf(stored(today.minusDays(9), 20.0), stored(today.minusDays(2), 20.0), stored(today.minusDays(5), 20.0))
        assertEquals(
            listOf(today.minusDays(2), today.minusDays(5), today.minusDays(9)),
            DayRanking.rank(query, today, today, rows, allowPrivate = false).map { it.day }
        )
    }

    @Test
    fun `a vector of another size is never compared`() {
        val rows = listOf(StoredDayVector(today.minusDays(1), DayVariant.PUBLIC, floatArrayOf(1f, 0f)))
        assertEquals(emptyList<DayMatch>(), DayRanking.rank(query, today, today, rows, allowPrivate = false))
    }

    @Test
    fun `the mean of the passages is scaled to length one`() {
        val mean = DayRanking.meanVector(listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)))!!
        assertEquals(1f, sqrt(mean[0] * mean[0] + mean[1] * mean[1]), 1e-6f)
        assertTrue(abs(mean[0] - mean[1]) < 1e-6f)
        assertNull(DayRanking.meanVector(emptyList()))
        assertNull(DayRanking.meanVector(listOf(floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f))))
        assertNull(DayRanking.meanVector(listOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f, 0f))))
    }
}
