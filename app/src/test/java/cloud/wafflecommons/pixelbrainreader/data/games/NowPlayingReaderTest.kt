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
import java.time.ZoneId

/** What the Now playing widget shows (13.6, GV4). */
class NowPlayingReaderTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val ring = GamePage("30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md", "Ring of Ash", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null)
    private val start = 1_794_686_400_000L
    private val cover = mockk<Bitmap>()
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
        coEvery { allSessions() } returns emptyList()
        every { resolver(any(), any()) } returns { record: GameSessionRecord -> if (record.page == ring.path || record.titleId == "PPSA1") ring else null }
    }
    private val pictureSource: GamePictureSource = mockk {
        coEvery { artFor(any<GamePage>()) } answers { GameArtRules.initialsOnly(firstArg<GamePage>().title) }
    }
    private val notificationPicture: GameNotificationPicture = mockk {
        coEvery { largeIcon(any(), NowPlayingReader.COVER_PX) } returns cover
    }
    private val reader = NowPlayingReader(controller, games, pictureSource, notificationPicture)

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
        val running = reader.read(zone) as NowPlaying.Running
        assertEquals("Ring of Ash", running.title)
        assertEquals(start, running.startMillis)
        assertSame(cover, running.cover)
        assertEquals(false, running.asking)
        assertEquals(false, running.readOnly)

        coEvery { games.page(ring.path) } returns null
        assertEquals("Ring of Ash", (reader.read(zone) as NowPlaying.Running).title)
        coEvery { controller.current() } returns RunningGame(start, "30_Areas/Games/Tin_Orchard/Tin_Orchard.md")
        assertEquals("Tin Orchard", (reader.read(zone) as NowPlaying.Running).title)
    }

    @Test
    fun `it is asking only for this session's question`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        check.value = SessionCheck(start, start + 3 * 3_600_000L, askedAt = start + 3 * 3_600_000L)
        assertEquals(true, (reader.read(zone) as NowPlaying.Running).asking)
        // Not asked yet, or another session's question.
        check.value = SessionCheck(start, start + 3 * 3_600_000L)
        assertEquals(false, (reader.read(zone) as NowPlaying.Running).asking)
        check.value = SessionCheck(start - 60_000L, start, askedAt = start)
        assertEquals(false, (reader.read(zone) as NowPlaying.Running).asking)
    }

    @Test
    fun `the game played last shows its hours, measured or typed`() = runTest {
        coEvery { controller.defaultPage(zone) } returns ring
        // Typed: the sessions' days.
        coEvery { games.allSessions() } returns listOf(
            GameSessionRecord("m1", "2026-11-28", "21:00", 90, GameSessionRecord.SOURCE_MANUAL, page = ring.path),
            GameSessionRecord("m2", "2026-11-29", "20:00", 30, GameSessionRecord.SOURCE_MANUAL, page = ring.path),
            GameSessionRecord("m3", "2026-11-29", "22:00", 600, GameSessionRecord.SOURCE_MANUAL, page = "30_Areas/Games/Other/Other.md")
        )
        val typed = reader.read(zone) as NowPlaying.Last
        assertEquals("Ring of Ash", typed.title)
        assertEquals(2.0, typed.hours!!, 1e-9)
        assertSame(cover, typed.cover)
        // Measured: PlayStation's time wins.
        coEvery { games.snapshot() } returns PsnSnapshot("x", listOf(PsnTitleState("PPSA1", "RING OF ASH", playSeconds = 45_000L)))
        assertEquals(12.5, (reader.read(zone) as NowPlaying.Last).hours!!, 1e-9)
        // Nothing at all.
        coEvery { games.snapshot() } returns null
        coEvery { games.allSessions() } returns emptyList()
        assertNull((reader.read(zone) as NowPlaying.Last).hours)
    }

    @Test
    fun `no game page shows the empty widget, and the read-only flag rides along`() = runTest {
        assertEquals(NowPlaying.Empty(false), reader.read(zone))
        VaultWriteGate.readOnly = true
        coEvery { controller.defaultPage(zone) } returns ring
        assertEquals(true, reader.read(zone).readOnly)
        coEvery { controller.defaultPage(zone) } throws IllegalStateException("unreadable")
        assertEquals(NowPlaying.Empty(true), reader.read(zone))
    }

    @Test
    fun `a cover that fails gives none`() = runTest {
        coEvery { controller.current() } returns RunningGame(start, ring.path)
        coEvery { notificationPicture.largeIcon(any(), any()) } throws IllegalStateException("no picture")
        assertNull((reader.read(zone) as NowPlaying.Running).cover)
        coEvery { pictureSource.artFor(any<GamePage>()) } throws IllegalStateException("no art")
        assertNull((reader.read(zone) as NowPlaying.Running).cover)
    }
}
