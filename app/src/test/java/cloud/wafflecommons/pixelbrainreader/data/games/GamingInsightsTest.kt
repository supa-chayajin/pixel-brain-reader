package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Sleep and mood on gaming days (13.6, GV3): which days count, the pairing, the rule, the words. */
class GamingInsightsTest {

    private val first = LocalDate.of(2026, 11, 1)

    /**
     * [count] days from the 1st: [gaming] decides each day's play. Sleep is lower the night after a
     * gaming day (the night that ends the next day), mood higher on the gaming day itself.
     */
    private fun scenario(count: Int, gaming: (Int) -> Boolean): Triple<List<HealthInsights.Day>, Map<LocalDate, Int>, LocalDate> {
        val last = first.plusDays(count - 1L)
        val days = (0..count).map { i ->
            val date = first.plusDays(i.toLong())
            HealthInsights.Day(
                date = date,
                sleepMinutes = if (i == 0) 420.0 else if (gaming(i - 1)) 360.0 else 480.0,
                mood = if (i < count && gaming(i)) 4.0 else 2.0
            )
        }
        val minutes = (0 until count).filter(gaming).associate { first.plusDays(it.toLong()) to 45 }
        return Triple(days, minutes, last)
    }

    @Test
    fun `sleep pairs with the night after the play and mood with the same day`() {
        val (days, minutes, last) = scenario(14) { it % 2 == 0 }
        val (sleep, mood) = GamingInsights.of(days, minutes, first, emptySet(), first, last)
        assertEquals(GamingInsights.Outcome.SLEEP, sleep.outcome)
        assertEquals(14, sleep.n)
        assertEquals(7, sleep.gamingDays)
        assertEquals(7, sleep.otherDays)
        assertTrue(sleep.enoughDays)
        assertEquals(-1.0, sleep.rho!!, 1e-9)
        assertEquals(360.0, sleep.gamingMean!!, 1e-9)
        assertEquals(480.0, sleep.otherMean!!, 1e-9)
        assertEquals(GamingInsights.Outcome.MOOD, mood.outcome)
        assertEquals(1.0, mood.rho!!, 1e-9)
        assertEquals(4.0, mood.gamingMean!!, 1e-9)
        assertEquals(2.0, mood.otherMean!!, 1e-9)
    }

    @Test
    fun `30 minutes is a gaming day, 1 to 29 minutes is left out`() {
        val (days, minutes, last) = scenario(14) { it % 2 == 0 }
        val (sleep, _) = GamingInsights.of(days, minutes + (first to 30) + (first.plusDays(1) to 29), first, emptySet(), first, last)
        // The 2nd (29 minutes) is out: 13 days, 7 gaming, 6 others.
        assertEquals(13, sleep.n)
        assertEquals(7, sleep.gamingDays)
        assertEquals(6, sleep.otherDays)
    }

    @Test
    fun `below 14 days or 7 of a kind there is no rho and no means`() {
        val (days, minutes, last) = scenario(14) { it < 6 }
        val (sleep, mood) = GamingInsights.of(days, minutes, first, emptySet(), first, last)
        assertEquals(14, sleep.n)
        assertEquals(6, sleep.gamingDays)
        assertFalse(sleep.enoughDays)
        assertNull(sleep.rho)
        assertNull(sleep.gamingMean)
        assertNull(sleep.otherMean)
        assertNull(mood.rho)

        val (short, shortMinutes, shortLast) = scenario(13) { it % 2 == 0 }
        val (few, _) = GamingInsights.of(short, shortMinutes, first, emptySet(), first, shortLast)
        assertEquals(13, few.n)
        assertNull(few.rho)
    }

    @Test
    fun `days before the first record and days whose play is unknown are left out`() {
        val (days, minutes, last) = scenario(20) { it % 2 == 0 }
        // Recorded from the 5th; the 10th and 11th may hold undated play.
        val unknown = setOf(first.plusDays(9), first.plusDays(10))
        val (sleep, _) = GamingInsights.of(days, minutes, first.plusDays(4), unknown, first, last)
        assertEquals(14, sleep.n)
        assertEquals(7, sleep.gamingDays)
        assertEquals(7, sleep.otherDays)
        // Nothing ever recorded: no day counts.
        val (none, _) = GamingInsights.of(days, minutes, null, emptySet(), first, last)
        assertEquals(0, none.n)
        assertNull(none.rho)
    }

    @Test
    fun `a day without its measure is left out of that outcome only`() {
        val (days, minutes, last) = scenario(16) { it % 2 == 0 }
        // No mood on the 3rd: mood has one day fewer, sleep keeps it.
        val withoutMood = days.map { if (it.date == first.plusDays(2)) it.copy(mood = null) else it }
        val (sleep, mood) = GamingInsights.of(withoutMood, minutes, first, emptySet(), first, last)
        assertEquals(16, sleep.n)
        assertEquals(15, mood.n)
    }

    @Test
    fun `the words say how strongly and which way, of gaming days`() {
        assertEquals("No clear difference", GamingInsights.words(0.05))
        assertEquals("Weak · higher on gaming days", GamingInsights.words(0.2))
        assertEquals("Moderate · lower on gaming days", GamingInsights.words(-0.4))
        assertEquals("Strong · higher on gaming days", GamingInsights.words(0.7))
        assertEquals("Gaming → that night's sleep", GamingInsights.Outcome.SLEEP.label)
        assertEquals("Gaming → same-day mood", GamingInsights.Outcome.MOOD.label)
    }
}
