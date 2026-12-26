package cloud.wafflecommons.pixelbrainreader.wear.mood

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LastMoodTest {

    private val today: LocalDate = LocalDate.parse(TileFixtures.DAY)
    private val state = TileFixtures.state(mood = TileFixtures.mood)

    private fun last(state: WatchState? = this.state, pending: List<WatchAction> = emptyList(), day: LocalDate = today) =
        LastMood.of(state, day, pending, TileFixtures.zone)

    @Test
    fun `the phone's last check-in of today`() {
        assertEquals(LastMood(4, "🙂", "09:20", "Good", MoodVocabulary.of(state).quadrantLabel("calm"), waiting = false, count = 2), last())
        // Yesterday's is not today's.
        assertNull(last(day = today.plusDays(1)))
        assertNull(last(null))
    }

    @Test
    fun `one made here goes first while it waits, the newest of them, counted`() {
        val first = WatchAction.LogMood("a", TileFixtures.at(9, 50), score = 2)
        val second = WatchAction.LogMood("b", TileFixtures.at(10, 0), score = 5)
        val mood = last(pending = listOf(second, first))!!

        assertEquals("🤩", mood.face)
        assertEquals("10:00", mood.time)
        assertEquals("Great", mood.said)
        assertEquals(true, mood.waiting)
        assertEquals(4, mood.count)
    }

    @Test
    fun `a check-in of another day, or a score that isn't one, never counts`() {
        val yesterday = WatchAction.LogMood("a", TileFixtures.at(23, 50, day = 16), score = 2)
        val wrong = WatchAction.LogMood("b", TileFixtures.at(9, 50), score = 9)

        assertEquals("09:20", last(pending = listOf(yesterday, wrong))?.time)
        assertEquals(2, last(pending = listOf(yesterday, wrong))?.count)
    }

    @Test
    fun `without the owner's words, the score says it`() {
        assertEquals("4 out of 5", last(state.copy(mood = WatchMood(today = TileFixtures.mood.today)))?.said)
    }
}
