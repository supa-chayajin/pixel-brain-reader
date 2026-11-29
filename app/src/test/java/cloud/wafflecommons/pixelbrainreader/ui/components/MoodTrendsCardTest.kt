package cloud.wafflecommons.pixelbrainreader.ui.components

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMarks
import cloud.wafflecommons.pixelbrainreader.ui.daily.DailyMoodPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** The 7-day mood line (13.5, MD15): gaps where a day has no check-in, a lone point in the middle. */
class MoodTrendsCardTest {

    private val monday = LocalDate.of(2026, 11, 23)

    /** One point a day from Monday; 0 = no check-in that day. */
    private fun week(vararg scores: Float): List<DailyMoodPoint> = scores.mapIndexed { index, score ->
        DailyMoodPoint(monday.plusDays(index.toLong()), score, if (score >= 1f) "🙂" else MoodMarks.NO_CHECK_IN)
    }

    @Test
    fun `a day without a check-in breaks the line`() {
        assertEquals(listOf(0..1, 3..4), moodTrendSegments(week(3f, 4f, 0f, 5f, 2f, 0f, 0f)))
        // Every day logged: one line.
        assertEquals(listOf(0..6), moodTrendSegments(week(3f, 4f, 4f, 5f, 2f, 1f, 3.5f)))
        // No day logged: no line, never a dive to 1.
        assertEquals(emptyList<IntRange>(), moodTrendSegments(week(0f, 0f, 0f)))
    }

    @Test
    fun `a lone day is a dot`() {
        val runs = moodTrendSegments(week(0f, 0f, 4f, 0f, 0f, 0f, 2f))

        assertEquals(listOf(2..2, 6..6), runs)
        // A run of one has no length: no path, only its dot.
        assertEquals(listOf(true, true), runs.map { it.first == it.last })
    }

    @Test
    fun `a single point sits in the middle`() {
        assertEquals(150f, moodTrendX(0, 1, 300f), 0.001f)
        // Seven points span the width, ends included.
        assertEquals(0f, moodTrendX(0, 7, 300f), 0.001f)
        assertEquals(150f, moodTrendX(3, 7, 300f), 0.001f)
        assertEquals(300f, moodTrendX(6, 7, 300f), 0.001f)
    }

    @Test
    fun `the summary names the days without a check-in`() {
        assertEquals(
            "Mood over 3 days: Monday 3.5, Tuesday no check-in, Wednesday 4.0",
            moodTrendSummary(week(3.5f, 0f, 4f), Locale.ENGLISH)
        )
        assertEquals("Mood over 1 day: Monday no check-in", moodTrendSummary(week(0f), Locale.ENGLISH))
    }
}
