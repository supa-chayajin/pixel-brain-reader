package cloud.wafflecommons.pixelbrainreader.ui.wrapped

import cloud.wafflecommons.pixelbrainreader.data.wrapped.Wrapped
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** What Wrapped shows under screen-share safe (13.5, MD18 and the owner's answer 5). */
class WrappedVisibilityTest {

    private val opening = Wrapped.Card.Opening(2026, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 11, 29))
    private val notes = Wrapped.Card.Notes(created = 12, edited = 30, topFolders = emptyList(), workNotes = 0)
    private val mood = Wrapped.Card.Mood(average = 3.6, days = 40, bestMonth = YearMonth.of(2026, 6), bestMonthAverage = 4.1)
    private val habits = Wrapped.Card.Habits(checkIns = 90, habitsKept = 3, bestStreak = null)
    private val body = Wrapped.Card.Body(sleepMinutes = 420.0, nights = 50, steps = 8000.0, stepDays = 60, bestSteps = null)
    private val games = Wrapped.Card.Games(minutes = 600, sessions = 9, top = Wrapped.Count("Glass Tower", 300))
    private val cards = listOf(opening, notes, mood, habits, body, games, Wrapped.Card.Closing)

    @Test
    fun `screen-share safe leaves the mood and the sleep and steps cards out and keeps the others`() {
        assertEquals(listOf(opening, notes, habits, games, Wrapped.Card.Closing), WrappedVisibility.shown(cards, hideHealth = true))
        // Off, every card shows, in Wrapped's order.
        assertEquals(cards, WrappedVisibility.shown(cards, hideHealth = false))
    }

    @Test
    fun `screen-share safe leaves the places card out too`() {
        val places = Wrapped.Card.Places(days = 6, cities = 2, top = listOf(Wrapped.Count("Tokyo", 4), Wrapped.Count("Paris", 2)))
        val withPlaces = listOf(opening, body, places, games, Wrapped.Card.Closing)

        assertEquals(listOf(opening, games, Wrapped.Card.Closing), WrappedVisibility.shown(withPlaces, hideHealth = true, hidePlaces = true))
        assertEquals(withPlaces, WrappedVisibility.shown(withPlaces, hideHealth = false, hidePlaces = false))
    }
}
