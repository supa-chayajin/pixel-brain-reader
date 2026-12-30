package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.sync.LastSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** What the Mood, Today and Sync tiles say (15.1's QT). */
class TileWordsTest {

    private fun mood(time: String, score: Int) = MoodEntry(time = time, score = score, label = "x", activities = emptyList())

    @Test
    fun `the day's last mood, its time alone when hidden`() {
        val today = listOf(mood("14:20", 4), mood("09:05", 1), mood("12:00", 2))
        assertEquals(TileLook("Good", "14:20"), TileWords.mood("Mood", today, MoodScoreWords.DEFAULT, hidden = false))
        assertEquals(TileLook("Mood", "Last at 14:20"), TileWords.mood("Mood", today, MoodScoreWords.DEFAULT, hidden = true))
        listOf(true, false).forEach { hidden ->
            assertEquals(TileLook("Mood", "None yet today"), TileWords.mood("Mood", emptyList(), MoodScoreWords.DEFAULT, hidden))
        }
    }

    @Test
    fun `what is left to tick, counted`() {
        fun said(habits: Int, tasks: Int, any: Boolean = true) = TileWords.today("Today", habits, tasks, any).line
        assertEquals("2 habits, 1 task left", said(2, 1))
        assertEquals("1 habit left", said(1, 0))
        assertEquals("3 tasks left", said(0, 3))
        assertEquals("All done", said(0, 0))
        assertEquals("Nothing to tick", said(0, 0, any = false))
    }

    private val zone = ZoneId.of("Europe/Paris")
    private val now = LocalDateTime.of(2026, 12, 30, 18, 0)
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun sync(syncing: Boolean = false, need: TileWords.SyncNeed? = null, last: LastSync? = null) =
        TileWords.sync("Sync", syncing, need, last, now, zone)

    @Test
    fun `the last sync, today by its hour and before by its day`() {
        assertEquals(TileLook("Sync", "Not synced yet"), sync())
        assertEquals(TileLook("Sync", "Synced 14:05"), sync(last = LastSync(true, at("2026-12-30T14:05:30"))))
        assertEquals(TileLook("Sync", "Synced 29 Dec"), sync(last = LastSync(true, at("2026-12-29T23:51:00"))))
        assertEquals(TileLook("Sync", "Failed 14:05"), sync(last = LastSync(false, at("2026-12-30T14:05:00"))))
    }

    @Test
    fun `a sync that runs, then what waits for the owner, go before the last one`() {
        val last = LastSync(true, at("2026-12-30T14:05:00"))
        assertEquals(TileLook("Sync", "Syncing…", TileLook.State.ON), sync(syncing = true, need = TileWords.SyncNeed.HELD, last = last))
        assertEquals("Conflict to settle", sync(need = TileWords.SyncNeed.CONFLICT, last = last).line)
        assertEquals("Held, to review", sync(need = TileWords.SyncNeed.HELD, last = last).line)
    }

    @Test
    fun `the last sync is read back as it was kept`() {
        listOf(LastSync(true, 1_800_000_000_000), LastSync(false, 0)).forEach { assertEquals(it, LastSync.decode(it.encode())) }
        listOf(null, "", "ok", "ok|", "ok|soon", "maybe|12", "|12").forEach { assertNull("\"$it\"", LastSync.decode(it)) }
    }
}
