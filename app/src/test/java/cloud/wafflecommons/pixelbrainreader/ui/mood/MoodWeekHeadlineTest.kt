package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.Comparison
import cloud.wafflecommons.pixelbrainreader.data.mood.WeekPattern
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** "This week" card's headline (13.5, §3.5): it names the side that is short. */
class MoodWeekHeadlineTest {

    private val saturday = LocalDate.of(2026, 11, 28)

    private fun week(daysThis: Int, daysLast: Int, lastDay: LocalDate? = saturday, comparison: Comparison? = null) =
        WeekPattern(
            thisWeek = if (daysThis > 0) 3.5 else null,
            lastWeek = if (daysLast > 0) 3.0 else null,
            daysThis = daysThis,
            daysLast = daysLast,
            lastDay = lastDay,
            comparison = comparison,
            usualMove = null
        )

    @Test
    fun `a week after a sparse one says it is last week that can't be compared`() {
        assertEquals("Can't compare yet: last week has 2 days on these weekdays", MoodText.weekHeadline(week(daysThis = 6, daysLast = 2)))
        assertEquals("Can't compare yet: last week has 1 day on these weekdays", MoodText.weekHeadline(week(daysThis = 4, daysLast = 1)))
    }

    @Test
    fun `a short week counts its own days`() {
        assertEquals("Too early to tell: 3 days so far", MoodText.weekHeadline(week(daysThis = 3, daysLast = 5)))
        assertEquals("Too early to tell: 1 day so far", MoodText.weekHeadline(week(daysThis = 1, daysLast = 1)))
        assertEquals("Too early to tell: the week has just started", MoodText.weekHeadline(week(daysThis = 0, daysLast = 0, lastDay = null)))
    }

    @Test
    fun `both sides long enough read the verdict`() {
        val higher = Comparison(n = 5, nOther = 5, difference = 1.0, low = 0.5, high = 1.5, exactP = 0.01)
        assertEquals("Higher than last week", MoodText.weekHeadline(week(daysThis = 5, daysLast = 5, comparison = higher)))
        val holdsZero = Comparison(n = 5, nOther = 5, difference = 0.3, low = -0.2, high = 0.8, exactP = 0.4)
        assertEquals("Can't tell from last week", MoodText.weekHeadline(week(daysThis = 5, daysLast = 5, comparison = holdsZero)))
    }
}
