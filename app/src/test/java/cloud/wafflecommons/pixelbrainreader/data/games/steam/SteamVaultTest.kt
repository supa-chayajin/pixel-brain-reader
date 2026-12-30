package cloud.wafflecommons.pixelbrainreader.data.games.steam

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.ComeBack
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameFiles
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformLibrary
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSection
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.repository.AssetRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.utils.VaultFileIndex
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Steam from Connect to the vault (15.1): everything is the app's own but Steam's answers, the phone's key store
 * and Daily's board. What each file holds after two syncs, and that neither the key nor the profile is in one, in a
 * log line or in a message, whatever goes wrong.
 */
class SteamVaultTest {

    // Invented values: no real key, profile or game here.
    private val key = "0123456789ABCDEF".repeat(2)
    private val profile = "76561190000000001"
    private val address = "https://steamcommunity.com/id/ashwalker"
    private val zone = ZoneId.of("Europe/Paris")

    private val disk = sortedMapOf<String, String>()
    private val root: File = Files.createTempDirectory("steam-vault").toFile()
    private val logged = mutableListOf<String>()
    private val told = mutableListOf<String>()

    // --- Steam ---

    private var minutes = 100
    private var lastPlayed = Instant.parse("2026-12-20T20:00:00Z").epochSecond
    private var earnedLast = false
    private var broken: (() -> SteamHttpResponse)? = null

    private fun games() = """
        {"response":{"game_count":3,"games":[
          {"appid":1001,"name":"Ring of Ash™","playtime_forever":$minutes,"rtime_last_played":$lastPlayed,"has_community_visible_stats":true,"capsule_filename":"library_600x900.jpg"},
          {"appid":1002,"name":"Glass Tower","playtime_forever":60,"rtime_last_played":${Instant.parse("2026-12-24T20:00:00Z").epochSecond},"has_community_visible_stats":true},
          {"appid":1003,"name":"Tin Orchard","playtime_forever":0,"rtime_last_played":0,"has_community_visible_stats":true}
        ]}}
    """.trimIndent()

    private fun achievements(url: String): SteamHttpResponse = if ("appid=1001" in url) {
        val last = if (earnedLast) """"achieved":1,"unlocktime":${Instant.parse("2026-12-29T20:30:00Z").epochSecond}""" else """"achieved":0,"unlocktime":0"""
        SteamHttpResponse(
            200,
            """{"playerstats":{"steamID":"$profile","gameName":"Ring of Ash","achievements":[
                {"apiname":"ACH_FIRST_FLAME","achieved":1,"unlocktime":${Instant.parse("2026-11-02T20:10:00Z").epochSecond},"name":"First Flame","description":"Light a fire."},
                {"apiname":"ACH_LAST_FLAME",$last,"name":"Last Flame","description":"Put it out."}],"success":true}}"""
        )
    } else {
        SteamHttpResponse(400, """{"playerstats":{"error":"Requested app has no stats","success":false}}""")
    }

    private val steam = object : SteamTransport {
        override suspend fun get(url: String, headers: Map<String, String>): SteamHttpResponse = broken?.invoke() ?: when {
            headers["x-webapi-key"] != key -> SteamHttpResponse(401, "<html>Access is denied</html>")
            "ResolveVanityURL" in url -> SteamHttpResponse(200, """{"response":{"steamid":"$profile","success":1}}""")
            "GetOwnedGames" in url -> SteamHttpResponse(200, games())
            else -> achievements(url)
        }
    }

    // --- The phone ---

    private var kept: SteamAccess? = null
    private var pending = false
    private var line: String? = null
    private val secrets: SecretManager = mockk {
        every { getSteamAccess() } answers { kept }
        every { saveSteamAccess(any()) } answers { kept = firstArg() }
        every { clearSteamAccess() } answers { kept = null }
    }
    private val preferences: UserPreferencesRepository = mockk {
        every { steamStatus } returns flow { emit(line) }
        every { steamBaselinePending } returns flow { emit(pending) }
        coEvery { setSteamStatus(any()) } answers { line = firstArg<String?>().also { told += it.orEmpty() } }
        coEvery { setSteamBaselinePending(any()) } answers { pending = firstArg() }
    }
    private val files: FileRepository = mockk {
        coEvery { readFile(any()) } answers { disk[firstArg()] }
        coEvery { saveFileLocally(any(), any()) } answers { disk[firstArg()] = secondArg() }
        coEvery { fileExists(any()) } answers { disk.containsKey(firstArg()) }
        every { moveAsideCorrupt(any()) } answers { throw AssertionError("nothing here is unreadable") }
        every { getLocalFile(any()) } answers { File(root, firstArg<String>()) }
        coEvery { filesUnder(any()) } returns emptyList()
    }
    private val dao: FileContentDao = mockk {
        coEvery { pathsContaining(any()) } answers { disk.filter { it.value.contains(firstArg<String>()) }.keys.toList() }
        coEvery { pathsUnder(any()) } answers { disk.keys.filter { it.startsWith(firstArg<String>()) } }
    }
    private val discovery: VaultDiscoveryRepository = mockk { every { observeAttachmentIndex() } answers { flowOf(VaultFileIndex(emptyList())) } }
    private val assets: AssetRepository = mockk { every { safeFile(any()) } returns null }

    // The app's one git lock: a write that took it twice would never end.
    private val git = GitSyncCoordinator()
    private val games = GamesRepository(files, dao, mockk(relaxed = true), git, discovery, assets)
    private val library: PlatformLibrary = mockk { coEvery { comeBack(any(), any()) } returns ComeBack.Done(0) }
    private val board: DailyDashboardRepository = mockk(relaxed = true)
    private val client = SteamClient(steam)
    private val account = SteamAccount(client, secrets, preferences)
    private val sync = SteamSync(account, client, games, git, board, library)

    private suspend fun syncAt(time: String): Result<SteamSyncSummary> {
        val now = Instant.parse(time).toEpochMilli()
        return sync.sync(now, zone, writeClock = { now })
    }

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        mockkStatic(Log::class)
        every { Log.v(any(), any<String>()) } answers { log(secondArg()) }
        every { Log.d(any(), any<String>()) } answers { log(secondArg()) }
        every { Log.i(any(), any<String>()) } answers { log(secondArg()) }
        every { Log.w(any(), any<String>()) } answers { log(secondArg()) }
        every { Log.e(any(), any<String>()) } answers { log(secondArg()) }
        every { Log.i(any(), any(), any()) } answers { log(secondArg<String>() + thirdArg<Throwable>().stackTraceToString()) }
        every { Log.w(any(), any(), any()) } answers { log(secondArg<String>() + thirdArg<Throwable>().stackTraceToString()) }
        every { Log.e(any(), any(), any()) } answers { log(secondArg<String>() + thirdArg<Throwable>().stackTraceToString()) }
        disk["30_Areas/Games/Lantern_Bay/Lantern_Bay.md"] = "---\ntitle: \"Lantern Bay\"\ngame_template: other\ngame_state: done\n---\n# Lantern Bay\n"
        disk[GamesRepository.journalPath(LocalDate.of(2026, 12, 29))] = "# 2026-12-29\n\n## 🗓️ Timeline\n\n- 20:00 Dinner\n\n## 📝 Journal\n\n*No tasks*\n"
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        VaultWriteGate.readOnly = false
        root.deleteRecursively()
    }

    private fun log(text: String): Int {
        logged += text
        return 0
    }

    /** Neither the key nor the profile is anywhere but in the phone's key store. */
    private fun nothingLeaked(vararg messages: String?) {
        val everywhere = disk.map { (path, text) -> "$path: $text" } + logged + told + messages.map { it.orEmpty() }
        listOf(key, profile, "ashwalker").forEach { secret ->
            assertEquals(emptyList<String>(), everywhere.filter { it.contains(secret, ignoreCase = true) })
        }
    }

    @Test
    fun `connected, the played games get their page, and the next session its line on the day it was played`() = runTest {
        assertTrue(account.connect(key, address).isSuccess)
        val first = syncAt("2026-12-29T05:00:00Z").getOrThrow()

        assertEquals(SteamSyncSummary(titles = 3, sessions = 0, achievementSets = 1, pages = 1, pagesCreated = 2), first)
        val page = "30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md"
        val made = disk.getValue(page)
        assertTrue(made, made.contains("title: \"Ring of Ash\"\n"))
        assertTrue(made, made.contains("game_match: exact\n"))
        assertTrue("started on its first achievement", made.contains("started: '2026-11-02'\n"))
        assertTrue(
            made,
            made.endsWith("\n# Ring of Ash\n\n${SteamSection.HEADING}\n\n*1 of 2 achievements · 50 %*\n\n- ${SteamSection.ICON} First Flame — 2026-11-02\n")
        )
        assertFalse("an unearned name stays in the data file", made.contains("Last Flame"))
        assertTrue(disk.getValue("30_Areas/Games/Glass_Tower/Glass_Tower.md").contains("started: '2026-12-24'\n"))
        assertFalse("never opened: no page", disk.keys.any { "Tin_Orchard" in it })
        val links = games.links()
        assertEquals(page, links.consolePage(GameConsole.STEAM, "1001"))
        assertNull(links.consolePage(GameConsole.STEAM, "1003"))
        assertEquals(listOf("Ring of Ash™", "Glass Tower", "Tin Orchard"), games.steamSnapshot()!!.titles.map { it.name })
        assertTrue(disk.containsKey("10_Journal/data/games/steam/1001.json"))
        assertFalse("nothing to keep of a game without achievements", disk.containsKey("10_Journal/data/games/steam/1002.json"))
        assertTrue(games.sessions(YearMonth.of(2026, 12)).isEmpty())

        // 45 minutes that evening, and an achievement; the morning's sync finds both.
        minutes += 45
        lastPlayed = Instant.parse("2026-12-29T20:45:00Z").epochSecond
        earnedLast = true
        val second = syncAt("2026-12-30T05:00:00Z").getOrThrow()

        assertEquals(SteamSyncSummary(titles = 3, sessions = 1, achievementSets = 1, pages = 1, pagesCreated = 0), second)
        val session = games.sessions(YearMonth.of(2026, 12)).single()
        assertEquals(listOf("2026-12-29", "21:00", 45, "steam"), listOf(session.date, session.start, session.minutes, session.source))
        assertTrue(disk.getValue(page).endsWith("*2 of 2 achievements · 100 %*\n\n- ${SteamSection.ICON} First Flame — 2026-11-02\n- ${SteamSection.ICON} Last Flame — 2026-12-29\n"))
        val day = disk.getValue(GamesRepository.journalPath(LocalDate.of(2026, 12, 29)))
        assertTrue(day, day.contains("- 20:00 Dinner\n- 21:00 🎮 Ring of Ash · 45 min <!--game:Ring_of_Ash-->\n"))

        // The same answers again: nothing more to write.
        val before = disk.toMap()
        assertEquals(0, syncAt("2026-12-30T22:40:00Z").getOrThrow().sessions)
        assertEquals(before - GameFiles.STEAM_SNAPSHOT, disk.toMap() - GameFiles.STEAM_SNAPSHOT)
        nothingLeaked()
    }

    @Test
    fun `whatever goes wrong, no file, log line or message holds the key or the profile`() = runTest {
        val messages = mutableListOf<String?>()
        messages += account.connect("not a key", address).exceptionOrNull()?.message
        messages += account.connect("FEDCBA9876543210".repeat(2), profile).exceptionOrNull()?.message
        messages += account.connect(key, "me@example.com").exceptionOrNull()?.message
        assertNull(kept)
        assertTrue(account.connect(key, profile).isSuccess)
        assertTrue(syncAt("2026-12-29T05:00:00Z").isSuccess)
        val before = disk.toMap()

        val answers = listOf<() -> SteamHttpResponse>(
            { SteamHttpResponse(401, "<html>key=$key</html>") },
            { SteamHttpResponse(429, "") },
            { SteamHttpResponse(200, "{\"response\":{}}") },
            { SteamHttpResponse(200, "not json $profile") },
            { throw java.io.IOException("api.steampowered.com/?steamid=$profile") },
            // What nobody foresaw, with everything in its message and in its cause's.
            { throw IllegalStateException("Unexpected header $key", IllegalArgumentException("?steamid=$profile")) }
        )
        answers.forEach { answer ->
            broken = answer
            val failure = syncAt("2026-12-30T05:00:00Z").exceptionOrNull()
            messages += failure?.message
            messages += failure.toString()
        }
        assertEquals("a failed sync writes nothing", before, disk.toMap())
        assertEquals("paused|API|${Instant.parse("2026-12-30T05:00:00Z").toEpochMilli()}|The Steam sync failed: IllegalStateException.", line)
        messages += kept.toString()
        assertTrue("the failure is in the log all the same", logged.any { "IllegalStateException" in it })
        nothingLeaked(*messages.toTypedArray())

        account.disconnect()
        assertNull(kept)
        assertNull(line)
    }
}
