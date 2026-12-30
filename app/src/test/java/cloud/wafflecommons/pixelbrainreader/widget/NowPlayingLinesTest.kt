package cloud.wafflecommons.pixelbrainreader.widget

import cloud.wafflecommons.pixelbrainreader.data.games.AwardProgress
import cloud.wafflecommons.pixelbrainreader.data.games.GameFigures
import cloud.wafflecommons.pixelbrainreader.data.games.NowPlaying
import cloud.wafflecommons.pixelbrainreader.data.games.UpNext
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingLines
import cloud.wafflecommons.pixelbrainreader.widget.ui.NowPlayingLines.Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** What the Now playing widget writes (13.7, NP, the owner's A14). */
class NowPlayingLinesTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 12) // a Saturday
    private val start = ZonedDateTime.of(2026, 12, 12, 21, 5, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `a running session says since when, its build, what came before it, its awards and what is next`() {
        val running = NowPlaying.Running(
            "Ring of Ash", start, asking = false, cover = null, readOnly = false, build = "Bleed mage",
            figures = GameFigures(todayMinutes = 70, weekMinutes = 380, hours = 112.0, awards = AwardProgress(23, 51, AwardProgress.Kind.TROPHIES)),
            upNext = UpNext("Tin Orchard", null)
        )
        val lines = NowPlayingLines.of(running, today, zone)!!
        assertEquals("Now playing · since 21:05", lines.label)
        assertEquals("Ring of Ash", lines.title)
        assertEquals(start, lines.clockStart)
        assertEquals("Build: Bleed mage", lines.build)
        assertEquals("1 h 10 earlier today · 6 h 20 this week · 112 h played", lines.figures)
        assertEquals("🏆 23/51 trophies", lines.awards!!.text)
        assertEquals(23f / 51f, lines.awards!!.progress, 1e-6f)
        assertEquals("Tin Orchard", lines.upNext)
        assertEquals(listOf(Button.STOP), lines.buttons)
    }

    @Test
    fun `while Still playing is asked, the question leads and both answers show`() {
        val lines = NowPlayingLines.of(NowPlaying.Running("Ring of Ash", start, asking = true, cover = null, readOnly = false), today, zone)!!
        assertEquals("Still playing?", lines.label)
        assertTrue(lines.asking)
        assertEquals(listOf(Button.KEEP, Button.STOP), lines.buttons)
        // Nothing measured before this session: nothing more to say than the clock.
        assertNull(lines.figures)
        assertNull(lines.build)
    }

    @Test
    fun `a read-only device draws no button`() {
        assertEquals(emptyList<Button>(), NowPlayingLines.of(NowPlaying.Running("R", start, true, null, readOnly = true), today, zone)!!.buttons)
        assertEquals(emptyList<Button>(), NowPlayingLines.of(NowPlaying.Last("R", null, readOnly = true), today, zone)!!.buttons)
    }

    @Test
    fun `the game played last says which day, that day's play and its figures`() {
        val last = NowPlaying.Last(
            "Ring of Ash", null, readOnly = false,
            figures = GameFigures(weekMinutes = 155, hours = 12.5),
            lastDay = today.minusDays(4),
            lastDayMinutes = 155
        )
        val lines = NowPlayingLines.of(last, today, zone)!!
        assertEquals("Last played Tuesday · 2 h 35", lines.label)
        assertEquals("2 h 35 this week · 12 h played", lines.figures)
        assertNull(lines.clockStart)
        assertNull(lines.build)
        assertEquals(listOf(Button.START), lines.buttons)
    }

    @Test
    fun `a day reads today, yesterday, its weekday within the week, else its date`() {
        assertEquals("today", NowPlayingLines.dayWords(today, today))
        assertEquals("yesterday", NowPlayingLines.dayWords(today.minusDays(1), today))
        assertEquals("Sunday", NowPlayingLines.dayWords(today.minusDays(6), today))
        assertEquals("5 Dec", NowPlayingLines.dayWords(today.minusDays(7), today))
        assertEquals("12 Dec 2025", NowPlayingLines.dayWords(LocalDate.of(2025, 12, 12), today))
        // The week before the new year still reads by its weekdays.
        assertEquals("Tuesday", NowPlayingLines.dayWords(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 2)))
        assertEquals("Last played", NowPlayingLines.lastPlayed(null, 0, today))
        assertEquals("Last played today", NowPlayingLines.lastPlayed(today, 0, today))
        assertEquals("Last played yesterday · 45 min", NowPlayingLines.lastPlayed(today.minusDays(1), 45, today))
    }

    @Test
    fun `figures say no play time yet only for a game that isn't running`() {
        assertEquals("No play time yet", NowPlayingLines.figures(GameFigures(), running = false))
        assertNull(NowPlayingLines.figures(GameFigures(), running = true))
        assertEquals("45 min today", NowPlayingLines.figures(GameFigures(todayMinutes = 45), running = false))
        assertEquals("1.5 h played", NowPlayingLines.figures(GameFigures(hours = 1.5), running = true))
    }

    @Test
    fun `awards take the right noun, a share within 0 and 1, and need a total`() {
        assertEquals("🎖️ 1/1 achievement", NowPlayingLines.awards(AwardProgress(1, 1, AwardProgress.Kind.ACHIEVEMENTS))!!.text)
        val over = NowPlayingLines.awards(AwardProgress(3, 2, AwardProgress.Kind.TROPHIES))!!
        assertEquals("🏆 2/2 trophies", over.text)
        assertEquals(1f, over.progress, 0f)
        assertNull(NowPlayingLines.awards(AwardProgress(0, 0, AwardProgress.Kind.TROPHIES)))
        assertNull(NowPlayingLines.awards(null))
    }

    @Test
    fun `the empty widget has no lines`() {
        assertNull(NowPlayingLines.of(NowPlaying.Empty(false), today, zone))
    }
}
