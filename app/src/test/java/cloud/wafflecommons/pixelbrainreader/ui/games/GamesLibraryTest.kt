package cloud.wafflecommons.pixelbrainreader.ui.games

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.ArtSource
import cloud.wafflecommons.pixelbrainreader.data.games.ConsoleLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameGroup
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GuideKind
import cloud.wafflecommons.pixelbrainreader.data.games.GuideNote
import cloud.wafflecommons.pixelbrainreader.data.games.LeftPlatform
import cloud.wafflecommons.pixelbrainreader.data.games.LinksRead
import cloud.wafflecommons.pixelbrainreader.data.games.PsnSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.PsnTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.WaitingPage
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.SessionCheck
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.XboxSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.XboxTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnAccount
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnException
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnStatus
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnSync
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccount
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamException
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamStatus
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamSync
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxAccount
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxException
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxStatus
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxSync
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Games tab's library with both consoles (13.3, XB-E) and Steam (15.1): rows, hours, achievements and the folds;
 * 13.4: the pictures, the "looks like" offer, the Hidden folds, every month's typed hours, the typed
 * sessions of a page that's gone, and the console lines' words (pure).
 */
class GamesLibraryTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 11, 27)

    private val ring = GamePage(
        "30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md", "Ring of Ash", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null
    )
    private val bricks = GamePage(
        "30_Areas/Games/Brick_Wars/Brick_Wars.md", "Brick Wars", emptyList(), GameTemplate.COLLECTATHON, GameState.BACKLOG, null, null,
        playedBefore = 3.0
    )
    private val glass = GamePage(
        "30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.OTHER, GameState.PLAYING, null, null
    )
    private val orchard = GamePage(
        "30_Areas/Games/Tin_Orchard/Tin_Orchard.md", "Tin Orchard", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null
    )

    private fun psn(
        id: String,
        name: String,
        seconds: Long,
        lastPlayed: String? = null,
        progress: Int? = null,
        imageUrl: String? = null
    ) = PsnTitleState(titleId = id, name = name, playSeconds = seconds, lastPlayed = lastPlayed, progress = progress, imageUrl = imageUrl)

    private fun xbox(
        id: String,
        name: String,
        minutes: Long?,
        lastPlayed: String? = null,
        earned: Int? = null,
        total: Int? = null,
        progress: Int? = null,
        imageUrl: String? = null
    ) = XboxTitleState(
        titleId = id,
        name = name,
        minutesPlayed = minutes,
        lastPlayed = lastPlayed,
        currentAchievements = earned,
        totalAchievements = total,
        progress = progress,
        imageUrl = imageUrl
    )

    private fun steam(id: String, name: String, minutes: Long, lastPlayed: String? = null, earned: Int? = null, total: Int? = null, imageUrl: String? = null) =
        SteamTitleState(titleId = id, name = name, minutesPlayed = minutes, lastPlayed = lastPlayed, earned = earned, total = total, imageUrl = imageUrl)

    private fun row(
        page: GamePage,
        psn: List<PsnTitleState> = emptyList(),
        xbox: List<XboxTitleState> = emptyList(),
        sessionMinutes: Int = 0,
        steam: List<SteamTitleState> = emptyList()
    ) = GamesLibrary.row(page, psn, xbox, sessionMinutes, playedDays = emptyList(), zone = zone, steam = steam)

    private fun manual(id: String, date: String, start: String, minutes: Int, page: String) =
        GameSessionRecord(id = id, date = date, start = start, minutes = minutes, source = GameSessionRecord.SOURCE_MANUAL, page = page)

    /** One load's build, with the repository's resolver rule for a session: its own page, else its title's link. */
    private fun build(
        pages: List<GamePage>,
        sessions: List<GameSessionRecord> = emptyList(),
        psn: PsnSnapshot? = null,
        xbox: XboxSnapshot? = null,
        links: LinksRead = LinksRead(GameLinks(), readable = true),
        covers: Map<String, File> = emptyMap(),
        running: RunningGame? = null
    ) = GamesLibrary.build(
        pages = pages,
        psn = psn,
        xbox = xbox,
        links = links,
        sessions = sessions,
        resolve = { record -> pages.firstOrNull { it.path == links.links.pageFor(record) } },
        today = today,
        zone = zone,
        covers = covers,
        running = running
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    // --- Rows ---------------------------------------------------------------------------------------

    @Test
    fun `hours add both consoles`() {
        // 2 h on PlayStation, 90 min on Xbox: the measured totals add up, the sessions don't count on top.
        val measured = row(ring, psn = listOf(psn("PPSA00001_00", "Ring of Ash", 7_200)), xbox = listOf(xbox("1915865634", "Ring of Ash", 90)), sessionMinutes = 45)
        assertEquals(3.5, measured.hours!!, 1e-9)

        // An Xbox title alone measures too.
        assertEquals(1.5, row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 90))).hours!!, 1e-9)

        // Neither console measures: the typed hours plus the sessions (XB3).
        val typed = row(bricks, xbox = listOf(xbox("1234567890", "Brick Wars", null)), sessionMinutes = 60)
        assertEquals(4.0, typed.hours!!, 1e-9)

        // Nothing measured nor typed: no hours.
        assertNull(row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", null))).hours)
    }

    @Test
    fun `Steam's hours, achievements, picture and last day count like the consoles' (15-1)`() {
        val both = row(
            ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 90, "2026-11-20T20:00:00Z", earned = 1, total = 10)), sessionMinutes = 45,
            steam = listOf(steam("1001", "Ring of Ash", 30, "2026-11-22T20:00:00Z", earned = 3, total = 4, imageUrl = STEAM_URL))
        )
        assertEquals(2.0, both.hours!!, 1e-9)
        assertEquals(75, both.achievementPercent)
        assertEquals(LocalDate.of(2026, 11, 22), both.lastPlayed)
        assertEquals(LocalDateTime.of(2026, 11, 22, 21, 0), both.lastPlayedAt)
        assertEquals(STEAM_URL, both.art.consoleUrl)
        // Never opened there: the typed hours stay, and nothing is earned yet.
        val typed = row(bricks, sessionMinutes = 60, steam = listOf(steam("1002", "Brick Wars", 0)))
        assertEquals(4.0, typed.hours!!, 1e-9)
        assertNull(typed.achievementPercent)
        assertNull(typed.lastPlayed)
    }

    @Test
    fun `the achievement percent comes from the file's total, else titlehub's progress`() {
        // The snapshot's total is the achievements file's: 22 of 50.
        assertEquals(44, row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 100, earned = 22, total = 50, progress = 10))).achievementPercent)
        // No file read yet (titlehub's own total reads 0 for an Xbox One title): titlehub's progress.
        assertEquals(34, row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 100, earned = 22, total = null, progress = 34))).achievementPercent)
        assertEquals(34, row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 100, earned = 22, total = 0, progress = 34))).achievementPercent)
        // A page holding two Xbox titles (a 360 version beside the One one) shows the best.
        val two = row(
            ring,
            xbox = listOf(
                xbox("1915865634", "Ring of Ash", 100, earned = 5, total = 50),
                xbox("1234567890", "Ring of Ash (360)", 10, earned = 10, total = 20)
            )
        )
        assertEquals(50, two.achievementPercent)
        // Without an Xbox title: no achievements, PlayStation's trophies as before.
        val psnOnly = row(ring, psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, progress = 80)))
        assertNull(psnOnly.achievementPercent)
        assertEquals(80, psnOnly.trophyPercent)
        // An Xbox title without any figure: none.
        assertNull(row(ring, xbox = listOf(xbox("1915865634", "Ring of Ash", 100))).achievementPercent)
    }

    @Test
    fun `the icon is PlayStation's, else Xbox's`() {
        val both = row(
            ring,
            psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, imageUrl = PSN_URL)),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, imageUrl = XBOX_URL))
        )
        assertEquals(PSN_URL, both.art.consoleUrl)
        assertEquals(ArtSource.PSN, both.art.source)

        // PlayStation has none: Xbox's, its http address read as https on Microsoft's host (never http).
        val xboxOnly = row(
            ring,
            psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600)),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, imageUrl = "http://store-images.s-microsoft.com/image/apps.1.ring"))
        )
        assertEquals("https://store-images.s-microsoft.com/image/apps.1.ring", xboxOnly.art.consoleUrl)
        assertEquals(ArtSource.XBOX, xboxOnly.art.source)

        // A host outside the consoles' is no picture: the initials, in the game's own shape and tone.
        val foreign = row(ring, psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, imageUrl = "https://psn.example.com/ring.png")))
        assertNull(foreign.art.consoleUrl)
        assertNull(foreign.art.source)
        // The first letters of the first two words (GameArtRules.initials): "Ring of Ash" is RO.
        assertEquals("RO", row(ring).art.initials)
        assertEquals(ring.title, row(ring).art.key)
    }

    @Test
    fun `the owner's picture wins in a row`() {
        val cover = File("vault/30_Areas/Games/Glass_Tower/Glass_Tower (cover).jpg")
        val own = GamesLibrary.row(
            glass,
            psn = listOf(psn("PPSA00001_00", "Glass Tower", 3_600, imageUrl = PSN_URL)),
            xbox = listOf(xbox("1915865634", "Glass Tower", 60, imageUrl = XBOX_URL)),
            sessionMinutes = 0,
            playedDays = emptyList(),
            zone = zone,
            ownCover = cover,
            ownCoverStamp = 42L
        )
        assertEquals(ArtSource.OWN, own.art.source)
        assertEquals(cover, own.art.ownFile)
        assertNull(own.art.consoleUrl)
        // Its last change rides along: a picture replaced at the same path loads again.
        assertEquals(42L, own.art.ownFileStamp)

        // Through a load: the page's own cover file, by path.
        val loaded = build(pages = listOf(glass, orchard), covers = mapOf(glass.path to cover))
        assertEquals(cover, loaded.rows.first { it.page == glass }.art.ownFile)
        assertNull(loaded.rows.first { it.page == orchard }.art.ownFile)
    }

    @Test
    fun `last played is the latest of both consoles and the sessions`() {
        val consoles = row(
            ring,
            psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, lastPlayed = "2026-11-20T20:00:00Z")),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, lastPlayed = "2026-11-26T23:30:00Z"))
        )
        // 23:30 UTC is past midnight in Paris: the 27th.
        assertEquals(LocalDate.of(2026, 11, 27), consoles.lastPlayed)

        val withSessions = GamesLibrary.row(
            ring,
            psn = emptyList(),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, lastPlayed = "2026-11-20T20:00:00Z")),
            sessionMinutes = 30,
            playedDays = listOf(LocalDate.of(2026, 11, 22)),
            zone = zone
        )
        assertEquals(LocalDate.of(2026, 11, 22), withSessions.lastPlayed)
    }

    @Test
    fun `hours count every month's typed sessions`() {
        // A game only the owner tracks: a session more than a year ago still counts (13.4, not the last 365 days).
        val sessions = listOf(
            manual("manual:1741978800000:aaaaaaaa", "2025-03-14", "20:00", 90, glass.path),
            manual("manual:1795723200000:aaaaaaaa", "2026-11-20", "21:00", 30, glass.path)
        )
        val view = build(pages = listOf(glass), sessions = sessions)

        val row = view.rows.single()
        assertEquals(2.0, row.hours!!, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 20), row.lastPlayed)
        assertEquals(listOf(row), view.groups[GameGroup.PLAYING])
    }

    @Test
    fun `typed sessions of a page that's gone are listed for linking`() {
        // Tin Orchard's page was renamed on the desktop: its typed sessions keep the old path.
        val gone = "30_Areas/Games/Tin_Orchard_Old/Tin_Orchard_Old.md"
        val view = build(pages = listOf(glass), sessions = listOf(manual("manual:1:bbbbbbbb", "2026-11-25", "20:00", 120, gone)))

        assertEquals(listOf(gone), view.orphans.map { it.oldPath })
        assertEquals("Tin Orchard Old", view.orphans.single().name)
        assertEquals(120, view.orphans.single().minutes)
        // They count nowhere else: no page has them.
        assertNull(view.rows.single().hours)
    }

    @Test
    fun `the game played last comes from what the load read`() {
        val sessions = listOf(
            manual("manual:1:cccccccc", "2026-11-20", "20:00", 60, glass.path),
            manual("manual:2:dddddddd", "2026-11-26", "21:00", 45, orchard.path)
        )
        assertEquals(orchard.path, build(pages = listOf(glass, orchard), sessions = sessions).lastPlayedPath)

        // Older than the tile's window (GameSessionController.defaultPage's 60 days): the first game being played.
        val old = listOf(manual("manual:3:dddddddd", "2026-08-01", "21:00", 45, orchard.path))
        assertEquals(glass.path, build(pages = listOf(glass, orchard), sessions = old).lastPlayedPath)

        // A console's last played time counts as well.
        val psnSnapshot = PsnSnapshot(titles = listOf(psn("PPSA00001_00", "Tin Orchard", 600, lastPlayed = "2026-11-27T19:00:00Z")))
        val links = LinksRead(GameLinks(links = mapOf("PPSA00001_00" to orchard.path)), readable = true)
        assertEquals(orchard.path, build(pages = listOf(glass, orchard), sessions = sessions.take(1), psn = psnSnapshot, links = links).lastPlayedPath)

        assertNull(build(pages = emptyList()).lastPlayedPath)
    }

    @Test
    fun `the running game keeps its picture, or its file name once its page is gone`() {
        val cover = File("vault/30_Areas/Games/Glass_Tower/Glass_Tower (cover).jpg")
        val view = build(pages = listOf(glass), covers = mapOf(glass.path to cover), running = RunningGame(1_000L, glass.path))
        assertEquals("Glass Tower", view.runningTitle)
        assertEquals(cover, view.runningArt?.ownFile)

        val gone = build(pages = listOf(glass), running = RunningGame(1_000L, "30_Areas/Games/Lantern_Bay/Lantern_Bay.md"))
        assertEquals("Lantern Bay", gone.runningTitle)
        assertEquals("LB", gone.runningArt?.initials)
        assertNull(gone.runningArt?.ownFile)

        // Moved to another folder on the desktop (one page with its file name): that page's picture.
        val moved = build(pages = listOf(glass), covers = mapOf(glass.path to cover), running = RunningGame(1_000L, "Old/Glass_Tower.md"))
        assertEquals("Glass Tower", moved.runningTitle)
        assertEquals(cover, moved.runningArt?.ownFile)

        assertNull(build(pages = listOf(glass)).runningArt)
    }

    // --- The folds -----------------------------------------------------------------------------------

    @Test
    fun `unlinked titles include dangling links, per console, hidden ones left out`() {
        val psnSnapshot = PsnSnapshot(
            syncedAt = "2026-11-27T22:40:00Z",
            titles = listOf(
                psn("PPSA00001_00", "Ring of Ash", 3_600, "2026-11-20T20:00:00Z"), // linked to a page: in the library
                psn("PPSA00002_00", "Brick Wars", 1_800, "2026-11-21T20:00:00Z"), // linked to a deleted page: back in the fold
                psn("CUSA00002_00", "Outlaw Trail 2", 7_200, "2026-11-22T20:00:00Z"), // hidden on PlayStation
                psn("PPSA00003_00", "Never Played", 0) // no play time: left out
            )
        )
        val xboxSnapshot = XboxSnapshot(
            syncedAt = "2026-11-27T22:40:00Z",
            titles = listOf(
                xbox("1915865634", "Ring of Ash", 120, "2026-11-23T20:00:00Z"), // a PSN key with this id doesn't claim it
                xbox("1234567890", "Brick Wars", 60, "2026-11-24T20:00:00Z"), // hidden on Xbox
                xbox("1111111111", "Outlaw Trail 2", null, "2026-11-25T20:00:00Z"), // PlayStation's hide stays PlayStation's
                xbox("2222222222", "Ring of Ash II", 30, "2026-11-26T20:00:00Z"), // linked to a page: in the library
                xbox("3333333333", "Brick Wars Classic", 5, "2026-11-19T20:00:00Z") // linked to a deleted page
            )
        )
        val links = GameLinks(
            links = mapOf(
                "PPSA00001_00" to ring.path,
                "PPSA00002_00" to "30_Areas/Games/Gone/Gone.md",
                "1915865634" to ring.path
            ),
            hidden = listOf("CUSA00002_00", "1111111111"),
            xbox = ConsoleLinks(
                links = mapOf("2222222222" to ring.path, "3333333333" to "30_Areas/Games/Gone/Gone.md"),
                hidden = listOf("1234567890", "PPSA00002_00")
            )
        )

        val titles = GamesLibrary.unlinked(psnSnapshot, xboxSnapshot, links, setOf(ring.path, bricks.path), zone)

        assertEquals(
            listOf(
                "1111111111" to GameConsole.XBOX,
                "1915865634" to GameConsole.XBOX,
                "PPSA00002_00" to GameConsole.PSN,
                "3333333333" to GameConsole.XBOX
            ),
            titles.map { it.titleId to it.console }
        )
        assertEquals(0.5, titles.first { it.titleId == "PPSA00002_00" }.hours!!, 1e-9)
        assertEquals(2.0, titles.first { it.titleId == "1915865634" }.hours!!, 1e-9)
    }

    @Test
    fun `Steam lists the games never opened too, last and said so (15-1)`() {
        val library = SteamSnapshot(
            titles = listOf(
                steam("1003", "Tin Orchard", 0),
                steam("1001", "Ring of Ash", 90, "2026-11-20T20:00:00Z"), // linked: in the library
                steam("1002", "Glass Tower", 30, "2026-11-21T20:00:00Z"),
                steam("1004", "Lantern Bay", 0) // hidden
            )
        )
        val links = GameLinks().linkConsole(GameConsole.STEAM, "1001", ring.path).hideConsole(GameConsole.STEAM, "1004")
            // The same number hidden on Xbox is another game.
            .hideConsole(GameConsole.XBOX, "1002")

        val titles = GamesLibrary.unlinked(null, null, links, setOf(ring.path), zone, steam = library)

        assertEquals(listOf("1002", "1003"), titles.map { it.titleId })
        assertTrue(titles.all { it.console == GameConsole.STEAM })
        assertEquals(0.5, titles[0].hours!!, 1e-9)
        assertFalse(titles[0].neverPlayed)
        assertTrue(titles[1].neverPlayed)
        assertNull(titles[1].hours)
        val hidden = GamesLibrary.hidden(null, null, links, zone, steam = library).single()
        assertEquals("1004", hidden.titleId)
        assertTrue(hidden.neverPlayed)
        // Disconnected (PL): its list goes with it, hidden ones too.
        val left = links.copy(steam = links.steam.copy(left = LeftPlatform()))
        assertTrue(GamesLibrary.unlinked(null, null, left, emptySet(), zone, steam = library).isEmpty())
        assertTrue(GamesLibrary.hidden(null, null, left, zone, steam = library).isEmpty())
    }

    @Test
    fun `Xbox titles with unknown minutes have no hours`() {
        val titles = GamesLibrary.unlinked(
            psn = null,
            xbox = XboxSnapshot(titles = listOf(xbox("1915865634", "Ring of Ash", null), xbox("1234567890", "Brick Wars", 90))),
            links = GameLinks(),
            pagePaths = emptySet(),
            zone = zone
        )

        assertNull(titles.first { it.titleId == "1915865634" }.hours)
        assertEquals(1.5, titles.first { it.titleId == "1234567890" }.hours!!, 1e-9)
        assertEquals(setOf(GameConsole.XBOX), titles.map { it.console }.toSet())
    }

    @Test
    fun `newest first`() {
        val titles = GamesLibrary.unlinked(
            psn = PsnSnapshot(
                titles = listOf(
                    psn("PPSA00001_00", "Ring of Ash", 60, "2026-11-20T20:00:00Z"),
                    psn("PPSA00002_00", "Brick Wars", 60, null)
                )
            ),
            xbox = XboxSnapshot(
                titles = listOf(
                    xbox("1234567890", "Brick Wars", 10, "2026-11-20T21:00:00Z"),
                    xbox("1915865634", "Outlaw Trail 2", 10, "2026-11-26T23:30:00.4411936Z")
                )
            ),
            links = GameLinks(),
            pagePaths = emptySet(),
            zone = zone
        )

        // Both consoles in one order, the latest played first; a title without a time last.
        assertEquals(listOf("1915865634", "1234567890", "PPSA00001_00", "PPSA00002_00"), titles.map { it.titleId })
        // The day is the zone's: 23:30 UTC on the 26th is the 27th in Paris.
        assertEquals(LocalDate.of(2026, 11, 27), titles.first().lastPlayed)
        assertNull(titles.last().lastPlayed)
    }

    @Test
    fun `fold titles carry their console's picture`() {
        val titles = GamesLibrary.unlinked(
            psn = PsnSnapshot(titles = listOf(psn("PPSA00001_00", "Glass Tower", 600, imageUrl = PSN_URL))),
            xbox = XboxSnapshot(titles = listOf(xbox("1234567890", "Lantern Bay", 10, imageUrl = "http://images-eds.xboxlive.com/image?url=bay"))),
            links = GameLinks(),
            pagePaths = emptySet(),
            zone = zone
        )
        assertEquals(PSN_URL, titles.first { it.console == GameConsole.PSN }.art.consoleUrl)
        // images-eds is asked for over https on its ssl host.
        assertEquals("https://images-eds-ssl.xboxlive.com/image?url=bay", titles.first { it.console == GameConsole.XBOX }.art.consoleUrl)
    }

    @Test
    fun `an unlinked title that looks like a page says so`() {
        // The console listed the game again under a shorter name: the page sync created is marked exact.
        val online = GamePage(
            "30_Areas/Games/Glass_Tower_Online/Glass_Tower_Online.md", "Glass Tower Online", emptyList(),
            GameTemplate.OTHER, GameState.BACKLOG, null, null, exactName = true
        )
        val pages = listOf(online, orchard)
        val xboxSnapshot = XboxSnapshot(
            titles = listOf(
                xbox("1918679142", "Glass Tower Online", null, "2026-11-20T20:00:00Z"), // linked to its page
                xbox("402049843", "Glass Tower", 30, "2026-11-25T20:00:00Z"), // the same game, shorter: asked
                xbox("1111111111", "Tin Orchard", 10, "2026-11-24T20:00:00Z"), // a page answers it by name: the next sync links it
                xbox("2222222222", "Lantern Bay", 5, "2026-11-23T20:00:00Z") // no page alike
            )
        )
        val links = GameLinks(xbox = ConsoleLinks(links = mapOf("1918679142" to online.path)))

        val titles = GamesLibrary.unlinked(null, xboxSnapshot, links, pages.mapTo(HashSet()) { it.path }, zone, pages)

        assertEquals(listOf("402049843", "1111111111", "2222222222"), titles.map { it.titleId })
        assertEquals(online, titles.first { it.titleId == "402049843" }.looksLike)
        assertNull(titles.first { it.titleId == "1111111111" }.looksLike)
        assertNull(titles.first { it.titleId == "2222222222" }.looksLike)
        // Without the pages, nothing looks like anything.
        assertNull(GamesLibrary.unlinked(null, xboxSnapshot, links, emptySet(), zone).first { it.titleId == "402049843" }.looksLike)
    }

    @Test
    fun `hidden titles come back in the hidden list`() {
        val psnSnapshot = PsnSnapshot(
            titles = listOf(
                psn("PPSA00001_00", "Glass Tower", 3_600, "2026-11-20T20:00:00Z"),
                psn("PPSA00002_00", "Tin Orchard", 1_800, "2026-11-22T20:00:00Z")
            )
        )
        val xboxSnapshot = XboxSnapshot(
            titles = listOf(
                xbox("1234567890", "Lantern Bay", null, "2026-11-21T20:00:00Z"),
                xbox("2222222222", "Glass Tower", 60, "2026-11-23T20:00:00Z")
            )
        )
        // A hide keeps the link (13.4): Glass Tower's still points at its page.
        val links = GameLinks(
            links = mapOf("PPSA00001_00" to glass.path),
            hidden = listOf("PPSA00001_00", "CUSA09999_00"),
            xbox = ConsoleLinks(hidden = listOf("1234567890"))
        )

        val hidden = GamesLibrary.hidden(psnSnapshot, xboxSnapshot, links, zone)

        // Newest first; a hidden id no snapshot names has no name to show.
        assertEquals(listOf("1234567890" to GameConsole.XBOX, "PPSA00001_00" to GameConsole.PSN), hidden.map { it.titleId to it.console })
        assertEquals(1.0, hidden.first { it.titleId == "PPSA00001_00" }.hours!!, 1e-9)
        assertNull(hidden.first { it.titleId == "1234567890" }.hours)
        // Neither shows in the folds meanwhile.
        val unlinked = GamesLibrary.unlinked(psnSnapshot, xboxSnapshot, links, emptySet(), zone)
        assertEquals(listOf("2222222222", "PPSA00002_00"), unlinked.map { it.titleId })

        // Through a load, both lists come together.
        val view = build(pages = listOf(orchard), psn = psnSnapshot, xbox = xboxSnapshot, links = LinksRead(links, readable = true))
        assertEquals(hidden.map { it.foldKey }, view.hidden.map { it.foldKey })
    }

    @Test
    fun `a console that left shows nothing of its list, and its pages' typed sessions wait for it`() {
        val gone = "30_Areas/Games/Bricks/Bricks.md"
        val psn = PsnSnapshot("2026-11-27T22:40:00Z", listOf(PsnTitleState("PPSA7", "Paper Boats", playSeconds = 3600)))
        val xbox = XboxSnapshot("2026-11-27T22:40:00Z", titles = listOf(XboxTitleState("22", "Bricks"), XboxTitleState("77", "Glass Tower"), XboxTitleState("88", "Hidden One")))
        val typed = listOf(GameSessionRecord("m1", "2026-11-20", "20:00", 30, GameSessionRecord.SOURCE_MANUAL, page = gone))
        fun built(links: GameLinks) = GamesLibrary.build(
            pages = listOf(GamePage("30_Areas/Games/Ring/Ring.md", "Ring of Ash", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null)),
            psn = psn, xbox = xbox, links = LinksRead(links, readable = true), sessions = typed, resolve = { null },
            today = LocalDate.of(2026, 11, 28), zone = ZoneId.of("Europe/Paris")
        )
        val hidden = ConsoleLinks(hidden = listOf("88"))
        // Connected: Xbox's titles are in its folds.
        val before = built(GameLinks(xbox = hidden))
        assertEquals(setOf("22", "77", "PPSA7"), before.unlinked.map { it.titleId }.toSet())
        assertEquals(listOf("88"), before.hidden.map { it.titleId })
        assertEquals(listOf(gone), before.orphans.map { it.oldPath })

        val after = built(GameLinks(xbox = hidden.copy(left = LeftPlatform(mapOf("22" to gone), mapOf(gone to WaitingPage("Bricks", "Bricks-0.txt"))))))
        assertEquals("PlayStation's fold is as it was", listOf("PPSA7"), after.unlinked.map { it.titleId })
        assertTrue(after.hidden.isEmpty())
        // Its page isn't lost: it comes back with Xbox, so nothing asks where these hours go.
        assertTrue(after.orphans.isEmpty())
        // One the owner deleted meanwhile is lost: its hours ask for a page again.
        assertEquals(listOf(gone), built(GameLinks(xbox = hidden.copy(left = LeftPlatform(mapOf("22" to gone))))).orphans.map { it.oldPath })
    }

    @Test
    fun `an unreadable links json hides the folds and lists nothing as unclaimed`() {
        val psnSnapshot = PsnSnapshot(titles = listOf(psn("PPSA00009_00", "Lantern Bay", 600, "2026-11-25T20:00:00Z")))
        val xboxSnapshot = XboxSnapshot(titles = listOf(xbox("1234567890", "Tin Orchard", 10, "2026-11-25T20:00:00Z")))

        val view = build(pages = listOf(glass), psn = psnSnapshot, xbox = xboxSnapshot, links = LinksRead(GameLinks(), readable = false))

        // Every title would look unclaimed: the folds wait for the owner's fix on the desktop.
        assertTrue(view.unlinked.isEmpty())
        assertTrue(view.hidden.isEmpty())
        // The library itself still shows.
        assertEquals(listOf(glass.path), view.rows.map { it.page.path })

        // Readable, the same titles are in the fold.
        val readable = build(pages = listOf(glass), psn = psnSnapshot, xbox = xboxSnapshot)
        assertEquals(setOf("PPSA00009_00", "1234567890"), readable.unlinked.map { it.titleId }.toSet())
    }

    @Test
    fun `a pending hide stays out until its title leaves the fold`() {
        val glassTitle = UnlinkedTitle("PPSA00001_00", "Glass Tower", 1.0, null, GameConsole.PSN)
        val orchardTitle = UnlinkedTitle("1234567890", "Tin Orchard", null, null, GameConsole.XBOX)
        val pending = setOf(glassTitle.foldKey, orchardTitle.foldKey)

        // Glass Tower's hide isn't read back yet (still in the fold): it stays out; Tin Orchard's landed.
        assertEquals(setOf(glassTitle.foldKey), GamesLibrary.stillPending(pending, listOf(glassTitle)))
        assertEquals(emptySet<String>(), GamesLibrary.stillPending(pending, emptyList()))
        // The key names the console: the same id on the other console is another title.
        assertEquals("PSN:PPSA00001_00", glassTitle.foldKey)
        assertFalse(glassTitle.copy(console = GameConsole.XBOX).foldKey in pending)
    }

    @Test
    fun `an undone link goes back as it was, unless it moved since`() {
        val linked = GameLinks().linkConsole(GameConsole.XBOX, "402049843", glass.path)
        assertNull(GamesLibrary.linkedBack(linked, GameConsole.XBOX, "402049843", glass.path, previous = null).consolePage(GameConsole.XBOX, "402049843"))

        // A link to a deleted page comes back as it was: it keeps the sync from making the page again.
        val dangling = GameLinks(links = mapOf("PPSA00002_00" to "30_Areas/Games/Gone/Gone.md"))
            .linkConsole(GameConsole.PSN, "PPSA00002_00", glass.path)
        val back = GamesLibrary.linkedBack(dangling, GameConsole.PSN, "PPSA00002_00", glass.path, previous = "30_Areas/Games/Gone/Gone.md")
        assertEquals("30_Areas/Games/Gone/Gone.md", back.pageOf("PPSA00002_00"))

        // Steam's the same way, its hide untouched.
        val onSteam = GameLinks().linkConsole(GameConsole.STEAM, "1001", glass.path)
        assertEquals(GameLinks(), GamesLibrary.linkedBack(onSteam, GameConsole.STEAM, "1001", glass.path, previous = null))

        // Linked elsewhere since: that change stays.
        val moved = linked.linkConsole(GameConsole.XBOX, "402049843", orchard.path)
        assertEquals(moved, GamesLibrary.linkedBack(moved, GameConsole.XBOX, "402049843", glass.path, previous = null))
    }

    // --- 13.5: the favorites ----------------------------------------------------------------------------

    private val lantern = GamePage(
        "30_Areas/Games/Lantern_Bay/Lantern_Bay.md", "Lantern Bay", emptyList(), GameTemplate.OTHER, GameState.PAUSED, null, null
    )

    private fun starred(page: GamePage) = page.copy(favorite = true)

    @Test
    fun `a starred backlog or paused game shows once, in Favorites, and leaves the Backlog's count`() {
        // Brick Wars (backlog) and Lantern Bay (paused) are starred; Tin Orchard (no star) stays.
        val view = build(pages = listOf(ring, starred(bricks), orchard, starred(lantern)))

        assertEquals(listOf(bricks.path, lantern.path), view.favorites.map { it.page.path })
        // The Backlog's count is the rest only.
        assertEquals(listOf(orchard.path), view.groups.getValue(GameGroup.BACKLOG).map { it.page.path })
        // Each game once.
        val shown = view.groups.values.flatten().map { it.page.path } + view.favorites.map { it.page.path }
        assertEquals(4, shown.size)
        assertEquals(shown.toSet().size, shown.size)
        // A page without a state reads as the backlog, so a starred one is a favorite too.
        val stateless = GamePage("30_Areas/Games/Ring_of_Ash_II/Ring_of_Ash_II.md", "Ring of Ash II", emptyList(), GameTemplate.OTHER, GameState.fromKey(null), null, null, favorite = true)
        assertEquals(listOf(stateless.path), build(pages = listOf(stateless)).favorites.map { it.page.path })
    }

    @Test
    fun `a starred game in Playing, Next or Done stays in its group`() {
        val playing = starred(ring)
        val next = starred(orchard.copy(state = GameState.NEXT))
        val done = starred(bricks.copy(state = GameState.HUNDRED))

        val view = build(pages = listOf(playing, next, done))

        assertTrue(view.favorites.isEmpty())
        assertEquals(listOf(playing), view.groups.getValue(GameGroup.PLAYING).map { it.page })
        assertEquals(listOf(next), view.groups.getValue(GameGroup.NEXT).map { it.page })
        assertEquals(listOf(done), view.groups.getValue(GameGroup.DONE).map { it.page })
        // The tab marks them with a heart: their star is read, and the hint's "some favorite" is true.
        val state = GamesUiState(today = today, rows = view.rows, groups = view.groups, pages = listOf(playing, next, done))
        assertTrue(state.isFavorite(playing))
        assertTrue(state.anyFavorite)
        assertFalse(GamesUiState(today = today, pages = listOf(ring, orchard)).anyFavorite)
    }

    @Test
    fun `favorites go by last played, then the never played from A to Z`() {
        val tower = starred(glass.copy(state = GameState.BACKLOG))
        val pages = listOf(starred(orchard), tower, starred(lantern), starred(bricks))
        val sessions = listOf(
            // Glass Tower and Lantern Bay played the same day: the later start comes first.
            manual("manual:1:aaaaaaaa", "2026-11-20", "20:00", 30, tower.path),
            manual("manual:2:bbbbbbbb", "2026-11-20", "22:00", 30, lantern.path)
        )

        val view = build(pages = pages, sessions = sessions)

        // Then the never played, A to Z whatever the case.
        assertEquals(listOf("Lantern Bay", "Glass Tower", "Brick Wars", "Tin Orchard"), view.favorites.map { it.page.title })
        val lower = starred(orchard.copy(path = "30_Areas/Games/a/a.md", title = "brick Wars Classic"))
        assertEquals(
            listOf("Brick Wars", "brick Wars Classic", "Tin Orchard"),
            build(pages = listOf(starred(orchard), lower, starred(bricks))).favorites.map { it.page.title }
        )
    }

    @Test
    fun `last played counts every session's start and both consoles`() {
        // A session at 21:00 beats PlayStation's 20:00 the same day (19:00 UTC is 20:00 in Paris).
        val sessions = GamesLibrary.row(
            ring,
            psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, lastPlayed = "2026-11-20T19:00:00Z")),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, lastPlayed = "2026-11-18T20:00:00Z")),
            sessionMinutes = 30,
            playedDays = listOf(LocalDate.of(2026, 11, 20)),
            zone = zone,
            playedAt = listOf(LocalDateTime.of(2026, 11, 20, 21, 0))
        )
        assertEquals(LocalDateTime.of(2026, 11, 20, 21, 0), sessions.lastPlayedAt)

        // Xbox's later time wins over PlayStation's: 23:30 UTC on the 26th is 00:30 on the 27th in Paris.
        val consoles = row(
            ring,
            psn = listOf(psn("PPSA00001_00", "Ring of Ash", 3_600, lastPlayed = "2026-11-20T19:00:00Z")),
            xbox = listOf(xbox("1915865634", "Ring of Ash", 60, lastPlayed = "2026-11-26T23:30:00Z"))
        )
        assertEquals(LocalDateTime.of(2026, 11, 27, 0, 30), consoles.lastPlayedAt)
        assertNull(row(bricks).lastPlayedAt)

        // Through a load: every month's sessions, each at its start; one without a start counts at midnight.
        val view = build(
            pages = listOf(glass, orchard),
            sessions = listOf(
                manual("manual:1741978800000:aaaaaaaa", "2025-03-14", "20:00", 90, glass.path),
                manual("manual:1795723200000:aaaaaaaa", "2026-11-20", "21:15", 30, glass.path),
                GameSessionRecord(id = "manual:3:cccccccc", date = "2026-11-21", minutes = 20, source = GameSessionRecord.SOURCE_MANUAL, page = orchard.path)
            )
        )
        assertEquals(LocalDateTime.of(2026, 11, 20, 21, 15), view.rows.first { it.page == glass }.lastPlayedAt)
        assertEquals(LocalDateTime.of(2026, 11, 21, 0, 0), view.rows.first { it.page == orchard }.lastPlayedAt)
    }

    @Test
    fun `a pending star moves the game at once and is dropped once read back`() {
        val rows = listOf(row(orchard), row(bricks), row(glass))

        // Tin Orchard starred, not read back yet: out of the Backlog at once.
        val moved = GamesLibrary.sections(rows, pending = mapOf(orchard.path to true))
        assertEquals(listOf(orchard.path), moved.favorites.map { it.page.path })
        assertEquals(listOf(bricks.path), moved.groups.getValue(GameGroup.BACKLOG).map { it.page.path })
        // A pending unstar wins over the page's own star too.
        assertTrue(GamesLibrary.sections(listOf(row(starred(orchard))), pending = mapOf(orchard.path to false)).favorites.isEmpty())

        // Kept while its page reads otherwise; dropped once it reads the value asked, or once the page is gone.
        val asked = mapOf(orchard.path to true, bricks.path to false, "30_Areas/Games/Gone/Gone.md" to true)
        assertEquals(mapOf(orchard.path to true), GamesLibrary.stillPendingFavorites(asked, listOf(orchard, bricks)))
        assertEquals(emptyMap<String, Boolean>(), GamesLibrary.stillPendingFavorites(asked, listOf(starred(orchard), bricks)))
        // Its save reached tick 4: a load from tick 4 on drops it whatever it reads; an older one keeps it.
        val saved = mapOf(orchard.path to 4)
        assertEquals(mapOf(orchard.path to true), GamesLibrary.stillPendingFavorites(asked, listOf(orchard, bricks), saved, loadedTick = 3))
        assertEquals(emptyMap<String, Boolean>(), GamesLibrary.stillPendingFavorites(asked, listOf(orchard, bricks), saved, loadedTick = 4))

        // The tab's state makes the same move, and a refused write takes it back.
        val state = GamesUiState(today = today, rows = rows, pages = rows.map { it.page }).withFavoritePending(orchard.path, true)
        assertTrue(state.isFavorite(orchard))
        assertEquals(listOf(orchard.path), state.favorites.map { it.page.path })
        val back = state.withoutFavoritePending(orchard.path)
        assertFalse(back.isFavorite(orchard))
        assertTrue(back.favorites.isEmpty())
        assertEquals(listOf(bricks.path, orchard.path), back.groups.getValue(GameGroup.BACKLOG).map { it.page.path })
    }

    // --- The console lines ----------------------------------------------------------------------------

    private fun psnLine(
        connected: Boolean = true,
        status: PsnStatus? = null,
        syncing: Boolean = false,
        readOnly: Boolean = false,
        expires: Long? = null
    ) = PsnLine(configured = true, connected = connected, status = status, expiresInDays = expires, syncing = syncing, readOnly = readOnly)

    private fun xboxLine(connected: Boolean = true, status: XboxStatus? = null, syncing: Boolean = false, readOnly: Boolean = false) =
        XboxLine(configured = true, connected = connected, status = status, syncing = syncing, readOnly = readOnly)

    private val psnFailed = PsnStatus(ok = false, atMillis = 1L, kind = PsnException.Kind.API, message = "Server error")
    private val xboxFailed = XboxStatus(ok = false, atMillis = 1L, kind = XboxException.Kind.API, message = "Server error")

    @Test
    fun `a read-only device says the consoles sync on the phone`() {
        assertEquals("PlayStation syncs on your phone", GamesLines.psn(psnLine(connected = false, readOnly = true), today, zone))
        assertEquals("Xbox syncs on your phone", GamesLines.xbox(xboxLine(connected = false, readOnly = true), today, zone))
        assertFalse(GamesLines.failed(psnLine(readOnly = true, status = psnFailed)))
        assertFalse(GamesLines.failed(xboxLine(readOnly = true, status = xboxFailed)))
    }

    @Test
    fun `Steam's line says what the consoles' do, and what the owner has to fix (15-1)`() {
        fun line(connected: Boolean = true, kind: SteamException.Kind? = null, message: String = "", syncing: Boolean = false, readOnly: Boolean = false) =
            SteamLine(connected, kind?.let { SteamStatus(false, 1L, it, message) }, syncing, readOnly)
        fun said(line: SteamLine) = GamesLines.steam(line, today, zone)
        assertEquals("Steam syncs on your phone", said(line(connected = false, readOnly = true)))
        assertEquals("Connect Steam to bring play time and achievements", said(line(connected = false)))
        assertEquals("Steam connected · first sync tonight at 23:40", said(line()))
        assertEquals("Steam ✓ today 06:00", said(SteamLine(true, SteamStatus(true, millis(2026, 11, 27, 6, 0)))))
        assertEquals("Steam paused: paste a new key", said(line(kind = SteamException.Kind.KEY_REFUSED)))
        assertEquals("Steam paused: your profile hides its games", said(line(kind = SteamException.Kind.PROFILE_HIDDEN)))
        assertEquals("Steam: links.json can't be read: fix it on the desktop", said(line(kind = SteamException.Kind.LINKS_UNREADABLE)))
        assertEquals("Steam: last sync failed (Server error)", said(line(kind = SteamException.Kind.API, message = "Server error")))
        assertTrue(GamesLines.failed(line(kind = SteamException.Kind.API)))
        // Not while one runs, nor once it isn't connected.
        assertEquals("Steam: syncing…", said(line(kind = SteamException.Kind.API, syncing = true)))
        assertFalse(GamesLines.failed(line(kind = SteamException.Kind.API, syncing = true)))
        assertFalse(GamesLines.failed(line(connected = false, kind = SteamException.Kind.API)))
        assertFalse(GamesLines.failed(line(kind = SteamException.Kind.API, readOnly = true)))
    }

    @Test
    fun `a running sync says so, and a sync says its day`() {
        val threeDaysAgo = millis(2026, 11, 24, 23, 40)
        assertEquals(
            "PSN ✓ 24 Nov 23:40 · token expires in 54 days",
            GamesLines.psn(psnLine(status = PsnStatus(ok = true, atMillis = threeDaysAgo), expires = 54), today, zone)
        )
        assertEquals(
            "PSN ✓ yesterday 23:40 · token expires in 1 day",
            GamesLines.psn(psnLine(status = PsnStatus(ok = true, atMillis = millis(2026, 11, 26, 23, 40)), expires = 1), today, zone)
        )
        assertEquals("Xbox ✓ today 06:00", GamesLines.xbox(xboxLine(status = XboxStatus(ok = true, atMillis = millis(2026, 11, 27, 6, 0))), today, zone))
        assertEquals("PSN: syncing…", GamesLines.psn(psnLine(status = psnFailed, syncing = true), today, zone))
        assertEquals("Xbox: syncing…", GamesLines.xbox(xboxLine(status = xboxFailed, syncing = true), today, zone))
    }

    @Test
    fun `only a connected console whose last sync failed is red`() {
        assertTrue(GamesLines.failed(psnLine(status = psnFailed)))
        assertTrue(GamesLines.failed(xboxLine(status = xboxFailed)))
        // Disconnected after a failure: the Connect line is never red.
        assertFalse(GamesLines.failed(psnLine(connected = false, status = psnFailed)))
        assertEquals("Connect PlayStation to bring play time and trophies", GamesLines.psn(psnLine(connected = false, status = psnFailed), today, zone))
        assertFalse(GamesLines.failed(xboxLine(connected = false, status = xboxFailed)))
        // Nor while a sync runs, nor after a good one.
        assertFalse(GamesLines.failed(psnLine(status = psnFailed, syncing = true)))
        assertFalse(GamesLines.failed(psnLine(status = PsnStatus(ok = true, atMillis = 1L))))
        assertEquals("PSN: last sync failed (Server error)", GamesLines.psn(psnLine(status = psnFailed), today, zone))
    }

    @Test
    fun `the lines say when links json can't be read`() {
        val psn = PsnStatus(ok = false, atMillis = 1L, kind = PsnException.Kind.LINKS_UNREADABLE, message = GamesRepository.LINKS_UNREADABLE_MESSAGE)
        val xbox = XboxStatus(ok = false, atMillis = 1L, kind = XboxException.Kind.LINKS_UNREADABLE, message = GamesRepository.LINKS_UNREADABLE_MESSAGE)
        assertEquals("PSN: links.json can't be read: fix it on the desktop", GamesLines.psn(psnLine(status = psn), today, zone))
        assertEquals("Xbox: links.json can't be read: fix it on the desktop", GamesLines.xbox(xboxLine(status = xbox), today, zone))
    }

    private companion object {
        const val PSN_URL = "https://image.api.playstation.com/cdn/UP0001/PPSA00001_00/cover.png"
        const val XBOX_URL = "https://images-eds-ssl.xboxlive.com/image?url=cover"
        const val STEAM_URL = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1001/library_600x900.jpg"
    }
}

/**
 * The tab's ViewModel (13.4): it reads nothing until the screen watches, a burst of writes loads
 * once, a status that goes away clears its line, midnight moves the tab's day, and a hide leaves its
 * fold at once with an Undo, over mocked repositories.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GamesTabViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val ticks = MutableStateFlow(0)
    private val running = MutableStateFlow<RunningGame?>(null)
    private val checks = MutableStateFlow<SessionCheck?>(null)
    private val psnStatus = MutableStateFlow<PsnStatus?>(null)
    private val xboxStatus = MutableStateFlow<XboxStatus?>(null)
    private val steamStatus = MutableStateFlow<SteamStatus?>(null)
    private val psnSyncing = MutableStateFlow(false)
    private val xboxSyncing = MutableStateFlow(false)
    private val steamSyncing = MutableStateFlow(false)
    private val days = MutableStateFlow(LocalDate.of(2026, 11, 27))

    private val glass = GamePage(
        "30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.OTHER, GameState.PLAYING, null, null
    )
    private val orchard = GamePage(
        "30_Areas/Games/Tin_Orchard/Tin_Orchard.md", "Tin Orchard", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null
    )

    private val games: GamesRepository = mockk()
    private val controller: GameSessionController = mockk()
    private val account: PsnAccount = mockk()
    private val xboxAccount: XboxAccount = mockk()
    private val steamAccount: SteamAccount = mockk()
    private val clock: AppClock = mockk()
    private val psnSync: PsnSync = mockk()
    private val xboxSync: XboxSync = mockk()
    private val steamSync: SteamSync = mockk()
    private val modes: ModesRepository = mockk()
    private var viewModel: GamesViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { games.changes } returns ticks
        coEvery { games.pages() } returns listOf(glass)
        coEvery { games.snapshot() } returns null
        coEvery { games.xboxSnapshot() } returns null
        coEvery { games.steamSnapshot() } returns null
        coEvery { games.linksRead() } returns LinksRead(GameLinks(), readable = true)
        coEvery { games.allSessions() } returns emptyList()
        coEvery { games.coverFiles(any()) } returns emptyMap()
        every { games.resolver(any(), any()) } returns { _: GameSessionRecord -> null }
        coEvery { games.pinnedBuild(any()) } returns null
        every { controller.running } returns running
        every { controller.runningCheck } returns checks
        every { account.configured } returns true
        every { account.status } returns psnStatus
        coEvery { account.tokens() } returns null
        every { xboxAccount.configured } returns true
        every { xboxAccount.status } returns xboxStatus
        coEvery { xboxAccount.isConnected() } returns false
        every { steamAccount.status } returns steamStatus
        coEvery { steamAccount.isConnected() } returns true
        every { clock.today } returns days
        every { psnSync.syncing } returns psnSyncing
        every { xboxSync.syncing } returns xboxSyncing
        every { steamSync.syncing } returns steamSyncing
        every { modes.visibility } returns MutableStateFlow(Visibility())
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    private fun viewModel() =
        GamesViewModel(games, controller, account, xboxAccount, steamAccount, clock, psnSync, xboxSync, steamSync, modes).also { viewModel = it }

    /** Waits on a real thread: the rows are built on Dispatchers.Default. */
    private suspend fun GamesViewModel.awaitState(predicate: (GamesUiState) -> Boolean): GamesUiState =
        withContext(Dispatchers.Default) { withTimeout(5_000) { state.first { predicate(it) } } }

    @Test
    fun `nothing is read until the tab watches, then a load reads the pages once`() = runTest(testDispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        // No collector at construction: a tab left in the back stack reads nothing.
        coVerify(exactly = 0) { games.pages() }
        assertTrue(vm.state.value.loading)

        backgroundScope.launch { vm.watch() }
        val loaded = vm.awaitState { !it.loading }

        assertEquals(listOf(glass), loaded.pages)
        assertEquals(LocalDate.of(2026, 11, 27), loaded.today)
        // The game played last comes from that one read of the pages, never a second (the controller's).
        assertEquals(glass.path, loaded.lastPlayedPath)
        coVerify(exactly = 1) { games.pages() }
        coVerify(exactly = 0) { controller.defaultPage(any()) }
    }

    @Test
    fun `a burst of writes loads once, after the last`() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        vm.awaitState { !it.loading }
        coEvery { games.pages() } returns listOf(glass, orchard)

        // A sync's writes, one after the other.
        ticks.value = 1
        ticks.value = 2
        ticks.value = 3

        assertEquals(2, vm.awaitState { it.pages.size == 2 }.pages.size)
        coVerify(exactly = 2) { games.pages() }
    }

    @Test
    fun `a status that goes away clears its line`() = runTest(testDispatcher) {
        psnStatus.value = PsnStatus(ok = false, atMillis = 1L, kind = PsnException.Kind.API, message = "Server error")
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        assertEquals(PsnException.Kind.API, vm.awaitState { it.psn.status != null }.psn.status?.kind)

        // Disconnect writes no status: the line forgets the failure instead of keeping it.
        psnStatus.value = null
        assertNull(vm.awaitState { !it.loading && it.psn.status == null }.psn.status)
    }

    @Test
    fun `Steam's line and list follow its account (15-1)`() = runTest(testDispatcher) {
        coEvery { games.steamSnapshot() } returns SteamSnapshot(titles = listOf(SteamTitleState("1003", "Tin Orchard")))
        val vm = viewModel()
        assertNull("no line before the first load", vm.state.value.steam)
        backgroundScope.launch { vm.watch() }
        val loaded = vm.awaitState { !it.loading }
        assertEquals(SteamLine(connected = true, status = null), loaded.steam)
        assertEquals(listOf("1003"), loaded.unlinked.map { it.titleId })

        steamSyncing.value = true
        assertTrue(vm.awaitState { it.steam?.syncing == true }.steam!!.connected)
        steamStatus.value = SteamStatus(true, 7L)
        steamSyncing.value = false
        assertEquals(SteamStatus(true, 7L), vm.awaitState { it.steam?.syncing == false && it.steam.status != null }.steam?.status)
    }

    @Test
    fun `midnight moves the tab's day`() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        assertEquals(LocalDate.of(2026, 11, 27), vm.awaitState { !it.loading }.today)

        // Nothing else changed, yet a state of its own: "today" and "yesterday" follow it.
        days.value = LocalDate.of(2026, 11, 28)
        assertEquals(LocalDate.of(2026, 11, 28), vm.awaitState { it.today == LocalDate.of(2026, 11, 28) }.today)
    }

    @Test
    fun `a hide leaves the fold at once, keeps the link and offers Undo`() = runTest(testDispatcher) {
        val title = UnlinkedTitle("PPSA00001_00", "Glass Tower", 2.0, null, GameConsole.PSN)
        val changes = mutableListOf<(GameLinks) -> GameLinks>()
        coEvery { games.updateLinks(any()) } answers {
            val change = firstArg<(GameLinks) -> GameLinks>()
            changes += change
            change(GameLinks())
        }
        val vm = viewModel()

        vm.hide(title)
        // At once, before the write runs: the row is out of its fold.
        assertTrue(title.foldKey in vm.state.value.pendingHidden)
        advanceUntilIdle()

        val message = vm.messages.first()
        assertEquals("Glass Tower hidden", message.text)
        assertEquals(GamesUndo.Unhide(title), message.undo)
        // The write hides the title and keeps a link it had (13.4): a hide made while the notes' mirror was empty deletes none.
        val linked = GameLinks(links = mapOf(title.titleId to glass.path))
        val hidden = changes.single()(linked)
        assertTrue(hidden.isHidden(GameConsole.PSN, title.titleId))
        assertEquals(glass.path, hidden.pageOf(title.titleId))

        vm.undo(GamesUndo.Unhide(title))
        assertFalse(title.foldKey in vm.state.value.pendingHidden)
        advanceUntilIdle()
        val back = changes.last()(hidden)
        assertFalse(back.isHidden(GameConsole.PSN, title.titleId))
        assertEquals(glass.path, back.pageOf(title.titleId))
    }

    @Test
    fun `a refused hide comes back and says why`() = runTest(testDispatcher) {
        val title = UnlinkedTitle("1234567890", "Tin Orchard", null, null, GameConsole.XBOX)
        coEvery { games.updateLinks(any()) } returns null
        coEvery { games.linksRead() } returns LinksRead(GameLinks(), readable = false)
        val vm = viewModel()

        vm.hide(title)
        advanceUntilIdle()

        assertFalse(title.foldKey in vm.state.value.pendingHidden)
        assertEquals(GamesLines.LINKS_UNREADABLE, vm.messages.first().text)
    }

    // --- 13.5: a long-press stars a game ----------------------------------------------------------------

    @Test
    fun `a long-press stars at once, saves, and offers Undo`() = runTest(testDispatcher) {
        coEvery { games.pages() } returns listOf(glass, orchard)
        coEvery { games.setFavorite(any(), any(), any()) } returns true
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        assertEquals(listOf(orchard.path), vm.awaitState { !it.loading }.groups[GameGroup.BACKLOG].orEmpty().map { it.page.path })

        vm.toggleFavorite(orchard)
        // At once, before the write runs: Tin Orchard left the Backlog for Favorites.
        val starred = vm.state.value
        assertEquals(listOf(orchard.path), starred.favorites.map { it.page.path })
        assertTrue(starred.groups[GameGroup.BACKLOG].orEmpty().isEmpty())
        assertTrue(starred.isFavorite(orchard))
        advanceUntilIdle()

        coVerify(exactly = 1) { games.setFavorite(orchard.path, true, LocalDate.of(2026, 11, 27)) }
        val message = vm.messages.first()
        assertEquals("Tin Orchard added to favorites", message.text)
        assertEquals(GamesUndo.Favorite(orchard, favorite = false), message.undo)
    }

    @Test
    fun `Undo puts the star back as it was`() = runTest(testDispatcher) {
        val starredOrchard = orchard.copy(favorite = true)
        coEvery { games.pages() } returns listOf(glass, starredOrchard)
        coEvery { games.setFavorite(any(), any(), any()) } returns true
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        assertEquals(listOf(orchard.path), vm.awaitState { !it.loading }.favorites.map { it.page.path })

        // Unstarred by a long-press: back in the Backlog at once.
        vm.toggleFavorite(starredOrchard)
        assertTrue(vm.state.value.favorites.isEmpty())
        advanceUntilIdle()
        val message = vm.messages.first()
        assertEquals("Tin Orchard removed from favorites", message.text)

        // Undo: starred again at once, written, and no Undo of its own.
        vm.undo(message.undo!!)
        assertEquals(listOf(orchard.path), vm.state.value.favorites.map { it.page.path })
        advanceUntilIdle()
        coVerifyOrder {
            games.setFavorite(orchard.path, false, any())
            games.setFavorite(orchard.path, true, any())
        }
        assertNull(withTimeoutOrNull(1_000) { vm.messages.first() })
    }

    @Test
    fun `a refused star comes back and says why`() = runTest(testDispatcher) {
        coEvery { games.pages() } returns listOf(glass, orchard)
        coEvery { games.setFavorite(any(), any(), any()) } returns false
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        vm.awaitState { !it.loading }
        // links.json unreadable meanwhile: a star never touches it, so its notice would mislead.
        coEvery { games.linksRead() } returns LinksRead(GameLinks(), readable = false)

        vm.toggleFavorite(orchard)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(state.favorites.isEmpty())
        assertTrue(state.pendingFavorites.isEmpty())
        assertEquals(listOf(orchard.path), state.groups[GameGroup.BACKLOG].orEmpty().map { it.page.path })
        val message = vm.messages.first()
        assertEquals("Couldn't change the favorite of Tin Orchard", message.text)
        assertNull(message.undo)
    }

    @Test
    fun `a read-only device stars nothing`() = runTest(testDispatcher) {
        VaultWriteGate.readOnly = true
        val vm = viewModel()

        vm.toggleFavorite(orchard)
        advanceUntilIdle()

        assertTrue(vm.state.value.pendingFavorites.isEmpty())
        assertFalse(vm.state.value.isFavorite(orchard))
        coVerify(exactly = 0) { games.setFavorite(any(), any(), any()) }
    }

    @Test
    fun `a pending star outlasts a load that read its page before the save, then its page takes over`() = runTest(testDispatcher) {
        val bricks = GamePage(
            "30_Areas/Games/Brick_Wars/Brick_Wars.md", "Brick Wars", emptyList(), GameTemplate.COLLECTATHON, GameState.BACKLOG, null, null
        )
        coEvery { games.pages() } returns listOf(glass, orchard)
        val write = CompletableDeferred<Unit>()
        // The save ticks the games files once the page is on disk, as GamesRepository's does.
        coEvery { games.setFavorite(any(), any(), any()) } coAnswers { write.await(); ticks.value = 2; true }
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        vm.awaitState { !it.loading }

        vm.toggleFavorite(orchard)
        // A sync's write while the star's own still runs: that load reads Tin Orchard unstarred.
        coEvery { games.pages() } returns listOf(glass, orchard, bricks)
        ticks.value = 1
        val kept = vm.awaitState { it.pages.size == 3 }
        assertEquals(listOf(orchard.path), kept.favorites.map { it.page.path })
        assertEquals(mapOf(orchard.path to true), kept.pendingFavorites)

        // Saved: the next load reads the page starred, and the star is the page's own.
        coEvery { games.pages() } returns listOf(glass, orchard.copy(favorite = true), bricks)
        write.complete(Unit)
        val read = vm.awaitState { it.pendingFavorites.isEmpty() }
        assertEquals(listOf(orchard.path), read.favorites.map { it.page.path })
    }

    @Test
    fun `a star saved, then unstarred on its page before the tab reloads, follows its page`() = runTest(testDispatcher) {
        coEvery { games.pages() } returns listOf(glass, orchard)
        coEvery { games.setFavorite(any(), any(), any()) } coAnswers { ticks.value += 1; true }
        val vm = viewModel()
        val tab = backgroundScope.launch { vm.watch() }
        vm.awaitState { !it.loading }

        // Starred, and the tab left before its reload: no load reads the starred page back.
        vm.toggleFavorite(orchard)
        tab.cancel()
        runCurrent()
        assertEquals(mapOf(orchard.path to true), vm.state.value.pendingFavorites)

        // Unstarred with the game page's heart, then back on the tab: its first load follows the page.
        ticks.value += 1
        backgroundScope.launch { vm.watch() }
        val back = vm.awaitState { it.pendingFavorites.isEmpty() }
        assertTrue(back.favorites.isEmpty())
        assertEquals(listOf(orchard.path), back.groups[GameGroup.BACKLOG].orEmpty().map { it.page.path })
    }

    @Test
    fun `the running game's pinned build is on the tab, none without a session`() = runTest(testDispatcher) {
        val build = GuideNote("30_Areas/Games/Glass_Tower/Builds/Ember duelist.md", GuideKind.BUILD, "Ember duelist", "Ember duelist", null, pinned = true)
        coEvery { games.pinnedBuild(glass) } returns build
        val vm = viewModel()
        backgroundScope.launch { vm.watch() }
        assertNull(vm.awaitState { !it.loading }.runningBuild)

        running.value = RunningGame(1_794_686_400_000L, glass.path)
        assertEquals(build, vm.awaitState { it.running != null }.runningBuild)
    }
}
