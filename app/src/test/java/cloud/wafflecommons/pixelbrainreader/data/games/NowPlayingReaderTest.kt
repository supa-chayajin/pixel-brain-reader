package cloud.wafflecommons.pixelbrainreader.data.games

import android.graphics.Bitmap
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GameNotificationPicture
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** What the Now playing widget shows (13.6, GV4; 13.7, NP: the figures, the awards, Up next). */
class NowPlayingReaderTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 12) // a Saturday: the week began on Monday the 7th
    private val ring = GamePage("30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md", "Ring of Ash", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null)
    private val tin = GamePage("30_Areas/Games/Tin_Orchard/Tin_Orchard.md", "Tin Orchard", emptyList(), GameTemplate.OTHER, GameState.NEXT, null, null)
    private val amber = GamePage("30_Areas/Games/Amber_Coast/Amber_Coast.md", "Amber Coast", emptyList(), GameTemplate.OTHER, GameState.NEXT, null, null)
    private val start = 1_794_686_400_000L
    private val cover = mockk<Bitmap>()
    private val small = mockk<Bitmap>()
    private val check = MutableStateFlow<SessionCheck?>(null)

    private val controller: GameSessionController = mockk {
        coEvery { current() } returns null
        every { runningCheck } returns check
        coEvery { defaultPage(any()) } returns null
    }
    private val games: GamesRepository = mockk {
        coEvery { page(any()) } returns null
        coEvery { pages() } returns listOf(ring)
        coEvery { links() } returns GameLinks(links = mapOf("PPSA1" to ring.path))
        coEvery { snapshot() } returns null
        coEvery { xboxSnapshot() } returns null
        coEvery { steamSnapshot() } returns null
        coEvery { allSessions() } returns emptyList()
        coEvery { trophySet(any()) } returns null
        coEvery { achievementSet(any(), any()) } returns null
        every { resolver(any(), any()) } returns { record: GameSessionRecord -> if (record.page == ring.path || record.titleId == "PPSA1") ring else null }
    }
    private val pictureSource: GamePictureSource = mockk {
        coEvery { artFor(any<GamePage>()) } answers { GameArtRules.initialsOnly(firstArg<GamePage>().title) }
    }
    private val notificationPicture: GameNotificationPicture = mockk {
        coEvery { largeIcon(any(), NowPlayingReader.COVER_PX) } returns cover
        coEvery { largeIcon(any(), NowPlayingReader.UP_NEXT_PX) } returns small
    }
    private val reader = NowPlayingReader(controller, games, pictureSource, notificationPicture)

    private fun manual(id: String, date: String, minutes: Int, page: String = ring.path) =
        GameSessionRecord(id, date, "20:00", minutes, GameSessionRecord.SOURCE_MANUAL, page = page)

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `a running session shows its page's title, else its file name, and its start`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        coEvery { games.page(ring.path) } returns ring
        val running = reader.read(zone, today) as NowPlaying.Running
        assertEquals("Ring of Ash", running.title)
        assertEquals(start, running.startMillis)
        assertSame(cover, running.cover)
        assertEquals(false, running.asking)
        assertEquals(false, running.readOnly)

        coEvery { games.page(ring.path) } returns null
        assertEquals("Ring of Ash", (reader.read(zone, today) as NowPlaying.Running).title)
        coEvery { controller.current() } returns RunningGame(start, "30_Areas/Games/Tin_Orchard/Tin_Orchard.md")
        assertEquals("Tin Orchard", (reader.read(zone, today) as NowPlaying.Running).title)
    }

    @Test
    fun `it is asking only for this session's question`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        check.value = SessionCheck(start, start + 3 * 3_600_000L, askedAt = start + 3 * 3_600_000L)
        assertEquals(true, (reader.read(zone, today) as NowPlaying.Running).asking)
        // Not asked yet, or another session's question.
        check.value = SessionCheck(start, start + 3 * 3_600_000L)
        assertEquals(false, (reader.read(zone, today) as NowPlaying.Running).asking)
        check.value = SessionCheck(start - 60_000L, start, askedAt = start)
        assertEquals(false, (reader.read(zone, today) as NowPlaying.Running).asking)
    }

    @Test
    fun `the game played last shows its hours, measured or typed`() = runTest {
        coEvery { controller.defaultPage(zone) } returns ring
        // Typed: the sessions' days.
        coEvery { games.allSessions() } returns listOf(
            manual("m1", "2026-11-28", 90),
            manual("m2", "2026-11-29", 30),
            manual("m3", "2026-11-29", 600, page = "30_Areas/Games/Other/Other.md")
        )
        val typed = reader.read(zone, today) as NowPlaying.Last
        assertEquals("Ring of Ash", typed.title)
        assertEquals(2.0, typed.figures.hours!!, 1e-9)
        assertSame(cover, typed.cover)
        // Measured: PlayStation's time wins.
        coEvery { games.snapshot() } returns PsnSnapshot("x", listOf(PsnTitleState("PPSA1", "RING OF ASH", playSeconds = 45_000L)))
        assertEquals(12.5, (reader.read(zone, today) as NowPlaying.Last).figures.hours!!, 1e-9)
        // Steam's added to it (15.1).
        coEvery { games.links() } returns GameLinks(links = mapOf("PPSA1" to ring.path)).linkConsole(GameConsole.STEAM, "1001", ring.path)
        coEvery { games.steamSnapshot() } returns SteamSnapshot(titles = listOf(SteamTitleState("1001", "Ring of Ash", minutesPlayed = 90)))
        assertEquals(14.0, (reader.read(zone, today) as NowPlaying.Last).figures.hours!!, 1e-9)
        coEvery { games.steamSnapshot() } returns null
        // Nothing at all.
        coEvery { games.snapshot() } returns null
        coEvery { games.allSessions() } returns emptyList()
        val none = reader.read(zone, today) as NowPlaying.Last
        assertNull(none.figures.hours)
        assertNull(none.lastDay)
        assertEquals(0, none.lastDayMinutes)
    }

    @Test
    fun `today and this week count the game's days from Monday, and its last day says how long`() = runTest {
        coEvery { controller.defaultPage(zone) } returns ring
        coEvery { games.allSessions() } returns listOf(
            manual("a", "2026-12-12", 30),
            manual("b", "2026-12-08", 60),
            manual("c", "2026-12-06", 90), // last week's Sunday
            manual("d", "2026-12-12", 45, page = "30_Areas/Games/Other/Other.md")
        )
        val last = reader.read(zone, today) as NowPlaying.Last
        assertEquals(30, last.figures.todayMinutes)
        assertEquals(90, last.figures.weekMinutes)
        assertEquals(3.0, last.figures.hours!!, 1e-9)
        assertEquals(today, last.lastDay)
        assertEquals(30, last.lastDayMinutes)
    }

    @Test
    fun `a running session's figures leave it out, and its build is trimmed`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        coEvery { games.page(ring.path) } returns ring.copy(build = "  Bleed mage ")
        coEvery { games.allSessions() } returns listOf(manual("a", "2026-12-12", 30), manual("b", "2026-12-07", 20))
        val running = reader.read(zone, today) as NowPlaying.Running
        assertEquals("Bleed mage", running.build)
        assertEquals(30, running.figures.todayMinutes)
        assertEquals(50, running.figures.weekMinutes)
        coEvery { games.page(ring.path) } returns ring.copy(build = "   ")
        assertNull((reader.read(zone, today) as NowPlaying.Running).build)
    }

    @Test
    fun `awards count every PlayStation list, else the linked Xbox achievements`() = runTest {
        coEvery { controller.defaultPage(zone) } returns ring
        coEvery { games.snapshot() } returns PsnSnapshot("x", listOf(PsnTitleState("PPSA1", "RING OF ASH", trophySet = "NPWR1")))
        coEvery { games.trophySet("NPWR1") } returns TrophySetFile(
            "NPWR1", "trophy",
            trophies = listOf(TrophyRecord(1, earnedAt = "2026-12-01T20:00:00Z"), TrophyRecord(2), TrophyRecord(3, earnedAt = "2026-12-02T20:00:00Z"))
        )
        assertEquals(AwardProgress(2, 3, AwardProgress.Kind.TROPHIES), (reader.read(zone, today) as NowPlaying.Last).figures.awards)

        // No trophy file: the Xbox titles linked to the page.
        coEvery { games.trophySet("NPWR1") } returns null
        coEvery { games.links() } returns GameLinks(links = mapOf("PPSA1" to ring.path), xbox = ConsoleLinks(links = mapOf("1234" to ring.path)))
        coEvery { games.achievementSet(GameConsole.XBOX, "1234") } returns AchievementSetFile(
            "1234",
            achievements = listOf(AchievementRecord("a", earnedAt = "2026-12-01T20:00:00Z"), AchievementRecord("b"))
        )
        assertEquals(AwardProgress(1, 2, AwardProgress.Kind.ACHIEVEMENTS), (reader.read(zone, today) as NowPlaying.Last).figures.awards)

        // Steam's count with them (15.1).
        coEvery { games.links() } returns GameLinks(xbox = ConsoleLinks(links = mapOf("1234" to ring.path)), steam = ConsoleLinks(links = mapOf("1001" to ring.path)))
        coEvery { games.achievementSet(GameConsole.STEAM, "1001") } returns AchievementSetFile(
            "1001", achievements = listOf(AchievementRecord("ACH_A", earnedAt = "2026-12-01T20:00:00Z"), AchievementRecord("ACH_B", earnedAt = "2026-12-02T20:00:00Z"))
        )
        assertEquals(AwardProgress(3, 4, AwardProgress.Kind.ACHIEVEMENTS), (reader.read(zone, today) as NowPlaying.Last).figures.awards)

        // A file that can't be read leaves the awards out, never the widget.
        coEvery { games.achievementSet(GameConsole.XBOX, "1234") } throws IllegalStateException("unreadable")
        val last = reader.read(zone, today) as NowPlaying.Last
        assertNull(last.figures.awards)
        assertEquals("Ring of Ash", last.title)
    }

    @Test
    fun `up next is the Next group's first game in the tab's order, never the one shown`() = runTest {
        coEvery { games.pages() } returns listOf(ring, tin, amber)
        coEvery { controller.defaultPage(zone) } returns ring
        val last = reader.read(zone, today) as NowPlaying.Last
        assertEquals("Amber Coast", last.upNext!!.title)
        assertSame(small, last.upNext!!.cover)
        // The game shown is itself next: the one after it.
        coEvery { controller.defaultPage(zone) } returns amber
        assertEquals("Tin Orchard", (reader.read(zone, today) as NowPlaying.Last).upNext!!.title)
        // Nothing next.
        coEvery { games.pages() } returns listOf(ring)
        coEvery { controller.defaultPage(zone) } returns ring
        assertNull((reader.read(zone, today) as NowPlaying.Last).upNext)
    }

    @Test
    fun `no game page shows the empty widget, and the read-only flag rides along`() = runTest {
        assertEquals(NowPlaying.Empty(false), reader.read(zone, today))
        VaultWriteGate.readOnly = true
        coEvery { controller.defaultPage(zone) } returns ring
        assertEquals(true, reader.read(zone, today).readOnly)
        coEvery { controller.defaultPage(zone) } throws IllegalStateException("unreadable")
        assertEquals(NowPlaying.Empty(true), reader.read(zone, today))
    }

    @Test
    fun `a cover that fails gives none`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        coEvery { notificationPicture.largeIcon(any(), any()) } throws IllegalStateException("no picture")
        assertNull((reader.read(zone, today) as NowPlaying.Running).cover)
        coEvery { pictureSource.artFor(any<GamePage>()) } throws IllegalStateException("no art")
        assertNull((reader.read(zone, today) as NowPlaying.Running).cover)
    }
}
