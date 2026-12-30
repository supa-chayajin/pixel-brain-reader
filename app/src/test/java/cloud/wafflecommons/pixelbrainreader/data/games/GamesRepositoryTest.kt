package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.repository.AssetRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.utils.VaultFileIndex
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** The games data in an in-memory vault: disk first, corrupt files kept aside, the read-only gate. */
class GamesRepositoryTest {

    private val disk = mutableMapOf<String, String>()
    private val movedAside = mutableListOf<String>()

    /** A real folder for what the repository lists (the sessions folder, a path's case): never the vault. */
    private val root: File = Files.createTempDirectory("games-repository").toFile()
    private val files: FileRepository = mockk {
        coEvery { readFile(any()) } answers { disk[firstArg()] }
        coEvery { saveFileLocally(any(), any()) } answers { disk[firstArg()] = secondArg() }
        coEvery { fileExists(any()) } answers { disk.containsKey(firstArg()) }
        every { moveAsideCorrupt(any()) } answers {
            val path = firstArg<String>()
            movedAside += path
            disk.remove(path)
            File("aside")
        }
        every { getLocalFile(any()) } answers { File(root, firstArg<String>()) }
    }
    private val dao: FileContentDao = mockk {
        coEvery { pathsContaining(any()) } answers { disk.filter { it.value.contains(firstArg<String>()) }.keys.toList() }
        coEvery { pathsUnder(any()) } returns emptyList()
        coEvery { contentsUnder(any()) } returns emptyList()
    }
    private val push: VaultPushScheduler = mockk(relaxed = true)

    /** The vault's pictures (13.4): what the attachment index lists, and their bytes. */
    private val attachments = mutableListOf<String>()
    private val pictures = mutableMapOf<String, ByteArray>()
    private val discovery: VaultDiscoveryRepository = mockk {
        every { observeAttachmentIndex() } answers { flowOf(VaultFileIndex(attachments.toList())) }
    }
    private val assets: AssetRepository = mockk {
        coEvery { writeAt(any(), any()) } answers {
            if (VaultWriteGate.readOnly) {
                false
            } else {
                pictures[firstArg()] = secondArg()
                if (firstArg<String>() !in attachments) attachments += firstArg<String>()
                true
            }
        }
        coEvery { deleteAt(any()) } answers { if (VaultWriteGate.readOnly) false else pictures.remove(firstArg<String>()) != null }
        every { safeFile(any()) } answers { firstArg<String>().takeIf { it in pictures }?.let { File(root, it) } }
    }
    private val repository = GamesRepository(files, dao, push, GitSyncCoordinator(), discovery, assets)

    private val pagePath = "30_Areas/Games/Ring/Ring.md"
    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        disk[pagePath] = "---\ntitle: \"Ring of Ash\"\ndate_updated: '2026-11-01'\ngame_template: souls-like\ngame_state: backlog\n---\n# Ring of Ash\n"
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
        root.deleteRecursively()
    }

    private fun record(id: String, date: String, start: String, minutes: Int) =
        GameSessionRecord(id, date, start, minutes, GameSessionRecord.SOURCE_MANUAL, page = pagePath)

    @Test
    fun `pages are found by their key and read from disk`() = runTest {
        assertEquals(listOf("Ring of Ash"), repository.pages().map { it.title })
        assertTrue(repository.setState(pagePath, GameState.PLAYING, LocalDate.of(2026, 11, 14)))
        assertEquals(GameState.PLAYING, repository.page(pagePath)!!.state)
        assertTrue(disk.getValue(pagePath).contains("started: '2026-11-14'"))
        verify { push.requestPush() }
    }

    @Test
    fun `sessions are merged by id into their month, read from disk first`() = runTest {
        disk[GameFiles.sessions("2026-11")] = """{"sessions":[{"id":"desk","date":"2026-11-02","start":"20:00","minutes":30,"source":"manual","page":"$pagePath"}]}"""
        val days = repository.addSessions(listOf(record("a", "2026-11-14", "21:00", 60), record("b", "2026-12-01", "10:00", 15)))
        assertEquals(setOf(LocalDate.of(2026, 11, 14), LocalDate.of(2026, 12, 1)), days)
        // What another device wrote stays: the month was read before being written.
        assertEquals(listOf("desk", "a"), repository.sessions(java.time.YearMonth.of(2026, 11)).map { it.id })
        repository.addSessions(listOf(record("a", "2026-11-14", "21:00", 75)))
        assertEquals(75, repository.sessions(java.time.YearMonth.of(2026, 11)).single { it.id == "a" }.minutes)
        assertEquals(2, repository.sessionsBetween(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)).size)
    }

    @Test
    fun `an unreadable file is moved aside, never overwritten in place`() = runTest {
        disk[GameFiles.sessions("2026-11")] = "{not json"
        assertEquals(setOf(LocalDate.of(2026, 11, 14)), repository.addSessions(listOf(record("a", "2026-11-14", "21:00", 60))))
        assertEquals(listOf(GameFiles.sessions("2026-11")), movedAside)
        assertEquals(listOf("a"), repository.sessions(YearMonth.of(2026, 11)).map { it.id })
    }

    @Test
    fun `a read-only device writes nothing`() = runTest {
        VaultWriteGate.readOnly = true
        assertNull(repository.addSessions(listOf(record("a", "2026-11-14", "21:00", 60))))
        assertFalse(repository.setState(pagePath, GameState.DONE))
        assertNull(repository.updateLinks { it.link("PPSA1", pagePath) })
        assertFalse(disk.keys.any { it.startsWith(GameFiles.FOLDER) })
    }

    @Test
    fun `the day's lines come from the sessions, and a past day's note gets its line within a week`() = runTest {
        repository.addSessions(listOf(record("a", "2026-11-13", "21:00", 155)))
        val lines = repository.linesFor(LocalDate.of(2026, 11, 13))
        assertEquals(LocalTime.of(21, 0), lines.single().time)
        assertEquals("🎮 Ring of Ash · 2 h 35 <!--game:Ring-->", lines.single().text)

        val note = GamesRepository.journalPath(LocalDate.of(2026, 11, 13))
        disk[note] = "# 2026-11-13\n\n## 🗓️ Timeline\n\n- 20:00 Dinner\n\n## 📝 Journal\n\n*No tasks*\n"
        assertTrue(repository.applyPastDay(LocalDate.of(2026, 11, 13), today = LocalDate.of(2026, 11, 14)))
        assertTrue(disk.getValue(note).contains("- 20:00 Dinner\n- 21:00 🎮 Ring of Ash · 2 h 35 <!--game:Ring-->\n"))
        // Today is the burn's, and older than a week is left alone.
        assertFalse(repository.applyPastDay(LocalDate.of(2026, 11, 14), today = LocalDate.of(2026, 11, 14)))
        assertFalse(repository.applyPastDay(LocalDate.of(2026, 11, 1), today = LocalDate.of(2026, 11, 14)))
    }

    @Test
    fun `a relinked page's old line goes when its day is edited again`() = runTest {
        // 13.4 review: the sessions of a page that's gone, linked to Ring since; the old line names no page.
        repository.addSessions(listOf(record("a", "2026-11-13", "21:00", 60)))
        val note = GamesRepository.journalPath(LocalDate.of(2026, 11, 13))
        disk[note] = "# 2026-11-13\n\n## 🗓️ Timeline\n\n- 21:00 🎮 Old Name · 1 h <!--game:Old_Name-->\n\n## 📝 Journal\n\n*No tasks*\n"
        assertTrue(repository.applyPastDay(LocalDate.of(2026, 11, 13), today = LocalDate.of(2026, 11, 14), replacingKeys = setOf("Old_Name")))
        val content = disk.getValue(note)
        assertFalse(content.contains("<!--game:Old_Name-->"))
        assertEquals(1, content.lines().count { it.contains("<!--game:Ring-->") })
    }

    @Test
    fun `a fixed session replaces the old one in one write, and a vanished one is refused`() = runTest {
        val old = record("manual:1", "2026-11-15", "21:00", 540)
        val other = record("manual:2", "2026-11-14", "20:00", 60)
        repository.addSessions(listOf(old, other))
        val fixed = old.copy(id = "manual:3", start = "21:30", minutes = 150)
        assertTrue(repository.replaceSession(old, fixed))
        val month = repository.sessions(java.time.YearMonth.of(2026, 11))
        assertEquals(listOf("manual:2", "manual:3"), month.map { it.id })
        assertEquals(150, month.last().minutes)
        assertFalse(repository.replaceSession(old, fixed.copy(minutes = 10)))
        assertEquals(150, repository.sessions(java.time.YearMonth.of(2026, 11)).last().minutes)

        assertTrue(repository.removeSession("manual:3", LocalDate.of(2026, 11, 15)))
        assertEquals(listOf("manual:2"), repository.sessions(java.time.YearMonth.of(2026, 11)).map { it.id })
    }

    @Test
    fun `the console's play time is one frontmatter line, read back by the page`() = runTest {
        assertTrue(repository.setPlayedBefore(pagePath, 228.5, LocalDate.of(2026, 11, 16)))
        assertTrue(disk.getValue(pagePath).contains("\nplayed_before: 228.5\n---\n"))
        assertEquals(228.5, repository.page(pagePath)!!.playedBefore!!, 0.0)
        VaultWriteGate.readOnly = true
        assertFalse(repository.setPlayedBefore(pagePath, 10.0, LocalDate.of(2026, 11, 16)))
    }

    // --- 13.3: maps (ME4) ------------------------------------------------------------------

    private val today = LocalDate.of(2026, 11, 27)
    private val mapPage = "---\ntitle: \"Ring of Ash\"\ndate_updated: '2026-11-01'\ngame_template: souls-like\n" +
        "game_maps:\n  - \"https://ringofash.wiki.example.com/Maps\"\n---\n# Ring of Ash\n"

    @Test
    fun `a map edit reads the page from disk first`() = runTest {
        disk[pagePath] = mapPage
        val seen = repository.page(pagePath)!!
        // Meanwhile the desktop adds a map and a line to the page.
        disk[pagePath] = mapPage
            .replace("game_maps:\n", "game_maps:\n  - \"Desk | https://desk.example.com/Map\"\n")
            .replace("# Ring of Ash\n", "# Ring of Ash\n\nFrom the desktop.\n")
        assertEquals(MapEditResult.SAVED, repository.addMap(seen.path, "https://two.example.org/Maps", "Maps (images)", today))
        val written = disk.getValue(pagePath)
        assertTrue(
            written.contains(
                "game_maps:\n  - \"Desk | https://desk.example.com/Map\"\n  - \"https://ringofash.wiki.example.com/Maps\"\n" +
                    "  - \"Maps (images) | https://two.example.org/Maps\"\n---\n"
            )
        )
        assertTrue(written.contains("From the desktop."))
        assertTrue(written.contains("date_updated: '2026-11-27'"))
        verify { push.requestPush() }

        assertEquals(MapEditResult.SAVED, repository.makeMainMap(pagePath, "https://two.example.org/Maps", today))
        assertEquals("https://two.example.org/Maps", repository.page(pagePath)!!.maps.first().url)
        assertEquals(MapEditResult.SAVED, repository.changeMap(pagePath, "https://two.example.org/Maps", "https://two.example.org/World", "World", today))
        assertEquals(MapEditResult.SAVED, repository.removeMap(pagePath, "https://desk.example.com/Map", today))
        assertEquals(
            listOf("https://two.example.org/World", "https://ringofash.wiki.example.com/Maps"),
            repository.page(pagePath)!!.maps.map { it.url }
        )
        assertEquals("World", repository.page(pagePath)!!.maps.first().given)
        // What the edit refuses, it doesn't write.
        val before = disk.getValue(pagePath)
        assertEquals(MapEditResult.ALREADY_THERE, repository.addMap(pagePath, "https://two.example.org/World", null, today))
        assertEquals(MapEditResult.NOT_PUBLIC_HTTPS, repository.addMap(pagePath, "http://two.example.org/World", null, today))
        assertEquals(before, disk.getValue(pagePath))
    }

    @Test
    fun `map edits refuse on a read-only device and write nothing`() = runTest {
        disk[pagePath] = mapPage
        VaultWriteGate.readOnly = true
        assertEquals(MapEditResult.READ_ONLY, repository.addMap(pagePath, "https://two.example.org/Maps", null, today))
        assertEquals(MapEditResult.READ_ONLY, repository.changeMap(pagePath, "https://ringofash.wiki.example.com/Maps", "https://two.example.org/Maps", null, today))
        assertEquals(MapEditResult.READ_ONLY, repository.removeMap(pagePath, "https://ringofash.wiki.example.com/Maps", today))
        assertEquals(MapEditResult.READ_ONLY, repository.makeMainMap(pagePath, "https://ringofash.wiki.example.com/Maps", today))
        assertEquals(mapPage, disk.getValue(pagePath))
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }
    }

    @Test
    fun `a vanished page is gone`() = runTest {
        disk[pagePath] = mapPage
        assertEquals(MapEditResult.GONE, repository.addMap("30_Areas/Games/Gone/Gone.md", "https://two.example.org/Maps", null, today))
        // A map no longer on the page is gone too, and nothing is written.
        assertEquals(MapEditResult.GONE, repository.removeMap(pagePath, "https://not.there.example.com/x", today))
        assertEquals(MapEditResult.GONE, repository.changeMap(pagePath, "https://not.there.example.com/x", "https://two.example.org/Maps", null, today))
        assertEquals(mapPage, disk.getValue(pagePath))
        // A save that fails says so.
        coEvery { files.saveFileLocally(any(), any()) } throws java.io.IOException("disk full")
        assertEquals(MapEditResult.FAILED, repository.addMap(pagePath, "https://two.example.org/Maps", null, today))
        assertEquals(mapPage, disk.getValue(pagePath))
    }

    // --- 13.3: Xbox files and created pages -------------------------------------------------

    @Test
    fun `xbox snapshot and achievement files round-trip, an unreadable one moved aside`() = runTest {
        val snapshot = XboxSnapshot(
            syncedAt = "2026-11-27T22:40:00Z",
            complete = false,
            titles = listOf(
                XboxTitleState(
                    "1915865634", "Ring of Ash", mediaItemType = "Application", achievementSource = 2,
                    minutesPlayed = 1220, lastPlayed = "2026-11-27T21:13:45.441193600Z", currentAchievements = 22
                ),
                XboxTitleState("1234567890", "Brick Wars", visible = false)
            )
        )
        assertTrue(repository.saveXboxSnapshot(snapshot))
        assertEquals(snapshot, repository.xboxSnapshot())
        val raw = disk.getValue(GameFiles.XBOX_SNAPSHOT)
        assertTrue(raw.contains("\"complete\": false"))
        // A default isn't written: an unknown play time stays unknown, never 0.
        assertFalse(raw.contains("\"totalGamerscore\""))
        assertEquals(1, Regex("\"visible\"").findAll(raw).count())

        val file = AchievementSetFile(
            "1915865634", "Ring of Ash", 2,
            listOf(
                AchievementRecord("1", "First Steps", "Finish the prologue.", gamerscore = 10, earnedAt = "2026-11-02T20:10:00Z"),
                AchievementRecord("2", "The Hidden Boss", gamerscore = 50, secret = true)
            )
        )
        assertTrue(repository.saveAchievementSet(GameConsole.XBOX, file))
        assertEquals(file, repository.achievementSet(GameConsole.XBOX, "1915865634"))
        assertTrue(disk.containsKey("10_Journal/data/games/xbox/1915865634.json"))
        assertNull(repository.achievementSet(GameConsole.XBOX, "999"))
        assertEquals(1, file.earnedCount)
        assertEquals(10, file.earnedGamerscore)
        assertEquals(60, file.totalGamerscore)

        // An unreadable snapshot is moved aside before the next one is written.
        disk[GameFiles.XBOX_SNAPSHOT] = "{not json"
        assertNull(repository.xboxSnapshot())
        assertTrue(repository.saveXboxSnapshot(snapshot))
        assertEquals(listOf(GameFiles.XBOX_SNAPSHOT), movedAside)
        assertEquals(snapshot, repository.xboxSnapshot())
    }

    @Test
    fun `what 15-0 kept in its two folders is read there, then moves to each platform's own (15-1)`() = runTest {
        coEvery { files.filesUnder(any()) } answers { disk.keys.filter { it.startsWith(firstArg<String>() + "/") }.sorted() }
        coEvery { files.moveOnDisk(any(), any()) } answers {
            disk[secondArg()] = disk.remove(firstArg<String>())!!
            Result.success(Unit)
        }
        coEvery { assets.deleteAt(any()) } answers { disk.remove(firstArg<String>()) != null }
        coEvery { assets.deleteFolderIfEmpty(any()) } returns true
        coEvery { discovery.reindexAll(any()) } returns emptyList()
        val folder = "10_Journal/data/games"
        disk["$folder/trophies/NPWR1_00.json"] = """{"set":"NPWR1_00","service":"trophy2","title":"Ring of Ash"}"""
        disk["$folder/achievements/1001.json"] = """{"titleId":"1001","title":"Brick Wars"}"""
        // One a sync has already written in the new place: the newer one.
        disk["$folder/achievements/1002.json"] = """{"titleId":"1002","title":"Glass Tower, before"}"""
        disk["$folder/xbox/1002.json"] = """{"titleId":"1002","title":"Glass Tower"}"""
        suspend fun titles() =
            listOf(repository.trophySet("NPWR1_00")?.title, repository.achievementSet(GameConsole.XBOX, "1001")?.title, repository.achievementSet(GameConsole.XBOX, "1002")?.title)
        val expected = listOf("Ring of Ash", "Brick Wars", "Glass Tower")
        assertEquals(expected, titles())
        // Steam came after them: Xbox's old folder is never read for it.
        assertNull(repository.achievementSet(GameConsole.STEAM, "1001"))

        // A device that doesn't write the vault reads them where they are.
        VaultWriteGate.readOnly = true
        repository.moveOldAchievements()
        assertTrue(disk.containsKey("$folder/trophies/NPWR1_00.json"))
        VaultWriteGate.readOnly = false

        val before = repository.changes.value
        repository.moveOldAchievements()

        assertEquals(
            listOf("$folder/playstation/NPWR1_00.json", "$folder/xbox/1001.json", "$folder/xbox/1002.json"),
            disk.keys.filter { it.startsWith("$folder/") }.sorted()
        )
        assertEquals(expected, titles())
        coVerify { assets.deleteFolderIfEmpty("$folder/trophies") }
        coVerify { assets.deleteFolderIfEmpty("$folder/achievements") }
        verify(exactly = 1) { push.requestPush() }
        assertEquals(before + 1, repository.changes.value)

        // Nothing left to move: the next syncs do nothing.
        repository.moveOldAchievements()
        coVerify(exactly = 1) { discovery.reindexAll(any()) }
        assertEquals(before + 1, repository.changes.value)
    }

    @Test
    fun `an old file that can't move is still read, and the sync goes on (15-1)`() = runTest {
        val old = "10_Journal/data/games/achievements/1001.json"
        disk[old] = """{"titleId":"1001","title":"Brick Wars"}"""
        coEvery { files.filesUnder(any()) } answers { disk.keys.filter { it.startsWith(firstArg<String>() + "/") }.sorted() }
        coEvery { files.moveOnDisk(any(), any()) } returns Result.failure(IOException("no"))
        coEvery { assets.deleteFolderIfEmpty(any()) } returns false
        repository.moveOldAchievements()
        assertEquals("Brick Wars", repository.achievementSet(GameConsole.XBOX, "1001")?.title)
        // Nothing moved: nothing to push.
        verify(exactly = 0) { push.requestPush() }
        coEvery { files.filesUnder(any()) } throws IOException("the folder can't be read")
        repository.moveOldAchievements()
        assertTrue(disk.containsKey(old))
    }

    @Test
    fun `an old file stays, and is read, until the one in its new place reads (15-1)`() = runTest {
        coEvery { files.filesUnder(any()) } answers { disk.keys.filter { it.startsWith(firstArg<String>() + "/") }.sorted() }
        coEvery { assets.deleteAt(any()) } answers { disk.remove(firstArg<String>()) != null }
        coEvery { assets.deleteFolderIfEmpty(any()) } returns false
        coEvery { discovery.reindexAll(any()) } returns emptyList()
        val old = "10_Journal/data/games/trophies/NPWR1_00.json"
        val new = "10_Journal/data/games/playstation/NPWR1_00.json"
        disk[old] = """{"set":"NPWR1_00","service":"trophy2","title":"Ring of Ash"}"""
        // Left blank, or broken by a merge on the desktop.
        listOf("", "<<<<<<< HEAD\n{").forEach { broken ->
            disk[new] = broken
            repository.moveOldAchievements()
            assertEquals("Ring of Ash", repository.trophySet("NPWR1_00")?.title)
            assertTrue(disk.containsKey(old))
        }
        verify(exactly = 0) { push.requestPush() }

        assertTrue(repository.saveTrophySet(TrophySetFile("NPWR1_00", "trophy2", title = "Ring of Ash, read again")))
        repository.moveOldAchievements()
        assertFalse(disk.containsKey(old))
        assertEquals("Ring of Ash, read again", repository.trophySet("NPWR1_00")?.title)
    }

    @Test
    fun `steam's snapshot and achievement files round-trip, beside Xbox's and never over them (15-1)`() = runTest {
        val snapshot = SteamSnapshot(
            "2026-12-30T05:00:00Z",
            listOf(
                SteamTitleState(
                    "1001", "Ring of Ash", minutesPlayed = 1220, lastPlayed = "2026-12-29T21:13:45Z", hasAchievements = true,
                    achievementsAt = "2026-12-29T21:13:45Z", earned = 1, total = 2
                ),
                SteamTitleState("1002", "Glass Tower")
            )
        )
        assertTrue(repository.saveSteamSnapshot(snapshot))
        assertEquals(snapshot, repository.steamSnapshot())
        assertTrue(disk.containsKey("10_Journal/data/games/steam.json"))

        // The same number on Xbox is another game: a folder each.
        fun file(name: String) = AchievementSetFile("1001", name, achievements = listOf(AchievementRecord("ACH_A", "First Flame", earnedAt = "2026-11-02T20:10:00Z")))
        assertTrue(repository.saveAchievementSet(GameConsole.XBOX, file("Brick Wars")))
        assertTrue(repository.saveAchievementSet(GameConsole.STEAM, file("Ring of Ash")))
        assertEquals("Ring of Ash", repository.achievementSet(GameConsole.STEAM, "1001")?.title)
        assertEquals("Brick Wars", repository.achievementSet(GameConsole.XBOX, "1001")?.title)
        assertTrue(disk.containsKey("10_Journal/data/games/steam/1001.json"))

        disk[GameFiles.STEAM_SNAPSHOT] = "{not json"
        assertNull(repository.steamSnapshot())
        assertTrue(repository.saveSteamSnapshot(snapshot))
        assertEquals(listOf(GameFiles.STEAM_SNAPSHOT), movedAside)
        VaultWriteGate.readOnly = true
        assertFalse(repository.saveSteamSnapshot(SteamSnapshot()))
        assertEquals(snapshot, repository.steamSnapshot())
    }

    @Test
    fun `pages are created, never over a file, and nothing on a read-only device`() = runTest {
        val plan = PagePlan("30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), listOf("1915865634"), GameConsole.XBOX)
        val page = GamePageCreation.render(plan, null, null, today)
        val overwrite = NewGamePage(plan.copy(path = pagePath, title = "Ring of Ash"), "---\ngame_template: other\n---\n# Overwritten\n")
        val created = repository.createPages(listOf(page, overwrite))
        assertEquals(listOf(plan.path), created.map { it.path })
        assertTrue(created.single().exactName)
        assertEquals(page.content, disk.getValue(plan.path))
        assertFalse(disk.getValue(pagePath).contains("Overwritten"))
        verify { push.requestPush() }
        assertTrue(repository.createPages(emptyList()).isEmpty())

        VaultWriteGate.readOnly = true
        val other = NewGamePage(plan.copy(path = "30_Areas/Games/Other/Other.md"), page.content)
        assertTrue(repository.createPages(listOf(other)).isEmpty())
        assertFalse(disk.containsKey("30_Areas/Games/Other/Other.md"))
    }

    @Test
    fun `the Other template and the notes under a folder are read for page creation`() = runTest {
        assertNull(repository.otherTemplate())
        disk[GamePageCreation.TEMPLATE_PATH] = "---\ngame_template: other\n---\n# {{title}}\n"
        assertEquals("---\ngame_template: other\n---\n# {{title}}\n", repository.otherTemplate())
        coEvery { dao.pathsUnder("30_Areas/Games/") } returns listOf("30_Areas/Games/Ring/Ring.md")
        coEvery { dao.pathsUnder("") } returns listOf("Ring/Ring.md")
        assertEquals(listOf("30_Areas/Games/Ring/Ring.md"), repository.notePathsUnder("30_Areas/Games"))
        assertEquals(listOf("Ring/Ring.md"), repository.notePathsUnder(""))
        coEvery { dao.pathsUnder("Broken/") } throws IllegalStateException("database closed")
        assertTrue(repository.notePathsUnder("Broken").isEmpty())
    }

    @Test
    fun `the resolver finds Xbox sessions through Xbox links only`() = runTest {
        val ring = repository.page(pagePath)!!
        val links = GameLinks().linkConsole(GameConsole.XBOX, "1915865634", pagePath)
        val resolve = repository.resolver(listOf(ring), links)
        assertEquals(ring, resolve(GameSessionRecord("x", "2026-11-27", "20:00", 30, GameSessionRecord.SOURCE_XBOX, titleId = "1915865634")))
        assertNull(resolve(GameSessionRecord("p", "2026-11-27", "20:00", 30, GameSessionRecord.SOURCE_PSN, titleId = "1915865634")))
        assertEquals(ring, resolve(record("m", "2026-11-27", "20:00", 30)))
        // A line per console's record; the day's play adds both up.
        repository.updateLinks { it.link("PPSA00001_00", pagePath).linkConsole(GameConsole.XBOX, "1915865634", pagePath) }
        repository.addSessions(
            listOf(
                GameSessionRecord("psn:PPSA00001_00:a", "2026-11-27", "20:00", 60, GameSessionRecord.SOURCE_PSN, titleId = "PPSA00001_00"),
                GameSessionRecord("xbox:1915865634:a", "2026-11-27", "22:00", 45, GameSessionRecord.SOURCE_XBOX, titleId = "1915865634")
            )
        )
        val lines = repository.dayLines(LocalDate.of(2026, 11, 27))
        assertEquals(listOf(LocalTime.of(20, 0), LocalTime.of(22, 0)), lines.map { it.start })
        assertEquals(listOf(60, 45), lines.map { it.minutes })
        assertEquals(105, GameDays.totals(repository.sessions(YearMonth.of(2026, 11)), repository.resolver(listOf(ring), repository.links()))[pagePath])
    }

    // --- 13.4: links.json is never rebuilt, a failed read writes nothing (GA3) ----------------------

    @Test
    fun `an unreadable links json is refused and never rebuilt`() = runTest {
        disk[GameFiles.LINKS] = "{not json"
        assertNull(repository.updateLinks { it.link("PPSA1", pagePath) })
        assertEquals("{not json", disk[GameFiles.LINKS])
        assertTrue(movedAside.isEmpty())
        val read = repository.linksRead()
        assertFalse(read.readable)
        assertEquals(GameLinks(), read.links)
        assertEquals(GameLinks(), repository.links())
        // Missing or blank, it is readable: empty links, and the first change writes it.
        disk[GameFiles.LINKS] = "  \n"
        assertTrue(repository.linksRead().readable)
        disk.remove(GameFiles.LINKS)
        assertTrue(repository.linksRead().readable)
        assertEquals(pagePath, repository.updateLinks { it.link("PPSA1", pagePath) }!!.pageOf("PPSA1"))
        assertEquals(pagePath, repository.links().pageOf("PPSA1"))
    }

    @Test
    fun `a failed read writes nothing and moves nothing aside`() = runTest {
        disk[GameFiles.sessions("2026-11")] =
            """{"sessions":[{"id":"desk","date":"2026-11-02","start":"20:00","minutes":30,"source":"manual","page":"$pagePath"}]}"""
        disk[GameFiles.LINKS] = """{"links":{"PPSA1":"$pagePath"}}"""
        coEvery { files.readFile(GameFiles.sessions("2026-11")) } throws java.io.IOException("I/O error")
        coEvery { files.readFile(GameFiles.LINKS) } throws java.io.IOException("I/O error")
        val before = disk.toMap()
        assertNull(repository.addSessions(listOf(record("a", "2026-11-14", "21:00", 60))))
        assertNull(repository.updateLinks { it.link("PPSA2", pagePath) })
        assertFalse(repository.removeSession("desk", LocalDate.of(2026, 11, 2)))
        assertFalse(repository.linksRead().readable)
        assertEquals(before, disk)
        assertTrue(movedAside.isEmpty())
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }
    }

    // --- 13.4: sessions (GA1, GA3) -------------------------------------------------------------

    @Test
    fun `two games' typed sessions at the same minute are both kept`() = runTest {
        val other = "30_Areas/Games/Tin_Orchard/Tin_Orchard.md"
        val day = LocalDate.of(2026, 11, 14)
        val a = ManualSessions.record(pagePath, day, LocalTime.of(21, 0), 60, zone)!!
        val b = ManualSessions.record(other, day, LocalTime.of(21, 0), 45, zone)!!
        repository.addSessions(listOf(a))
        repository.addSessions(listOf(b))
        assertEquals(setOf(a, b), repository.sessions(YearMonth.of(2026, 11)).toSet())
        // Typing the first game's session again replaces it, and only it.
        val retyped = a.copy(minutes = 75)
        repository.addSessions(listOf(retyped))
        assertEquals(setOf(retyped, b), repository.sessions(YearMonth.of(2026, 11)).toSet())
        // Fixing another of B's sessions onto A's minute keeps A's.
        val early = ManualSessions.record(other, day, LocalTime.of(19, 0), 30, zone)!!
        repository.addSessions(listOf(early))
        val fixed = ManualSessions.edited(early, LocalTime.of(21, 0), 40, zone)!!
        assertTrue(repository.replaceSession(early, fixed))
        assertEquals(setOf(retyped, fixed), repository.sessions(YearMonth.of(2026, 11)).toSet())
    }

    @Test
    fun `a replay that moved month leaves no copy and returns the old date`() = runTest {
        val first = GameSessionRecord("psn:PPSA1:2026-11-29T22:40:00Z", "2026-11-30", "21:00", 120, GameSessionRecord.SOURCE_PSN, titleId = "PPSA1")
        assertEquals(setOf(LocalDate.of(2026, 11, 30)), repository.addSessions(listOf(first)))
        // The snapshot wasn't saved: the next run replays from the same baseline, Dec 1's play in it.
        val replay = first.copy(date = "2026-12-01", start = "20:00", minutes = 180)
        assertEquals(setOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 30)), repository.addSessions(listOf(replay)))
        assertTrue(repository.sessions(YearMonth.of(2026, 11)).isEmpty())
        assertEquals(listOf(replay), repository.sessions(YearMonth.of(2026, 12)))
        // Within a month it is replaced, and the day it left is returned too.
        val again = replay.copy(date = "2026-12-02", minutes = 200)
        assertEquals(setOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1)), repository.addSessions(listOf(again)))
        assertEquals(listOf(again), repository.sessions(YearMonth.of(2026, 12)))
    }

    @Test
    fun `all sessions read every month on disk`() = runTest {
        val folder = File(root, "${GameFiles.FOLDER}/sessions").apply { mkdirs() }
        listOf("2025-03.json", "2026-11.json", "2026-11.json.corrupt-1", "notes.txt").forEach { File(folder, it).writeText("x") }
        File(folder, "2026-12.json").mkdirs()
        disk[GameFiles.sessions("2025-03")] =
            """{"sessions":[{"id":"old","date":"2025-03-02","start":"20:00","minutes":30,"source":"manual","page":"$pagePath"}]}"""
        disk[GameFiles.sessions("2026-11")] =
            """{"sessions":[{"id":"new","date":"2026-11-02","start":"20:00","minutes":45,"source":"manual","page":"$pagePath"}]}"""
        assertEquals(listOf(YearMonth.of(2025, 3), YearMonth.of(2026, 11)), repository.sessionMonths())
        assertEquals(listOf("old", "new"), repository.allSessions().map { it.id })
        // More than a year back still counts in a game's typed hours.
        val resolve = repository.resolver(repository.pages(), GameLinks())
        assertEquals(75, GameDays.totals(repository.allSessions(), resolve)[pagePath])
        // No sessions folder: none.
        folder.deleteRecursively()
        assertTrue(repository.allSessions().isEmpty())
    }

    @Test
    fun `a moved page's typed sessions still resolve`() = runTest {
        val movedPath = "30_Areas/Done/Ring/Ring.md"
        disk[movedPath] = disk.remove(pagePath)!!
        val moved = repository.page(movedPath)!!
        val session = record("a", "2026-11-14", "21:00", 60)
        assertEquals(moved, repository.resolver(listOf(moved), GameLinks())(session))
        // Two pages with that file name: no guess.
        val twin = moved.copy(path = "30_Areas/Other/Ring/Ring.md")
        assertNull(repository.resolver(listOf(moved, twin), GameLinks())(session))
        // A console session follows its link only.
        val psn = GameSessionRecord("p", "2026-11-14", "20:00", 30, GameSessionRecord.SOURCE_PSN, titleId = "PPSA1")
        assertNull(repository.resolver(listOf(moved), GameLinks(links = mapOf("PPSA1" to pagePath)))(psn))
    }

    @Test
    fun `a past day isn't edited while the mirror is empty, links can't be read, or nothing resolves`() = runTest {
        repository.addSessions(listOf(record("a", "2026-11-13", "21:00", 155)))
        val day = LocalDate.of(2026, 11, 13)
        val today = LocalDate.of(2026, 11, 14)
        val note = GamesRepository.journalPath(day)
        val written = "# 2026-11-13\n\n## 🗓️ Timeline\n\n- 20:00 Dinner\n- 21:00 🎮 Ring of Ash · 1 h <!--game:Ring-->\n\n## 📝 Journal\n\n*No tasks*\n"
        disk[note] = written
        // The notes' mirror is empty (a fresh clone before its scan).
        coEvery { dao.pathsContaining(any()) } returns emptyList()
        assertFalse(repository.applyPastDay(day, today))
        assertEquals(written, disk[note])
        coEvery { dao.pathsContaining(any()) } answers { disk.filter { it.value.contains(firstArg<String>()) }.keys.toList() }
        // links.json doesn't parse.
        disk[GameFiles.LINKS] = "{not json"
        assertFalse(repository.applyPastDay(day, today))
        assertEquals(written, disk[note])
        disk.remove(GameFiles.LINKS)
        // The day's sessions find no page: the page renamed on the desktop.
        val renamed = "30_Areas/Games/Ring_Renamed/Ring_Renamed.md"
        disk[renamed] = disk.remove(pagePath)!!
        assertFalse(repository.applyPastDay(day, today))
        assertEquals(written, disk[note])
        // Back in place, the line follows its session.
        disk[pagePath] = disk.remove(renamed)!!
        assertTrue(repository.applyPastDay(day, today))
        assertEquals(written.replace("Ring of Ash · 1 h", "Ring of Ash · 2 h 35"), disk[note])
    }

    // --- 13.4: pages created and linked (GA3) ---------------------------------------------------

    @Test
    fun `a page differing only by case is never created`() = runTest {
        val today = LocalDate.of(2026, 11, 28)
        File(root, "30_Areas/Games/glass_tower").mkdirs()
        val tower = PagePlan("30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), listOf("1"), GameConsole.XBOX)
        assertTrue(repository.createPages(listOf(GamePageCreation.render(tower, null, null, today))).isEmpty())
        assertFalse(disk.containsKey(tower.path))
        // A file with another case in the right folder.
        File(root, "30_Areas/Games/Tin_Orchard").mkdirs()
        File(root, "30_Areas/Games/Tin_Orchard/TIN_ORCHARD.md").writeText("x")
        val orchard = PagePlan("30_Areas/Games/Tin_Orchard/Tin_Orchard.md", "Tin Orchard", emptyList(), listOf("2"), GameConsole.XBOX)
        assertTrue(repository.createPages(listOf(GamePageCreation.render(orchard, null, null, today))).isEmpty())
        // The same case all the way: created.
        File(root, "30_Areas/Games/Lantern_Bay").mkdirs()
        val bay = PagePlan("30_Areas/Games/Lantern_Bay/Lantern_Bay.md", "Lantern Bay", emptyList(), listOf("3"), GameConsole.XBOX)
        assertEquals(listOf(bay.path), repository.createPages(listOf(GamePageCreation.render(bay, null, null, today))).map { it.path })
    }

    @Test
    fun `createPageFor creates and links one title, refused while links can't be read`() = runTest {
        val today = LocalDate.of(2026, 11, 28)
        repository.saveXboxSnapshot(
            XboxSnapshot(
                "2026-11-27T22:40:00Z",
                titles = listOf(XboxTitleState("1915865690", "Glass Tower", achievementSource = 2, lastPlayed = "2026-11-27T21:00:00Z", visible = false))
            )
        )
        repository.saveAchievementSet(
            GameConsole.XBOX,
            AchievementSetFile("1915865690", "Glass Tower", 2, listOf(AchievementRecord("1", "Ground Floor", gamerscore = 10, earnedAt = "2026-03-01T12:00:00Z")))
        )
        val created = repository.createPageFor(GameConsole.XBOX, "1915865690", today)!!
        assertEquals("30_Areas/Games/Glass_Tower/Glass_Tower.md", created.path)
        assertTrue(created.exactName)
        // Started on its first unlock, earlier than the last time it was played.
        assertEquals(LocalDate.of(2026, 3, 1), created.started)
        assertEquals(created.path, repository.links().consolePage(GameConsole.XBOX, "1915865690"))
        // Asked again: the page it is linked to.
        assertEquals(created.path, repository.createPageFor(GameConsole.XBOX, "1915865690", today)!!.path)
        // PlayStation's from its snapshot, started on its first play.
        repository.saveSnapshot(
            PsnSnapshot(
                "2026-11-27T22:40:00Z",
                listOf(
                    PsnTitleState("PPSA00002_00", "TIN ORCHARD", firstPlayed = "2026-02-01T12:00:00Z", lastPlayed = "2026-11-27T20:00:00Z"),
                    PsnTitleState("PPSA00003_00", "LANTERN BAY", lastPlayed = "2026-11-26T20:00:00Z")
                )
            )
        )
        val orchard = repository.createPageFor(GameConsole.PSN, "PPSA00002_00", today)!!
        assertEquals("30_Areas/Games/TIN_ORCHARD/TIN_ORCHARD.md", orchard.path)
        assertEquals(LocalDate.of(2026, 2, 1), orchard.started)
        assertEquals(orchard.path, repository.links().pageOf("PPSA00002_00"))
        // A title no snapshot knows gets none.
        assertNull(repository.createPageFor(GameConsole.PSN, "PPSA00009_00", today))
        // links.json unreadable: refused, nothing written.
        disk[GameFiles.LINKS] = "{not json"
        assertNull(repository.createPageFor(GameConsole.PSN, "PPSA00003_00", today))
        assertFalse(disk.keys.any { it.contains("LANTERN") })
        assertEquals("{not json", disk[GameFiles.LINKS])
        // A read-only device: refused.
        disk.remove(GameFiles.LINKS)
        VaultWriteGate.readOnly = true
        assertNull(repository.createPageFor(GameConsole.PSN, "PPSA00003_00", today))
        assertFalse(disk.keys.any { it.contains("LANTERN") })
    }

    @Test
    fun `createPageFor makes a page for a Steam game never opened, which no sync does (15-1)`() = runTest {
        val today = LocalDate.of(2026, 12, 30)
        repository.saveSteamSnapshot(
            SteamSnapshot(
                "2026-12-30T05:00:00Z",
                listOf(SteamTitleState("1003", "Tin Orchard™"), SteamTitleState("1004", "Lantern Bay", minutesPlayed = 60, lastPlayed = "2026-11-27T20:00:00Z"))
            )
        )
        val orchard = repository.createPageFor(GameConsole.STEAM, "1003", today)!!
        assertEquals("30_Areas/Games/Tin_Orchard/Tin_Orchard.md", orchard.path)
        assertNull("nothing says when it started", orchard.started)
        assertEquals(orchard.path, repository.links().consolePage(GameConsole.STEAM, "1003"))
        assertNull(repository.links().consolePage(GameConsole.XBOX, "1003"))
        // A played one without achievements: started the last day it was played.
        assertEquals(LocalDate.of(2026, 11, 27), repository.createPageFor(GameConsole.STEAM, "1004", today)!!.started)
        assertNull(repository.createPageFor(GameConsole.STEAM, "9999", today))
    }

    @Test
    fun `createPageFor gives a title linked to a deleted page its page, and the link`() = runTest {
        val today = LocalDate.of(2026, 11, 28)
        repository.saveXboxSnapshot(
            XboxSnapshot(
                "2026-11-27T22:40:00Z",
                titles = listOf(XboxTitleState("1915865690", "Glass Tower", achievementSource = 2, lastPlayed = "2026-11-27T21:00:00Z"))
            )
        )
        // The page made for it was deleted on the desktop: the link dangles, and the fold lists the title.
        val gone = "30_Areas/Games/Glass_Tower_Old/Glass_Tower_Old.md"
        repository.updateLinks { it.linkConsole(GameConsole.XBOX, "1915865690", gone) }

        val created = repository.createPageFor(GameConsole.XBOX, "1915865690", today)!!

        assertEquals("30_Areas/Games/Glass_Tower/Glass_Tower.md", created.path)
        assertTrue(disk.containsKey(created.path))
        assertEquals(created.path, repository.links().consolePage(GameConsole.XBOX, "1915865690"))
        // A link to a page that is there still wins: asked again, that page, nothing new made.
        assertEquals(created.path, repository.createPageFor(GameConsole.XBOX, "1915865690", today)!!.path)
        assertEquals(2, repository.pages().size)
    }

    @Test
    fun `relink moves typed sessions to the new page`() = runTest {
        val gone = "30_Areas/Games/Old_Name/Old_Name.md"
        val folder = File(root, "${GameFiles.FOLDER}/sessions").apply { mkdirs() }
        File(folder, "2026-10.json").writeText("x")
        File(folder, "2026-11.json").writeText("x")
        repository.addSessions(
            listOf(
                GameSessionRecord("m1", "2026-10-05", "20:00", 30, GameSessionRecord.SOURCE_MANUAL, page = gone),
                GameSessionRecord("m2", "2026-11-14", "21:00", 60, GameSessionRecord.SOURCE_MANUAL, page = gone),
                GameSessionRecord("p1", "2026-11-14", "22:00", 45, GameSessionRecord.SOURCE_PSN, titleId = "PPSA1"),
                GameSessionRecord("m3", "2026-11-15", "20:00", 20, GameSessionRecord.SOURCE_MANUAL, page = pagePath)
            )
        )
        assertEquals(setOf(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 11, 14)), repository.relinkManualSessions(gone, pagePath))
        val all = repository.allSessions().associateBy { it.id }
        assertEquals(pagePath, all.getValue("m1").page)
        assertEquals(pagePath, all.getValue("m2").page)
        assertNull(all.getValue("p1").page)
        assertEquals(pagePath, all.getValue("m3").page)
        assertTrue(OrphanedSessions.of(repository.allSessions(), repository.pages()).isEmpty())
        // Nothing left to move.
        assertEquals(emptySet<LocalDate>(), repository.relinkManualSessions(gone, pagePath))
        VaultWriteGate.readOnly = true
        assertNull(repository.relinkManualSessions(pagePath, gone))
    }

    // --- 13.7 (NG): New game -----------------------------------------------------------------------

    private val newGameDay = LocalDate.of(2026, 12, 12)

    private fun created(result: NewGameResult): GamePage = (result as NewGameResult.Created).page

    @Test
    fun `New game writes from the kind's template, else the Other one, else the built-in shape`() = runTest {
        disk[GamePageCreation.templatePath(GameTemplate.SOULS_LIKE)] =
            "---\ntitle: \"{{title}}\"\ndate_created: '2026-11-16'\ndate_updated: '2026-11-16'\ngame_template: souls-like\n" +
            "game_state: backlog\nstarted: ''\n---\n# 🎮 {{title}}\n\n## Bosses\n"
        disk[GamePageCreation.TEMPLATE_PATH] =
            "---\ntitle: \"{{title}}\"\ndate_created: '2026-11-16'\ndate_updated: '2026-11-16'\ngame_template: other\n" +
            "game_state: backlog\nstarted: ''\n---\n# 🎮 {{title}}\n\n## Progress\n"

        // The kind's own template, next to the Ring of Ash page, in a folder of its own.
        val tower = created(repository.createGame("Glass Tower", GameTemplate.SOULS_LIKE, GameState.NEXT, newGameDay))
        assertEquals("30_Areas/Games/Glass_Tower/Glass_Tower.md", tower.path)
        assertEquals(
            "---\ntitle: \"Glass Tower\"\ndate_created: '2026-12-12'\ndate_updated: '2026-12-12'\ngame_template: souls-like\n" +
                "game_state: next\nstarted: ''\n---\n# 🎮 Glass Tower\n\n## Bosses\n",
            disk[tower.path]
        )
        assertEquals(GameState.NEXT, tower.state)
        assertFalse(tower.exactName)
        verify { push.requestPush() }

        // No template of its kind: the Other one, with the kind chosen; Playing starts today.
        val orchard = created(repository.createGame("Tin Orchard", GameTemplate.COLLECTATHON, GameState.PLAYING, newGameDay))
        assertEquals(
            "---\ntitle: \"Tin Orchard\"\ndate_created: '2026-12-12'\ndate_updated: '2026-12-12'\ngame_template: collectathon\n" +
                "game_state: playing\nstarted: '2026-12-12'\n---\n# 🎮 Tin Orchard\n\n## Progress\n",
            disk[orchard.path]
        )
        assertEquals(newGameDay, orchard.started)

        // A blank template of its kind counts as none.
        disk[GamePageCreation.templatePath(GameTemplate.PLATFORMER)] = "  \n"
        val bay = created(repository.createGame("Lantern Bay", GameTemplate.PLATFORMER, GameState.BACKLOG, newGameDay))
        assertTrue(disk.getValue(bay.path).endsWith("# 🎮 Lantern Bay\n\n## Progress\n"))
        assertEquals(GameTemplate.PLATFORMER, bay.template)

        // Neither template: the built-in shape, Other written as the vault's other.
        disk.remove(GamePageCreation.TEMPLATE_PATH)
        val reef = created(repository.createGame("Coral Reef", GameTemplate.OTHER, GameState.BACKLOG, newGameDay))
        val reefText = disk.getValue(reef.path)
        assertTrue(reefText.startsWith("---\ntitle: \"Coral Reef\"\ndate_created: '2026-12-12'\n"))
        assertTrue(reefText.contains("\naliases: []\ngame_template: other\ngame_state: backlog\nplayed_before: ''\ngame_maps: []\n---\n"))
        assertTrue(reefText.endsWith("\n# Coral Reef\n"))
        // Ring of Ash and the four new pages.
        assertEquals(5, repository.pages().size)
    }

    @Test
    fun `New game never writes a second page for a title, nor over what is there`() = runTest {
        val before = disk.toMap()
        // The Ring of Ash page answers to its title, in any case: offered, nothing written.
        assertEquals(
            NewGameResult.Refused(NewGameCheck.Answered(repository.page(pagePath))),
            repository.createGame("ring of ash", GameTemplate.OTHER, GameState.BACKLOG, newGameDay)
        )
        // A note the notes' mirror lists where the page would go.
        val note = "30_Areas/Games/Glass_Tower/Glass_Tower.md"
        disk[note] = "# My notes\n"
        coEvery { dao.pathsUnder("30_Areas/Games/") } returns listOf(pagePath, note)
        assertEquals(
            NewGameResult.Refused(NewGameCheck.Taken(note, null)),
            repository.createGame("Glass Tower", GameTemplate.OTHER, GameState.BACKLOG, newGameDay)
        )
        assertEquals("# My notes\n", disk[note])
        // A folder of another case on the disk that the mirror doesn't list yet: refused at write time.
        File(root, "30_Areas/Games/tin_orchard").mkdirs()
        assertEquals(
            NewGameResult.Refused(NewGameCheck.Taken(null, null)),
            repository.createGame("Tin Orchard", GameTemplate.OTHER, GameState.BACKLOG, newGameDay)
        )
        assertEquals(before + (note to "# My notes\n"), disk)
        verify(exactly = 0) { push.requestPush() }
    }

    @Test
    fun `New game writes nothing on a read-only device`() = runTest {
        VaultWriteGate.readOnly = true
        assertEquals(NewGameResult.ReadOnly, repository.createGame("Glass Tower", GameTemplate.OTHER, GameState.PLAYING, newGameDay))
        verify(exactly = 0) { push.requestPush() }
    }

    @Test
    fun `New game asks about a title that looks like a page's, then writes it when told (the owner's A15)`() = runTest {
        val before = disk.toMap()
        assertEquals(
            NewGameResult.LooksLike(repository.page(pagePath)!!),
            repository.createGame("Ring of Ash 2", GameTemplate.OTHER, GameState.BACKLOG, newGameDay)
        )
        assertEquals(before, disk)
        verify(exactly = 0) { push.requestPush() }
        val sequel = created(repository.createGame("Ring of Ash 2", GameTemplate.OTHER, GameState.BACKLOG, newGameDay, anyway = true))
        assertEquals("30_Areas/Games/Ring_of_Ash_2/Ring_of_Ash_2.md", sequel.path)
        verify { push.requestPush() }
    }

    @Test
    fun `New game writes a vault's first page in Games, in a folder of its own (the owner's A15)`() = runTest {
        disk.remove(pagePath)
        val first = created(repository.createGame("Glass Tower", GameTemplate.OTHER, GameState.PLAYING, newGameDay))
        assertEquals("Games/Glass_Tower/Glass_Tower.md", first.path)
    }

    // --- 13.4: the owner's game pictures (P5) ----------------------------------------------------

    @Test
    fun `covers resolve to files, a picture is set and removed, nothing on a read-only device`() = runTest {
        val own = "30_Areas/Games/Ring/Ring (cover).jpg"
        assertEquals(CoverEditResult.SAVED, repository.setCover(pagePath, byteArrayOf(1, 2, 3), LocalDate.of(2026, 11, 28)))
        assertArrayEquals(byteArrayOf(1, 2, 3), pictures[own])
        assertTrue(disk.getValue(pagePath).contains("\ngame_cover: \"[[Ring (cover).jpg]]\"\n"))
        assertTrue(disk.getValue(pagePath).contains("date_updated: '2026-11-28'"))
        verify(atLeast = 2) { push.requestPush() }
        val page = repository.page(pagePath)!!
        assertEquals("Ring (cover).jpg", page.cover)
        assertEquals(mapOf(pagePath to File(root, own)), repository.coverFiles(listOf(page)))
        // No cover, or one the vault doesn't hold: none.
        assertTrue(repository.coverFiles(listOf(page.copy(cover = null))).isEmpty())
        assertTrue(repository.coverFiles(listOf(page.copy(cover = "missing.jpg"))).isEmpty())
        // Another picture: the file replaced, the page as it was.
        val pageText = disk.getValue(pagePath)
        assertEquals(CoverEditResult.SAVED, repository.setCover(pagePath, byteArrayOf(4, 5), LocalDate.of(2026, 12, 1)))
        assertEquals(pageText, disk.getValue(pagePath))
        assertArrayEquals(byteArrayOf(4, 5), pictures[own])
        // Removed: the key and the app's own file.
        assertEquals(CoverEditResult.SAVED, repository.removeCover(pagePath, LocalDate.of(2026, 12, 2)))
        assertFalse(disk.getValue(pagePath).contains("game_cover"))
        assertFalse(pictures.containsKey(own))
        assertEquals(CoverEditResult.NOTHING_TO_REMOVE, repository.removeCover(pagePath))
        // A picture the owner named by hand stays when its key goes.
        pictures["Assets/mine.png"] = byteArrayOf(9)
        attachments += "Assets/mine.png"
        disk[pagePath] = disk.getValue(pagePath).replace("game_template: souls-like\n", "game_template: souls-like\ngame_cover: \"[[mine.png]]\"\n")
        assertEquals(mapOf(pagePath to File(root, "Assets/mine.png")), repository.coverFiles(listOf(repository.page(pagePath)!!)))
        assertEquals(CoverEditResult.SAVED, repository.removeCover(pagePath))
        assertTrue(pictures.containsKey("Assets/mine.png"))
        // A page that's gone.
        assertEquals(CoverEditResult.GONE, repository.setCover("30_Areas/Games/Gone/Gone.md", byteArrayOf(1)))
        assertEquals(CoverEditResult.GONE, repository.removeCover("30_Areas/Games/Gone/Gone.md"))
        assertFalse(pictures.keys.any { it.contains("Gone") })
        // A read-only device writes nothing, the pictures only read.
        repository.setCover(pagePath, byteArrayOf(7), LocalDate.of(2026, 12, 3))
        VaultWriteGate.readOnly = true
        val untouched = disk.toMap()
        val picturesBefore = pictures.keys.toSet()
        assertEquals(CoverEditResult.READ_ONLY, repository.setCover(pagePath, byteArrayOf(8)))
        assertEquals(CoverEditResult.READ_ONLY, repository.removeCover(pagePath))
        assertEquals(untouched, disk)
        assertEquals(picturesBefore, pictures.keys)
        assertArrayEquals(byteArrayOf(7), pictures[own])
        assertEquals(mapOf(pagePath to File(root, own)), repository.coverFiles(listOf(repository.page(pagePath)!!)))
    }

    // --- 13.6 (GV1/GV2): builds and guides beside the page ---------------------------------------

    private val folder = "30_Areas/Games/Ring"

    @Test
    fun `the guides are read from disk, split by kind, the page's other notes apart`() = runTest {
        disk["$folder/builds/Ember duelist.md"] = "---\ntitle: \"⚔️ Build: Ember duelist\"\nidea: \"Bleed on parry\"\n---\n"
        disk["$folder/Bosses/Hollow warden.md"] = "# Hollow warden\n\nStay behind it.\n"
        disk["$folder/Lore.md"] = "# Lore\n"
        coEvery { dao.pathsUnder("$folder/") } returns listOf(
            pagePath, "$folder/builds/Ember duelist.md", "$folder/Bosses/Hollow warden.md", "$folder/Lore.md",
            // In the mirror but gone from the disk: left out.
            "$folder/Bosses/Gone.md"
        )
        val view = repository.guides(repository.page(pagePath)!!)
        assertEquals(listOf(GuideKind.BUILD, GuideKind.BOSS), view.groups.keys.toList())
        assertEquals("Ember duelist", view.groups.getValue(GuideKind.BUILD).single().label)
        assertEquals("Bleed on parry", view.groups.getValue(GuideKind.BUILD).single().idea)
        assertEquals("Stay behind it.", view.groups.getValue(GuideKind.BOSS).single().idea)
        assertEquals(listOf("$folder/Lore.md"), view.otherNotes)
        assertNull(view.pinned)
        // A page at the vault's root has no card.
        assertEquals(GameGuidesView.EMPTY, repository.guides(GamePage("Root.md", "Root", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null)))
    }

    @Test
    fun `a pin is written through the page and read back as the pinned build`() = runTest {
        val build = "$folder/Builds/Ember duelist.md"
        disk[build] = "# ⚔️ Build: Ember duelist\n\nBleed on parry.\n"
        coEvery { dao.pathsUnder("$folder/") } returns listOf(pagePath, build)
        assertTrue(repository.setBuild(pagePath, build, LocalDate.of(2026, 12, 2)))
        assertTrue(disk.getValue(pagePath).contains("game_build: \"[[$folder/Builds/Ember duelist]]\"\n"))
        assertTrue(disk.getValue(pagePath).contains("date_updated: '2026-12-02'"))
        verify { push.requestPush() }
        val page = repository.page(pagePath)!!
        val pinned = repository.pinnedBuild(page)!!
        assertEquals(build, pinned.path)
        assertEquals("Ember duelist", pinned.label)
        assertTrue(pinned.pinned)
        assertEquals(pinned, repository.guides(page).pinned)
        // Unpinned: the key goes, and nothing is pinned.
        assertTrue(repository.setBuild(pagePath, null, LocalDate.of(2026, 12, 3)))
        assertFalse(disk.getValue(pagePath).contains("game_build"))
        assertNull(repository.pinnedBuild(repository.page(pagePath)!!))
        // A read-only device pins nothing.
        VaultWriteGate.readOnly = true
        assertFalse(repository.setBuild(pagePath, build))
        assertFalse(disk.getValue(pagePath).contains("game_build"))
    }

    @Test
    fun `a new build goes into the existing builds folder, a taken name gets a number`() = runTest {
        File(root, "$folder/builds").mkdirs()
        disk[GameGuides.templatePath(GuideKind.BUILD)] = "---\ntitle: \"{{title}}\"\ndate_created: '2026-11-16'\ngame: ''\nidea: ''\n---\n# ⚔️ {{title}}\n\n{{weapon}}\n"
        assertEquals(listOf("idea", "weapon"), repository.guideFormFields(GuideKind.BUILD))
        val page = repository.page(pagePath)!!
        val first = repository.createGuide(page, GuideKind.BUILD, "Ember duelist", mapOf("idea" to "Bleed on parry", "weapon" to "Ember staff"), LocalDate.of(2026, 12, 2))
        assertEquals(GuideCreateResult.Created("$folder/builds/Ember duelist.md", fromTemplate = true), first)
        val note = disk.getValue("$folder/builds/Ember duelist.md")
        assertTrue(note.contains("idea: \"Bleed on parry\"\n"))
        assertTrue(note.contains("game: \"[[$pagePath|Ring of Ash]]\"".replace(".md|", "|")))
        assertTrue(note.contains("\nEmber staff\n"))
        assertTrue(note.contains("date_created: '2026-12-02'"))
        verify { push.requestPush() }
        // The same name again: a second note, never over the first.
        val second = repository.createGuide(page, GuideKind.BUILD, "Ember duelist", emptyMap(), LocalDate.of(2026, 12, 2))
        assertEquals(GuideCreateResult.Created("$folder/builds/Ember duelist (2).md", fromTemplate = true), second)
        assertEquals(note, disk.getValue("$folder/builds/Ember duelist.md"))
    }

    @Test
    fun `without its template a new note takes the built-in shape`() = runTest {
        assertEquals(listOf("idea"), repository.guideFormFields(GuideKind.BOSS))
        val result = repository.createGuide(repository.page(pagePath)!!, GuideKind.BOSS, "Hollow warden", mapOf("idea" to "Stay behind it"), LocalDate.of(2026, 12, 2))
        assertEquals(GuideCreateResult.Created("$folder/Bosses/Hollow warden.md", fromTemplate = false), result)
        val note = disk.getValue("$folder/Bosses/Hollow warden.md")
        assertTrue(note.startsWith("---\ntitle: \"Hollow warden\"\n"))
        assertTrue(note.endsWith("\n# Hollow warden\n"))
        assertTrue(note.contains("idea: \"Stay behind it\"\n"))
    }

    @Test
    fun `a new note needs a name, a folder and a writing device`() = runTest {
        val page = repository.page(pagePath)!!
        val before = disk.toMap()
        assertEquals(GuideCreateResult.NoName, repository.createGuide(page, GuideKind.QUEST, " :/ ", emptyMap()))
        val root = GamePage("Root.md", "Root", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null)
        assertEquals(GuideCreateResult.NoFolder, repository.createGuide(root, GuideKind.QUEST, "Lost bell", emptyMap()))
        VaultWriteGate.readOnly = true
        assertEquals(GuideCreateResult.Refused, repository.createGuide(page, GuideKind.QUEST, "Lost bell", emptyMap()))
        assertEquals(before, disk)
        verify(exactly = 0) { push.requestPush() }
    }

    /** "Not a game" (14.1, Q90) on an in-memory vault: the page, its own cover and folder, and what the links say at each delete. */
    private fun notAGameVault(): MutableList<String> {
        val deletes = mutableListOf<String>()
        coEvery { assets.deleteAt(any()) } answers {
            val target = firstArg<String>()
            if (VaultWriteGate.readOnly) return@answers false
            val links = disk[GameFiles.LINKS].orEmpty().replace(Regex("\\s"), "")
            deletes += "$target | hidden=${links.contains("\"hidden\":[\"PPSA1\"")}"
            disk.remove(target) != null || pictures.remove(target) != null
        }
        coEvery { assets.deleteFolderIfEmpty(any()) } answers {
            deletes += "folder ${firstArg<String>()}"
            true
        }
        return deletes
    }

    @Test
    fun `Not a game hides the page's console titles, then deletes the page and its own folder`() = runTest {
        val deletes = notAGameVault()
        assertNotNull(repository.updateLinks { it.link("PPSA1", pagePath) })

        assertEquals(NotAGameResult.DONE, repository.notAGame(pagePath))

        // The title is hidden before anything is deleted, so no sync makes the page again.
        assertEquals(listOf("$pagePath | hidden=true", "folder 30_Areas/Games/Ring"), deletes)
        assertTrue(repository.linksRead().links.isHidden(GameConsole.PSN, "PPSA1"))
        assertNull(disk[pagePath])
        verify { push.requestPush() }
        // A second call finds the page gone and deletes nothing more.
        assertEquals(NotAGameResult.GONE, repository.notAGame(pagePath))
        assertEquals(2, deletes.size)
    }

    @Test
    fun `Not a game deletes nothing while the links can't be read, nor on a read-only device`() = runTest {
        val deletes = notAGameVault()
        disk[GameFiles.LINKS] = "{not json"
        assertEquals(NotAGameResult.LINKS_UNREADABLE, repository.notAGame(pagePath))
        assertEquals("{not json", disk[GameFiles.LINKS])

        disk.remove(GameFiles.LINKS)
        VaultWriteGate.readOnly = true
        assertEquals(NotAGameResult.READ_ONLY, repository.notAGame(pagePath))

        assertTrue(deletes.isEmpty())
        assertNotNull(disk[pagePath])
    }

    @Test
    fun `Not a game keeps a folder that isn't named like the page`() = runTest {
        val deletes = notAGameVault()
        val shared = "30_Areas/Games/Hubs.md"
        disk[shared] = disk.getValue(pagePath)

        assertEquals(NotAGameResult.DONE, repository.notAGame(shared))

        assertEquals(listOf("$shared | hidden=false"), deletes)
    }

    @Test
    fun `a game's history reads the archived daily notes too, each day once`() = runTest {
        val page = GamePage("30_Areas/Games/Ring/Ring.md", "Ring of Ash", emptyList(), GameTemplate.OTHER, GameState.PLAYING, null, null)
        fun note(time: String) = "## ⏳ Timeline\n- $time Played Ring of Ash\n"
        coEvery { dao.contentsUnder("10_Journal/") } returns listOf(PathContent("10_Journal/2026-12-10.md", note("20:00")))
        coEvery { dao.contentsUnder("90_Archives/91_Journal/") } returns listOf(
            PathContent("90_Archives/91_Journal/2026/10/2026-10-18.md", note("21:00")),
            // An archived copy of a live day: the live note wins, the day counts once.
            PathContent("90_Archives/91_Journal/2026/12/2026-12-10.md", note("19:00"))
        )

        val history = repository.history(listOf(page))

        assertEquals(
            listOf(LocalDate.of(2026, 12, 10) to LocalTime.of(20, 0), LocalDate.of(2026, 10, 18) to LocalTime.of(21, 0)),
            history.map { it.date to it.time }
        )
    }

    // --- 15.0 (MV, R36): a move ---------------------------------------------------------------------

    @Test
    fun `a move takes the consoles' links and the typed sessions with it`() = runTest {
        val moved = "40_Archives/Games/Ring/Ring.md"
        File(root, "${GameFiles.FOLDER}/sessions").apply { mkdirs() }.resolve("2026-11.json").writeText("x")
        repository.addSessions(
            listOf(
                GameSessionRecord("m1", "2026-11-14", "21:00", 60, GameSessionRecord.SOURCE_MANUAL, page = pagePath),
                GameSessionRecord("m2", "2026-11-15", "20:00", 20, GameSessionRecord.SOURCE_MANUAL, page = "30_Areas/Games/Other/Other.md")
            )
        )
        repository.updateLinks { it.link("PPSA1", pagePath).copy(xbox = ConsoleLinks(links = mapOf("1234" to pagePath))) }

        assertTrue(repository.followMove("30_Areas/Games/Ring", "40_Archives/Games/Ring"))

        val links = repository.links()
        assertEquals(moved, links.pageOf("PPSA1"))
        assertEquals(moved, links.xbox.links["1234"])
        val all = repository.allSessions().associateBy { it.id }
        assertEquals(moved, all.getValue("m1").page)
        assertEquals("30_Areas/Games/Other/Other.md", all.getValue("m2").page)
    }

    @Test
    fun `a move that names no game writes nothing, and no links file appears`() = runTest {
        assertTrue(repository.followMove("00_Inbox/Plan.md", "30_Areas/Plan.md"))

        assertNull(disk[GameFiles.LINKS])
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }
    }

    // --- A console that left with its games (15.1, PL) ------------------------------------------------

    private val left = "30_Areas/Games/Bricks/Bricks.md"

    /** Xbox left with Bricks, whose page is gone, and with Ring, whose page PlayStation kept. */
    private suspend fun withoutXbox() {
        disk[waits.text] = leftText
        pictures[waits.text] = leftText.toByteArray()
        assertNotNull(
            repository.updateLinks {
                it.link("PPSA1", pagePath).copy(xbox = ConsoleLinks(left = LeftPlatform(mapOf("22" to left, "11" to pagePath), mapOf(left to waits))))
            }
        )
        coEvery { assets.deleteFolderIfEmpty(any()) } returns true
    }

    private val leftText = "---\ntitle: Bricks\ngame_template: other\ngame_state: playing\n---\nHalf the castle is up.\n"
    private val waits = WaitingPage("Bricks", GameFiles.waiting(left, leftText.toByteArray(), "txt"))

    private fun xbox(id: String, title: String, start: String, minutes: Int) =
        GameSessionRecord(id, "2026-11-13", start, minutes, GameSessionRecord.SOURCE_XBOX, titleId = title)

    @Test
    fun `past play counts a game that left, the library doesn't`() = runTest {
        withoutXbox()
        val typed = GameSessionRecord("m1", "2026-11-13", "18:00", 25, GameSessionRecord.SOURCE_MANUAL, page = left)
        val old = typed.copy(id = "m2", date = "2026-11-12", page = "00_Inbox/Bricks.md")
        repository.addSessions(listOf(xbox("x1", "22", "20:00", 60), xbox("x2", "11", "21:30", 20), xbox("x3", "77", "22:00", 10), typed))
        val pages = repository.pages()
        val links = repository.links()

        val past = repository.past(pages, links)
        assertEquals("Bricks", past.pageOf(xbox("x", "22", "20:00", 60))!!.title)
        assertEquals("a session typed on the page that left", "Bricks", past.pageOf(typed)!!.title)
        assertEquals("one typed before that page was moved", left, past.pageOf(old)!!.path)
        assertEquals("the page that stayed is itself", pages.single(), past.pageOf(xbox("x", "11", "20:00", 60)))
        assertNull("a title that never had a page", past.pageOf(xbox("x", "77", "20:00", 60)))
        assertEquals(mapOf(pagePath to "Ring of Ash", left to "Bricks"), past.titles)
        assertEquals(setOf(left), past.gone)

        val library = repository.resolver(pages, links)
        assertNull(library(xbox("x", "22", "20:00", 60)))
        assertNull(library(xbox("x", "11", "20:00", 60)))

        // The day's lines are past play (a game started on the phone gets its own session, not Xbox's day).
        assertEquals(
            listOf("18:00 🎮 Bricks · 25 min <!--game:Bricks-->", "21:30 🎮 Ring of Ash · 20 min <!--game:Ring-->"),
            repository.linesFor(LocalDate.of(2026, 11, 13)).map { "${it.time} ${it.text}" }
        )
    }

    @Test
    fun `without a console that left, past play is the library's`() = runTest {
        repository.updateLinks { it.link("PPSA1", pagePath) }
        val past = repository.past(repository.pages(), repository.links())
        assertTrue(past.gone.isEmpty())
        assertEquals(mapOf(pagePath to "Ring of Ash"), past.titles)
        assertNull(past.pageOf(GameSessionRecord("m1", "2026-11-13", "18:00", 25, GameSessionRecord.SOURCE_MANUAL, page = left)))
    }

    @Test
    fun `a past day edited again keeps the line of a game that left`() = runTest {
        withoutXbox()
        repository.addSessions(listOf(xbox("x1", "22", "20:00", 60)))
        val note = GamesRepository.journalPath(LocalDate.of(2026, 11, 13))
        disk[note] = "# 2026-11-13\n\n## 🗓️ Timeline\n\n- 20:00 🎮 Bricks · 45 min <!--game:Bricks-->\n\n## 📝 Journal\n\n*No tasks*\n"

        assertTrue(repository.applyPastDay(LocalDate.of(2026, 11, 13), today = LocalDate.of(2026, 11, 14)))

        // One line, with the day's whole play: the old one is known as this game's.
        assertEquals(1, Regex("game:Bricks").findAll(disk.getValue(note)).count())
        assertTrue(disk.getValue(note), disk.getValue(note).contains("- 20:00 🎮 Bricks · 1 h <!--game:Bricks-->\n"))
    }

    @Test
    fun `a title of a console that left gets no page from an old list`() = runTest {
        withoutXbox()
        repository.saveXboxSnapshot(XboxSnapshot("2026-11-13T22:40:00Z", titles = listOf(XboxTitleState("77", "Glass Tower"))))
        assertNull(repository.createPageFor(GameConsole.XBOX, "77"))
        assertEquals(setOf(pagePath), disk.keys.filter { it.endsWith(".md") }.toSet())
    }

    @Test
    fun `an ordinary note where a page waited takes none of its hours`() = runTest {
        withoutXbox()
        disk[left] = "Just a note.\n"
        val past = repository.past(repository.pages(), repository.links())
        assertEquals("Bricks", past.pageOf(xbox("x", "22", "20:00", 60))!!.title)
        assertEquals(setOf(left), past.gone)
    }

    @Test
    fun `a page made for a game that waits is the one it had`() = runTest {
        withoutXbox()
        repository.saveSnapshot(PsnSnapshot("2026-11-13T22:40:00Z", listOf(PsnTitleState("PPSA7", "BRICKS™", playSeconds = 0))))

        assertEquals(left, repository.createPageFor(GameConsole.PSN, "PPSA7")!!.path)

        assertEquals(leftText, disk[left])
        val links = repository.links()
        assertEquals(left, links.pageOf("PPSA7"))
        assertTrue("it waits no more", links.waiting.isEmpty())
        assertFalse("nor does what was kept of it", waits.text in pictures)
        assertEquals("Xbox finds it when it is back", left, links.back(GameConsole.XBOX).consolePage(GameConsole.XBOX, "22"))
    }

    @Test
    fun `a page that can't come back yet waits on, and no blank one takes its place`() = runTest {
        withoutXbox()
        repository.saveSnapshot(PsnSnapshot("2026-11-13T22:40:00Z", listOf(PsnTitleState("PPSA7", "BRICKS™", playSeconds = 0))))
        coEvery { files.saveFileLocally(left, any()) } throws IOException("no space")

        assertNull(repository.createPageFor(GameConsole.PSN, "PPSA7"))
        assertEquals(NewGameResult.Failed, repository.createGame("Bricks", GameTemplate.OTHER, GameState.BACKLOG))
        // Nor from a sync's own plan, whatever name it goes by.
        val blank = NewGamePage(PagePlan(left, "Castle", emptyList(), listOf("PPSA8"), GameConsole.PSN), "---\ntitle: Castle\ngame_template: other\n---\n")
        coEvery { files.saveFileLocally(left, any()) } answers { disk[firstArg()] = secondArg() }
        assertTrue(repository.createPages(listOf(blank)).isEmpty())

        assertNull(disk[left])
        assertEquals(mapOf(left to waits), repository.links().waiting)
        assertTrue(waits.text in pictures)
        // What waited deleted by hand, its place is free again.
        pictures.remove(waits.text)
        assertEquals(listOf(left), repository.createPages(listOf(blank)).map { it.path })
    }

    @Test
    fun `New game gives a game that left the page it had, in the state picked`() = runTest {
        withoutXbox()
        val again = repository.createGame("bricks", GameTemplate.SOULS_LIKE, GameState.BACKLOG) as NewGameResult.Created
        assertEquals(left, again.page.path)
        assertEquals("nothing picked, its own", GameState.PLAYING, again.page.state)
        assertEquals(leftText, disk[left])

        disk.remove(left)
        withoutXbox()
        val done = repository.createGame("Bricks", GameTemplate.OTHER, GameState.DONE, today = LocalDate.of(2026, 11, 14)) as NewGameResult.Created
        assertEquals(GameState.DONE, done.page.state)
        assertTrue(disk.getValue(left), disk.getValue(left).endsWith("Half the castle is up.\n"))
    }

    @Test
    fun `not a game, the page that waits for that place waits on when it is another`() = runTest {
        withoutXbox()
        disk[left] = "---\ntitle: A launcher\ngame_template: other\n---\n"
        coEvery { assets.deleteAt(left) } answers { disk.remove(left) != null }

        assertEquals(NotAGameResult.DONE, repository.notAGame(left))
        assertEquals(mapOf(left to waits), repository.links().waiting)
        assertFalse(repository.links().isHidden(GameConsole.XBOX, "22"))

        // The same page, there and kept: it is the one.
        disk[left] = leftText
        assertEquals(NotAGameResult.DONE, repository.notAGame(left))
        assertTrue(repository.links().waiting.isEmpty())
        assertTrue(repository.links().isHidden(GameConsole.XBOX, "22"))
    }

    @Test
    fun `a moved folder takes the pages that wait`() = runTest {
        withoutXbox()
        assertTrue(repository.followMove("30_Areas/Games", "40_Archives/Games"))
        val links = repository.links()
        assertEquals("40_Archives/Games/Bricks/Bricks.md", links.leftOf(GameConsole.XBOX)!!.links["22"])
        assertEquals(waits, links.waiting["40_Archives/Games/Bricks/Bricks.md"])
        // The note that stands in its place moves alone.
        assertTrue(repository.followMove("40_Archives/Games/Bricks/Bricks.md", "00_Inbox/Bricks.md"))
        assertEquals(links, repository.links())
    }

    @Test
    fun `pages are removed with their own picture and folder, what can't be deleted is named`() = runTest {
        val deletes = notAGameVault()
        val own = "30_Areas/Games/Ring/Ring (cover).jpg"
        val named = "30_Areas/Games/Hubs.md"
        val stuck = "30_Areas/Games/Stuck/Stuck.md"
        disk[pagePath] = disk.getValue(pagePath).replace("game_state:", "game_cover: \"[[Ring (cover).jpg]]\"\ngame_state:")
        // A picture the owner named by hand stays.
        disk[named] = disk.getValue(pagePath).replace("Ring (cover).jpg", "Attachments/mine.jpg")
        pictures[own] = byteArrayOf(1)
        val pages = listOf(pagePath, named).map { GamePages.parse(it, disk.getValue(it))!! } + GamePages.parse(stuck, disk.getValue(pagePath))!!
        val ticks = repository.changes.value

        assertEquals(setOf(stuck), repository.removePages(pages))

        assertEquals(listOf(pagePath, own, named, stuck), deletes.filterNot { it.startsWith("folder") }.map { it.substringBefore(" |") })
        assertEquals(listOf("folder 30_Areas/Games/Ring"), deletes.filter { it.startsWith("folder") })
        assertFalse(own in pictures)
        assertTrue("an open Games tab hears of it", repository.changes.value > ticks)
        verify { push.requestPush() }

        VaultWriteGate.readOnly = true
        assertEquals(setOf(stuck), repository.removePages(listOf(pages.last())))
    }

    @Test
    fun `a page written in right before it goes stays`() = runTest {
        val page = repository.page(pagePath)!!
        val read = disk.getValue(pagePath)
        disk[pagePath] = read + "Written right then.\n"
        assertEquals(setOf(pagePath), repository.removePages(listOf(page), asRead = mapOf(pagePath to read)))
        assertTrue(pagePath in disk)
    }
}
