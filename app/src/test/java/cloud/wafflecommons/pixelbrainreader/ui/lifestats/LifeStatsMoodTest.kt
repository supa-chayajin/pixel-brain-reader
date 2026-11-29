package cloud.wafflecommons.pixelbrainreader.ui.lifestats

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** Life Stats' mood figures (13.5, MD16): each day first, over exactly 7 and 30 days. */
class LifeStatsMoodTest {

    private val today = LocalDate.of(2026, 11, 29)

    /** A day's check-ins, an hour apart from 08:00, with these scores. */
    private fun day(date: LocalDate, vararg scores: Int): List<MoodEntity> =
        MoodRows.of(
            date,
            scores.mapIndexed { index, score -> MoodEntryDto(String.format(Locale.ROOT, "%02d:00", 8 + index), score, "") },
            ZoneOffset.UTC
        )

    @Test
    fun `the 7-day average covers today and the 6 days before, each day first`() {
        val rows = day(today, 5) + day(today.minusDays(6), 1, 3) + day(today.minusDays(7), 1)

        val figures = LifeStatsMood.figures(rows, today)

        // Today (5) and six days before (1 and 3: 2): the eighth day back is left out.
        assertEquals(3.5, figures.avg7!!, 1e-9)
    }

    @Test
    fun `the 30-day average covers 30 days`() {
        val rows = day(today, 2) + day(today.minusDays(29), 4) + day(today.minusDays(30), 1)

        val figures = LifeStatsMood.figures(rows, today)

        // Today and the 29 days before: the 31st day back is left out.
        assertEquals(3.0, figures.avg30!!, 1e-9)
        assertEquals(2.0, figures.avg7!!, 1e-9)
    }

    @Test
    fun `a day with many check-ins counts once`() {
        val rows = day(today, 5, 5, 5, 5) + day(today.minusDays(1), 1)

        val figures = LifeStatsMood.figures(rows, today)

        // The days' averages (5 and 1), never the check-ins' (21 / 5).
        assertEquals(3.0, figures.avg7!!, 1e-9)
        assertEquals(3.0, figures.avg30!!, 1e-9)
    }

    @Test
    fun `no check-in gives no figure`() {
        assertEquals(MoodFigures(null, null), LifeStatsMood.figures(emptyList(), today))
        assertEquals(MoodFigures(null, null), LifeStatsMood.figures(day(today.minusDays(45), 4), today))
        // A check-in ten days ago: a 30-day figure, no 7-day one.
        val tenDaysAgo = LifeStatsMood.figures(day(today.minusDays(10), 4), today)
        assertNull(tenDaysAgo.avg7)
        assertEquals(4.0, tenDaysAgo.avg30!!, 1e-9)
    }
}
