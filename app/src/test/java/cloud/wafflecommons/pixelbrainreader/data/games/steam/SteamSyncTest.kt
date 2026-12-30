package cloud.wafflecommons.pixelbrainreader.data.games.steam

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementRecord
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.ComeBack
import cloud.wafflecommons.pixelbrainreader.data.games.FetchedAchievement
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GamePages
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.LibraryWriter
import cloud.wafflecommons.pixelbrainreader.data.games.LinksRead
import cloud.wafflecommons.pixelbrainreader.data.games.NewGamePage
import cloud.wafflecommons.pixelbrainreader.data.games.PageCandidate
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSection
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The Steam sync's order and its failure rules (15.1), with Steam, the account and the vault mocked: the Xbox sync's frame. */
class SteamSyncTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val now = Instant.parse("2026-12-30T22:40:00Z").toEpochMilli()
    private val clock: () -> Long = { now }
    private val access = SteamAccess("0123456789ABCDEF".repeat(2), "76561190000000001")
    private val ring = "1001"
    private val bricks = "1002"
    private val tower = "1003"
    private val page = GamePage("30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md", "Ring of Ash", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null)

    private fun game(id: String, name: String, minutes: Long = 0, lastPlayed: String? = null, achievements: Boolean = true) = SteamGame(
        appid = id.toLong(), name = name, minutes = minutes, lastPlayed = lastPlayed?.let { Instant.parse(it).epochSecond } ?: 0,
        hasAchievements = achievements, cover = "library_600x900.jpg"
    )

    private fun earned(id: String, at: String?) =
        FetchedAchievement(id, "The $id", "", 0, secret = false, earned = at != null, unlockedAt = at?.let(Instant::parse))

    private val account: SteamAccount = mockk(relaxUnitFun = true) {
        coEvery { access() } returns access
        coEvery { isConnected() } returns true
        coEvery { baselinePending() } returns false
    }
    private val client: SteamClient = mockk {
        coEvery { games(any()) } returns listOf(game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"))
        coEvery { achievements(any(), any()) } returns emptyList()
    }
    private val games: GamesRepository = mockk(relaxed = true) {
        coEvery { pages() } returns listOf(page)
        coEvery { linksRead() } returns LinksRead(GameLinks(), readable = true)
        coEvery { updateLinks(any()) } returns GameLinks()
        coEvery { steamSnapshot() } returns null
        coEvery { saveSteamSnapshot(any()) } returns true
        coEvery { achievementSet(GameConsole.STEAM, any()) } returns null
        coEvery { saveAchievementSet(GameConsole.STEAM, any()) } returns true
        coEvery { addSessions(any()) } returns emptySet()
        coEvery { notePathsUnder(any()) } returns emptyList()
        coEvery { otherTemplate() } returns null
        coEvery { createPages(any()) } answers { firstArg<List<NewGamePage>>().mapNotNull { GamePages.parse(it.plan.path, it.content) } }
        coEvery { editPage(any(), any()) } returns true
    }
    private val dashboard: DailyDashboardRepository = mockk(relaxed = true)
    private val library: PlatformLibrary = mockk { coEvery { comeBack(any(), any()) } returns ComeBack.Done(0) }
    private val git = GitSyncCoordinator()
    private val sync = SteamSync(account, client, games, git, dashboard, library)

    private fun lastSync(vararg titles: SteamTitleState) = SteamSnapshot("2026-12-29T22:40:00Z", titles.toList())
    private fun linked(vararg links: Pair<String, String>) =
        LinksRead(links.fold(GameLinks()) { acc, (id, path) -> acc.linkConsole(GameConsole.STEAM, id, path) }, readable = true)

    private suspend fun run() = sync.sync(now, zone, writeClock = clock)

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    // --- The play ---------------------------------------------------------------------------------------

    @Test
    fun `the first sync records what is there and no session`() = runTest {
        coEvery { client.games(any()) } returns listOf(game(ring, "RING  OF ASH", 1220, "2026-12-30T21:13:45Z"), game(tower, "Glass Tower", achievements = false))

        val summary = run().getOrThrow()

        assertEquals(2, summary.titles)
        assertEquals(0, summary.sessions)
        coVerify { games.addSessions(emptyList()) }
        coVerify {
            games.saveSteamSnapshot(match { s ->
                val (played, never) = s.titles
                s.syncedAt == "2026-12-30T22:40:00Z" && played.name == "RING OF ASH" && played.minutesPlayed == 1220L &&
                    played.lastPlayed == "2026-12-30T21:13:45Z" && played.imageUrl == SteamImages.cover(ring, "library_600x900.jpg") &&
                    // Never opened: listed all the same, for the Games tab.
                    never.titleId == tower && never.minutesPlayed == 0L && never.lastPlayed == null && !never.hasAchievements
            })
        }
        coVerify { account.setStatus(SteamStatus(true, now)) }
    }

    @Test
    fun `the next sync turns the minutes added into a session that ends when Steam says, the snapshot last`() = runTest {
        coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1100, lastPlayed = "2026-12-28T20:00:00Z"))
        val added = slot<List<GameSessionRecord>>()
        coEvery { games.addSessions(capture(added)) } returns setOf(LocalDate.of(2026, 12, 30))

        assertTrue(run().isSuccess)

        val session = added.captured.single()
        assertEquals(120, session.minutes)
        assertEquals("2026-12-30", session.date)
        // Its last session ended at 22:13 in Paris.
        assertEquals("20:13", session.start)
        assertEquals("steam:$ring:2026-12-29T22:40:00Z", session.id)
        assertEquals(GameSessionRecord.SOURCE_STEAM, session.source)
        coVerifyOrder {
            games.createPages(any())
            games.updateLinks(any())
            games.addSessions(any())
            dashboard.ensureDay(LocalDate.of(2026, 12, 30))
            dashboard.burnToDisk(LocalDate.of(2026, 12, 30))
            games.saveSteamSnapshot(any())
        }
    }

    @Test
    fun `an account just connected starts from now, until a snapshot is saved`() = runTest {
        coEvery { account.baselinePending() } returns true
        // The snapshot found is from before, of another account maybe: its games don't stay, nor its counts.
        coEvery { games.steamSnapshot() } returns lastSync(
            SteamTitleState(ring, "RING OF ASH", minutesPlayed = 100, achievementsAt = "2026-12-30T21:13:45Z", earned = 9, total = 10),
            SteamTitleState("9999", "Someone Else's", minutesPlayed = 600)
        )
        coEvery { client.achievements(any(), ring) } returns listOf(earned("A", "2026-12-30T21:00:00Z"), earned("B", null))
        coEvery { games.saveSteamSnapshot(any()) } returns false
        assertEquals(0, run().getOrThrow().sessions)
        coVerify { games.addSessions(emptyList()) }
        coVerify(exactly = 0) { account.baselineSaved() }

        coEvery { games.saveSteamSnapshot(any()) } returns true
        assertEquals(0, run().getOrThrow().sessions)
        coVerifyOrder {
            games.saveSteamSnapshot(match { s -> s.titles.single().let { it.titleId == ring && it.earned == 1 && it.total == 2 } })
            account.baselineSaved()
        }
    }

    @Test
    fun `a library shown without any play is no baseline yet`() = runTest {
        // What Steam may answer while the play time is hidden: every game, none ever played.
        coEvery { account.baselinePending() } returns true
        coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH"), game(tower, "Glass Tower"))
        assertTrue(run().isSuccess)
        coVerify(exactly = 1) { games.saveSteamSnapshot(any()) }
        coVerify(exactly = 0) { account.baselineSaved() }

        // The day it shows the totals, they are the baseline: no session.
        coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH"), SteamTitleState(tower, "Glass Tower"))
        coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"), game(tower, "Glass Tower"))
        assertEquals(0, run().getOrThrow().sessions)
        coVerify(exactly = 1) { account.baselineSaved() }
    }

    @Test
    fun `a total Steam leaves out keeps the last one, and its return is no play`() = runTest {
        coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1100, lastPlayed = "2026-12-28T20:00:00Z"))
        coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH"), game(tower, "Glass Tower"))
        val saved = mutableListOf<SteamSnapshot>()
        coEvery { games.saveSteamSnapshot(capture(saved)) } returns true
        assertEquals(0, run().getOrThrow().sessions)
        assertEquals(listOf(1100L, 0L), saved.last().titles.map { it.minutesPlayed })

        // Back at the next sync, with an evening more: that evening alone counts.
        coEvery { games.steamSnapshot() } returns saved.last()
        coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH", 1145, "2026-12-30T21:13:45Z"))
        assertEquals(1, run().getOrThrow().sessions)
        coVerify { games.addSessions(match { it.singleOrNull()?.minutes == 45 }) }
    }

    @Test
    fun `play whose end Steam hasn't said yet ends at this sync, not with the session before`() = runTest {
        val added = mutableListOf<List<GameSessionRecord>>()
        coEvery { games.addSessions(capture(added)) } returns emptySet()
        fun lastPlayedStays(at: String) {
            coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1130, lastPlayed = at))
            coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH", 1220, at))
        }
        // Still running at 23:40 in Paris, an hour and a half in: Steam's time is the one from four days ago.
        lastPlayedStays("2026-12-26T20:00:00Z")
        assertTrue(run().isSuccess)
        assertEquals("2026-12-30" to "22:10", added.last().single().let { it.date to it.start })

        // Over ten minutes before the last sync, its minutes counted after it: that time is its own.
        lastPlayedStays("2026-12-29T22:30:00Z")
        assertTrue(run().isSuccess)
        assertEquals("2026-12-29" to "22:00", added.last().single().let { it.date to it.start })
    }

    @Test
    fun `a played game that left the library keeps its hours, one never opened goes`() = runTest {
        val lent = SteamTitleState("9999", "Free Weekend", minutesPlayed = 300, lastPlayed = "2026-12-20T20:00:00Z")
        coEvery { games.steamSnapshot() } returns
            lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1220), lent, SteamTitleState("8888", "Refunded"))
        assertTrue(run().isSuccess)
        coVerify { games.saveSteamSnapshot(match { s -> s.titles.map { it.titleId } == listOf(ring, "9999") && s.titles[1] == lent }) }
        // Nothing was played since.
        coVerify { games.addSessions(emptyList()) }
    }

    @Test
    fun `sessions that can't be saved keep the old count`() = runTest {
        coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1100))
        coEvery { games.addSessions(any()) } returns null
        assertEquals(LibraryWriter.UNSAVED_MESSAGE, run().exceptionOrNull()?.message)
        coVerify(exactly = 0) { games.saveSteamSnapshot(any()) }
        coVerify { account.setStatus(match { !it.ok && it.kind == SteamException.Kind.API }) }
    }

    // --- The pages ----------------------------------------------------------------------------------------

    @Test
    fun `a played game gets its page with its achievements, one never opened only finds a page already there`() = runTest {
        val towerPage = GamePage("30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null)
        coEvery { games.pages() } returns listOf(page, towerPage)
        coEvery { client.games(any()) } returns listOf(
            game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"), game(bricks, "Brick Wars™", 60, "2026-12-20T20:00:00Z"),
            game(tower, "Glass Tower"), game("1004", "Lantern Bay")
        )
        coEvery { client.achievements(any(), bricks) } returns listOf(earned("ACH_FIRST_BRICK", "2026-11-02T20:10:00Z"), earned("ACH_LAST_BRICK", null))
        val written = slot<List<NewGamePage>>()
        coEvery { games.createPages(capture(written)) } answers { firstArg<List<NewGamePage>>().mapNotNull { GamePages.parse(it.plan.path, it.content) } }
        val change = slot<(GameLinks) -> GameLinks>()
        coEvery { games.updateLinks(capture(change)) } returns GameLinks()

        val summary = run().getOrThrow()

        assertEquals(1, summary.pagesCreated)
        val made = written.captured.single()
        assertEquals("30_Areas/Games/Brick_Wars/Brick_Wars.md", made.plan.path)
        assertEquals(GameConsole.STEAM, made.plan.console)
        // Started on its first achievement, before the last time it was played.
        assertTrue(made.content.contains("\nstarted: '2026-11-02'\n"))
        coVerify {
            games.saveAchievementSet(GameConsole.STEAM, match { it.titleId == bricks && it.achievements.size == 2 && it.earnedCount == 1 })
        }
        val links = change.captured(GameLinks())
        assertEquals(page.path, links.consolePage(GameConsole.STEAM, ring))
        assertEquals(made.plan.path, links.consolePage(GameConsole.STEAM, bricks))
        assertEquals(towerPage.path, links.consolePage(GameConsole.STEAM, tower))
        assertEquals(null, links.consolePage(GameConsole.STEAM, "1004"))
        // Read for the played ones alone, and counted in the snapshot.
        coVerify(exactly = 0) { client.achievements(any(), tower) }
        coVerify { games.saveSteamSnapshot(match { s -> s.titles.first { it.titleId == bricks }.let { it.earned == 1 && it.total == 2 } }) }
    }

    @Test
    fun `a page made before its list was read starts on the last day played once the list comes empty`() = runTest {
        val made = GamePage(
            "30_Areas/Games/Brick_Wars/Brick_Wars.md", "Brick Wars", emptyList(), GameTemplate.OTHER, GameState.PLAYING, null, null, exactName = true
        )
        coEvery { games.pages() } returns listOf(made)
        coEvery { games.linksRead() } returns linked(bricks to made.path)
        coEvery { client.games(any()) } returns listOf(game(bricks, "Brick Wars", 60, "2026-12-20T20:00:00Z"))
        val change = slot<(String) -> String>()
        coEvery { games.editPage(made.path, capture(change)) } returns true

        // Steam lists it with achievements, and has none for it.
        assertTrue(run().isSuccess)

        coVerify(exactly = 1) { client.achievements(any(), bricks) }
        val waiting = "---\ntitle: \"Brick Wars\"\ngame_template: other\nstarted:\n---\n# Brick Wars\n"
        assertTrue(change.captured(waiting).contains("\nstarted: '2026-12-20'\n"))
        // A date there is the owner's.
        val dated = waiting.replace("started:", "started: '2026-05-01'")
        assertEquals(dated, change.captured(dated))
    }

    @Test
    fun `a page gets its Steam section and its ticks from its file`() = runTest {
        val file = AchievementSetFile(
            ring, "RING OF ASH",
            achievements = listOf(
                AchievementRecord("ACH_FIRST_FLAME", "First Flame", "Light a fire.", earnedAt = "2026-11-02T20:10:00Z"),
                AchievementRecord("ACH_LAST_FLAME", "Last Flame")
            )
        )
        coEvery { games.linksRead() } returns linked(ring to page.path)
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns file
        coEvery { games.steamSnapshot() } returns lastSync(readBefore)
        val change = slot<(String) -> String>()
        coEvery { games.editPage(page.path, capture(change)) } returns true

        assertEquals(1, run().getOrThrow().pages)

        // Nothing played since they were read: nothing asked again.
        coVerify(exactly = 0) { client.achievements(any(), any()) }
        val before = "---\ntitle: \"Ring of Ash\"\ngame_template: souls-like\n---\n# Ring of Ash\n\n- [ ] Light it <!--achievement:$ring#ACH_FIRST_FLAME-->\n"
        assertEquals(
            "---\ntitle: \"Ring of Ash\"\ngame_template: souls-like\n---\n# Ring of Ash\n\n" +
                "- [x] Light it ✅ 2026-11-02 <!--achievement:$ring#ACH_FIRST_FLAME-->\n\n" +
                SteamSection.HEADING + "\n\n*1 of 2 achievements · 50 %*\n\n- ${SteamSection.ICON} First Flame — 2026-11-02\n",
            change.captured(before)
        )
    }

    @Test
    fun `connected again, its pages come back before a page is looked at`() = runTest {
        val played = slot<(GameLinks) -> List<PageCandidate>>()
        coEvery { client.games(any()) } returns listOf(game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"), game(tower, "Glass Tower"))
        coEvery { library.comeBack(GameConsole.STEAM, capture(played)) } answers {
            assertFalse("it takes the git lock itself", git.mutex.isLocked)
            ComeBack.Done(3)
        }
        assertEquals(3, run().getOrThrow().pagesBack)
        assertEquals("the played ones", listOf("RING OF ASH"), played.captured(GameLinks()).map { it.name })
        coVerifyOrder {
            library.comeBack(GameConsole.STEAM, any())
            games.pages()
            games.createPages(any())
        }
    }

    @Test
    fun `pages that can't come back yet stop the sync before it writes`() = runTest {
        coEvery { library.comeBack(any(), any()) } returns ComeBack.Failed
        assertEquals(PlatformLibrary.NOT_BACK_MESSAGE, run().exceptionOrNull()?.message)
        coVerify(exactly = 0) { games.createPages(any()) }
        coVerify(exactly = 0) { games.addSessions(any()) }
        coVerify(exactly = 0) { games.saveSteamSnapshot(any()) }
        coVerify(exactly = 0) { account.baselineSaved() }
    }

    @Test
    fun `an unreadable links json keeps the play and says so`() = runTest {
        coEvery { games.steamSnapshot() } returns lastSync(SteamTitleState(ring, "RING OF ASH", minutesPlayed = 1100))
        coEvery { games.linksRead() } returns LinksRead(GameLinks(), readable = false)
        assertEquals(SteamException.Kind.LINKS_UNREADABLE, (run().exceptionOrNull() as SteamException).kind)
        coVerify { games.addSessions(match { it.single().minutes == 120 }) }
        coVerify { games.saveSteamSnapshot(any()) }
        coVerify(exactly = 0) { games.createPages(any()) }
        coVerify(exactly = 0) { games.updateLinks(any()) }
        coVerify(exactly = 0) { games.editPage(any(), any()) }
        coVerify(exactly = 0) { client.achievements(any(), any()) }
    }

    // --- The achievements -----------------------------------------------------------------------------------

    /** Ring of Ash as the last sync left it: its achievements read, nothing played since. */
    private val readBefore = SteamTitleState(
        ring, "RING OF ASH", minutesPlayed = 1220, lastPlayed = "2026-12-30T21:13:45Z", hasAchievements = true,
        achievementsAt = "2026-12-30T21:13:45Z", earned = 1, total = 2
    )

    @Test
    fun `achievements are read again once the game was played, or their file isn't what was read`() = runTest {
        val file = AchievementSetFile(
            ring, "RING OF ASH", achievements = listOf(AchievementRecord("A", "A", earnedAt = "2026-12-30T21:00:00Z"), AchievementRecord("B", "B"))
        )
        coEvery { games.linksRead() } returns linked(ring to page.path)
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns file
        coEvery { games.steamSnapshot() } returns lastSync(readBefore)
        assertEquals(0, run().getOrThrow().achievementSets)
        coVerify(exactly = 0) { client.achievements(any(), any()) }

        // Its file was deleted, or lost with a conflict.
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns null
        coEvery { client.achievements(any(), ring) } returns listOf(earned("A", "2026-12-30T21:00:00Z"), earned("B", null))
        assertEquals(1, run().getOrThrow().achievementSets)

        // The one there is older: what was read couldn't be saved over it.
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns file.copy(achievements = file.achievements.map { it.copy(earnedAt = null) })
        assertEquals(1, run().getOrThrow().achievementSets)

        // Played since.
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns file
        coEvery { games.steamSnapshot() } returns lastSync(readBefore.copy(achievementsAt = "2026-12-28T20:00:00Z"))
        assertEquals(1, run().getOrThrow().achievementSets)
        coVerify(exactly = 3) { client.achievements(any(), ring) }
        coVerify { games.saveSteamSnapshot(match { it.titles.single().achievementsAt == "2026-12-30T21:13:45Z" }) }
    }

    @Test
    fun `an empty answer keeps the file, and is asked once`() = runTest {
        val file = AchievementSetFile(ring, "RING OF ASH", achievements = listOf(AchievementRecord("A", "A", earnedAt = "2026-11-02T20:10:00Z")))
        coEvery { games.linksRead() } returns linked(ring to page.path, bricks to "30_Areas/Games/Brick_Wars.md")
        coEvery { games.achievementSet(GameConsole.STEAM, ring) } returns file
        coEvery { games.steamSnapshot() } returns lastSync(readBefore.copy(achievementsAt = null))
        coEvery { client.games(any()) } returns
            listOf(game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"), game(bricks, "Brick Wars", 60, "2026-12-20T20:00:00Z"))
        val saved = mutableListOf<SteamSnapshot>()
        coEvery { games.saveSteamSnapshot(capture(saved)) } returns true

        assertTrue(run().isSuccess)

        coVerify(exactly = 0) { games.saveAchievementSet(GameConsole.STEAM, match { it.titleId == bricks || it.earnedCount != 1 }) }
        val (first, second) = saved.last().titles
        assertEquals(1, first.earned)
        assertEquals(0, second.total)
        coEvery { games.steamSnapshot() } returns saved.last()
        assertTrue(run().isSuccess)
        coVerify(exactly = 1) { client.achievements(any(), ring) }
        coVerify(exactly = 1) { client.achievements(any(), bricks) }
    }

    @Test
    fun `one game's failure is skipped, too many requests stop the reading, and both leave the rest whole`() = runTest {
        coEvery { games.linksRead() } returns linked(ring to page.path, bricks to "30_Areas/Games/Brick_Wars.md")
        coEvery { client.games(any()) } returns
            listOf(game(bricks, "Brick Wars", 60, "2026-12-20T20:00:00Z"), game(ring, "RING OF ASH", 1220, "2026-12-30T21:13:45Z"))
        coEvery { client.achievements(any(), bricks) } returns listOf(earned("A", "2026-11-02T20:10:00Z"))

        // Ring of Ash, played last, is asked first.
        coEvery { client.achievements(any(), ring) } throws SteamException(SteamException.Kind.API, "Steam answered HTTP 500.")
        assertEquals(1, run().getOrThrow().achievementSets)
        listOf(SteamException.Kind.RATE_LIMITED, SteamException.Kind.NETWORK).forEach { kind ->
            coEvery { client.achievements(any(), ring) } throws SteamException(kind, "wait")
            assertEquals(0, run().getOrThrow().achievementSets)
        }
        coVerify(exactly = 1) { client.achievements(any(), bricks) }
        // Not read, so asked again by the next sync.
        coVerify(exactly = 3) { games.saveSteamSnapshot(match { s -> s.titles.first { it.titleId == ring }.achievementsAt == null }) }
    }

    @Test
    fun `a key refused half-way stops the sync with nothing written`() = runTest {
        coEvery { games.linksRead() } returns linked(ring to page.path)
        coEvery { client.achievements(any(), any()) } throws SteamException(SteamException.Kind.KEY_REFUSED, "Steam refuses this key.")
        assertEquals(SteamException.Kind.KEY_REFUSED, (run().exceptionOrNull() as SteamException).kind)
        coVerify { account.setStatus(match { !it.ok && it.needsOwner && it.message == "Steam refuses this key." }) }
        coVerify(exactly = 0) { games.addSessions(any()) }
        coVerify(exactly = 0) { games.saveSteamSnapshot(any()) }
    }

    @Test
    fun `a sync reads so many lists at most, the new pages' first, then the last played`() = runTest {
        val many = (1..SteamSync.MAX_ACHIEVEMENT_TITLES + 5).map { i ->
            game("${2000 + i}", "Game Number $i", 60, Instant.parse("2026-01-01T12:00:00Z").plusSeconds(86_400L * i).toString())
        }
        coEvery { client.games(any()) } returns many + game(ring, "Glass Tower", 60, "2025-01-01T12:00:00Z")
        coEvery { games.linksRead() } returns linked(*many.map { "${it.appid}" to "30_Areas/Games/G${it.appid}.md" }.toTypedArray())
        val asked = mutableListOf<String>()
        coEvery { client.achievements(any(), capture(asked)) } returns listOf(earned("A", null))

        assertTrue(run().isSuccess)

        assertEquals(SteamSync.MAX_ACHIEVEMENT_TITLES, asked.size)
        // Glass Tower is about to get its page, which starts on its first achievement.
        assertEquals(ring, asked.first())
        assertEquals("${many.last().appid}", asked[1])
        assertFalse("${many.first().appid}" in asked)
    }

    // --- When nothing runs ------------------------------------------------------------------------------------

    @Test
    fun `a read-only device, and one that isn't connected, sync nothing`() = runTest {
        VaultWriteGate.readOnly = true
        assertTrue(run().isFailure)
        VaultWriteGate.readOnly = false
        coEvery { account.access() } returns null
        assertEquals(SteamException.Kind.NOT_CONNECTED, (run().exceptionOrNull() as SteamException).kind)
        coVerify(exactly = 0) { client.games(any()) }
        coVerify(exactly = 0) { account.setStatus(any()) }
        coVerify(exactly = 0) { games.saveSteamSnapshot(any()) }
    }

    @Test
    fun `whatever Steam answers, a sync takes no game out`() = runTest {
        SteamException.Kind.entries.forEach { kind ->
            coEvery { client.games(any()) } throws SteamException(kind, "no")
            assertTrue(run().isFailure)
        }
        coEvery { client.games(any()) } returns emptyList()
        run()
        coVerify(exactly = 0) { library.leave(any()) }
    }

    @Test
    fun `an unexpected failure is said by its type alone`() = runTest {
        coEvery { client.games(any()) } throws IllegalStateException("https://api.steampowered.com/?steamid=${access.profile}")
        val failure = run().exceptionOrNull()
        assertEquals("The Steam sync failed: IllegalStateException.", failure?.message)
        coVerify { account.setStatus(match { it.message == "The Steam sync failed: IllegalStateException." }) }
        assertFalse(sync.syncing.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `disconnected while it ran, a sync leaves no line behind, and one that waited for it does nothing`() = runTest {
        val answer = CompletableDeferred<List<SteamGame>>()
        coEvery { client.games(any()) } coAnswers { answer.await() }
        val first = async { run() }
        runCurrent()
        assertTrue(sync.syncing.value)
        val second = async { run() }
        val waited = async { sync.idle() }
        runCurrent()
        assertFalse("a disconnect waits for the sync under way", waited.isCompleted)

        coEvery { account.isConnected() } returns false
        coEvery { account.access() } returns null
        answer.completeExceptionally(SteamException(SteamException.Kind.KEY_REFUSED, "Steam refuses this key."))

        assertTrue(first.await().isFailure)
        assertTrue(second.await().isFailure)
        waited.await()
        coVerify(exactly = 1) { client.games(any()) }
        coVerify(exactly = 0) { account.setStatus(any()) }
        assertFalse(sync.syncing.value)
    }
}
