package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.AssetRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * A platform leaves the library with its games, and comes back with them (15.1, PL), over a real folder: what
 * goes, what waits, what stays to the byte, what refuses, what brings a page back, and the app ending anywhere.
 */
class PlatformLibraryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var phone: Device
    private var running: RunningGame? = null

    private val ring = "30_Areas/Games/Ring/Ring.md"
    private val bricks = "30_Areas/Games/Bricks/Bricks.md"
    private val bricksPicture = "30_Areas/Games/Bricks/Bricks (cover).jpg"
    private val tower = "30_Areas/Games/Bricks/Builds/Tower.md"
    private val solo = "30_Areas/Games/Solo/Solo.md"
    private val bricksBeside = "30_Areas/Games/Bricks/Bricks (2).md"
    private val soloBeside = "30_Areas/Games/Solo/Solo (2).md"
    private val star = "30_Areas/Games/Star/Star.md"
    private val deleted = "30_Areas/Games/Deleted/Deleted.md"
    private val day = LocalDate.of(2026, 11, 20)

    /** On both consoles, with the owner's words in and around the sections. */
    private val ringText = page("Ring of Ash", "game_state: playing", "game_favorite: true") +
        "My own words, kept to the byte.  \n\n" +
        "## 🏆 Trophies\n\n*1 of 12 trophies · 8 %*\n\n- 🥉 First Steps — 2025-03-02\n\n" +
        "${AchievementSection.HEADING}\n\n*1 of 40 achievements · 10 of 1000 G · 2 %*\n\n- ${AchievementSection.ICON} Hello — 2025-03-02 · 10 G\n\n" +
        "The hard ones wait for winter.\n\n## 📝 Notes\n\n- [x] The first bell\n"

    /** The same without Xbox: its heading and its lines gone, the owner's line of that section kept where it was. */
    private val ringWithoutXbox = page("Ring of Ash", "game_state: playing", "game_favorite: true") +
        "My own words, kept to the byte.  \n\n" +
        "## 🏆 Trophies\n\n*1 of 12 trophies · 8 %*\n\n- 🥉 First Steps — 2025-03-02\n\n" +
        "The hard ones wait for winter.\n\n## 📝 Notes\n\n- [x] The first bell\n"

    /** Windows' line endings, quotes and an accent: what comes back is this, to the byte. */
    private val bricksSection = "${AchievementSection.HEADING}\n\n*2 of 9 achievements · 20 of 1000 G · 22 %*\n\n"
    private val bricksText = page("Bricks", "game_state: backlog", "game_cover: \"[[Bricks (cover).jpg]]\"") + bricksSection + "Best with the kids' set: \"café\" \\ 100 %\r\n\tTwo by two.\n"
    private val soloText = page("Solo", "game_state: backlog")
    private val starText = page("Star", "game_state: done") + "Finished twice.\n"
    private val picture = ByteArray(5_000) { (it * 17).toByte() }

    private val links = GameLinks(
        links = mapOf("PPSA1" to ring, "PPSA2" to star),
        hidden = listOf("PPSA9"),
        xbox = ConsoleLinks(
            links = mapOf("11" to ring, "22" to bricks, "23" to bricks, "33" to solo, "44" to deleted),
            hidden = listOf("55")
        )
    )

    private fun page(title: String, vararg keys: String): String =
        "---\ntitle: \"$title\"\ndate_updated: '2026-11-01'\ngame_template: other\n" + keys.joinToString("") { "$it\n" } + "---\n# $title\n\n"

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        phone = device("phone")
    }

    /** A phone with the games above, a sync of Xbox and the day's play. */
    private fun device(name: String): Device = Device(temp.newFolder(name)).also { phone ->
        phone.write(ring, ringText)
        phone.write(bricks, bricksText)
        phone.file(bricksPicture).writeBytes(picture)
        phone.write(tower, "A tower.\n")
        phone.write(solo, soloText)
        phone.write(star, starText)
        phone.write(GameFiles.LINKS, linksText())
        val titles = listOf("11" to "RING OF ASH", "22" to "Bricks", "23" to "Bricks (X|S)", "33" to "Solo", "66" to "Never played")
        phone.write(GameFiles.XBOX_SNAPSHOT, """{"syncedAt":"2026-11-27T22:40:00Z","titles":[${titles.joinToString { (id, name) -> """{"titleId":"$id","name":"$name"}""" }}]}""")
        val sessions = listOf(
            """{"id":"x1","date":"$day","start":"20:00","minutes":20,"source":"xbox","titleId":"11"}""",
            """{"id":"x2","date":"$day","start":"21:00","minutes":60,"source":"xbox","titleId":"22"}""",
            """{"id":"m1","date":"$day","start":"22:30","minutes":30,"source":"manual","page":"$solo"}""",
            """{"id":"m2","date":"$day","start":"23:10","minutes":5,"source":"manual","page":"00_Inbox/Solo.md"}"""
        )
        phone.write(GameFiles.sessions("2026-11"), """{"sessions":[${sessions.joinToString()}]}""")
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    // --- Leaving ------------------------------------------------------------------------------------

    @Test
    fun `a game on both loses Xbox alone, one only on Xbox goes with its picture, and the notes beside it stay`() = runBlocking {
        assertEquals(LeaveResult.Done(removed = 2, stayed = 1), phone.library.leave(GameConsole.XBOX))

        assertEquals(ringWithoutXbox, phone.text(ring))
        assertFalse(phone.file(bricks).exists())
        assertFalse(phone.file(bricksPicture).exists())
        assertEquals("the build is the owner's", "A tower.\n", phone.text(tower))
        assertFalse("its own folder, empty, goes with it", phone.file(solo).parentFile!!.exists())
        assertEquals(starText, phone.text(star))

        val after = phone.games.links()
        assertEquals(links.links, after.links)
        assertEquals(mapOf("11" to ring, "22" to bricks, "23" to bricks, "33" to solo), after.xbox.left!!.links)
        assertFalse(after.xbox.left.unfinished)
        // The page the owner deleted keeps its link: no sync makes it again. What they hid stays hidden.
        assertEquals(mapOf("44" to deleted), after.xbox.links)
        assertEquals(listOf("55"), after.xbox.hidden)
        // What went waits, whole, in files that are no note; the page that stayed doesn't.
        assertEquals(mapOf(bricks to "Bricks", solo to "Solo"), after.waiting.mapValues { it.value.title })
        assertEquals(bricksText, phone.kept(bricks))
        assertEquals(soloText, phone.kept(solo))
        assertArrayEquals(picture, phone.file(after.waiting.getValue(bricks).picture!!).readBytes())
        assertNull(after.waiting.getValue(solo).picture)
        assertEquals(after.kept, phone.everything().keys.filter { it.startsWith(GameFiles.WAITING) }.toSet())
        assertTrue(after.kept.none { it.endsWith(".md") })

        // Asked again, there is nothing left to do.
        assertEquals(LeaveResult.Done(0, 0), phone.library.leave(GameConsole.XBOX))
        assertEquals(after, phone.games.links())
    }

    @Test
    fun `the hours already played go on counting, under the game's name`() = runBlocking {
        suspend fun minutes() = phone.games.dayLines(day).groupBy { it.page.title }.mapValues { (_, lines) -> lines.sumOf { it.minutes } }
        val before = minutes()
        assertEquals("a session typed before Solo's page was moved is its own too", mapOf("Ring of Ash" to 20, "Bricks" to 60, "Solo" to 35), before)

        phone.library.leave(GameConsole.XBOX)

        assertEquals(before, minutes())
        // An ordinary note in its place takes none of them.
        phone.write(solo, "Just a note.\n")
        assertEquals(before, minutes())
        val past = phone.games.past(phone.games.pages(), phone.games.links())
        assertEquals(setOf(bricks, solo), past.gone)
        assertEquals("Bricks", past.titles[bricks])
        // The library itself shows nothing of it: the shared page's own hours lose Xbox's.
        val resolve = phone.games.resolver(phone.games.pages(), phone.games.links())
        assertTrue(phone.games.sessionsBetween(day, day).none { it.source == GameSessionRecord.SOURCE_XBOX && resolve(it) != null })
    }

    @Test
    fun `nothing goes before it is kept`() = runBlocking {
        val before = phone.everything()
        // No room for the picture's copy, for the last page's text, then for links.json: nothing is left behind either.
        listOf(GameFiles.waiting(bricks, picture, "jpg"), GameFiles.waiting(solo, soloText.toByteArray(), "txt"), GameFiles.LINKS).forEach { full ->
            phone.stuck = full
            assertEquals(LeaveResult.Failed, phone.library.leave(GameConsole.XBOX))
            assertEquals(full, before, phone.everything())
            assertFalse(phone.file(GameFiles.WAITING).exists())
        }

        phone.stuck = null
        phone.onDelete = { path -> if (path.endsWith(".md")) assertTrue("$path is kept before it goes", phone.text(GameFiles.LINKS).contains("\"$path\": {")) }
        assertEquals(LeaveResult.Done(2, 1), phone.library.leave(GameConsole.XBOX))
    }

    @Test
    fun `unreadable links, a running session or a device that only reads remove nothing`() = runBlocking {
        phone.write(GameFiles.LINKS, "{not json")
        var before = phone.everything()
        assertEquals(LeaveResult.LinksUnreadable, phone.library.leave(GameConsole.XBOX))
        assertTrue(phone.library.gamesOf(GameConsole.XBOX).unreadable)
        assertEquals(before, phone.everything())
        phone.write(GameFiles.LINKS, linksText())

        running = RunningGame(1_000L, bricks)
        before = phone.everything()
        assertEquals(LeaveResult.Playing("Bricks"), phone.library.leave(GameConsole.XBOX))
        assertEquals(before, phone.everything())

        running = null
        VaultWriteGate.readOnly = true
        assertEquals(LeaveResult.ReadOnly, phone.library.leave(GameConsole.XBOX))
        assertEquals(before, phone.everything())
        VaultWriteGate.readOnly = false

        // A session of a game that stays isn't in the way.
        running = RunningGame(1_000L, ring)
        assertEquals(LeaveResult.Done(2, 1), phone.library.leave(GameConsole.XBOX))
    }

    @Test
    fun `while GitHub has a newer version of one of its pages, nothing goes`() = runBlocking {
        val before = phone.everything()
        listOf(
            ChangedPath(bricks, "modify"), ChangedPath(ring, "modify"), ChangedPath(solo, "delete"), ChangedPath(bricksPicture, "modify"),
            ChangedPath("40_Archives/Bricks.md", "rename", oldPath = bricks), ChangedPath(GameFiles.LINKS, "modify")
        ).forEach { change ->
            phone.onGitHub = listOf(ChangedPath("00_Inbox/Idea.md", "add"), change)
            assertEquals(change.toString(), LeaveResult.Behind, phone.library.leave(GameConsole.XBOX))
            assertEquals(before, phone.everything())
        }
        phone.sharesNothing = true
        assertEquals("a history written again", LeaveResult.Behind, phone.library.leave(GameConsole.XBOX))
        phone.sharesNothing = false
        phone.gitFails = true
        assertEquals(LeaveResult.Failed, phone.library.leave(GameConsole.XBOX))
        assertEquals(before, phone.everything())
        phone.gitFails = false

        // Offline, it may have one: nothing goes until it can be asked.
        phone.onGitHub = emptyList()
        phone.offline = true
        assertEquals(LeaveResult.Unreachable, phone.library.leave(GameConsole.XBOX))
        assertEquals(before, phone.everything())
        phone.offline = false

        // Other files changed there aren't in the way, a picture beside a page that stays among them.
        phone.onGitHub = listOf(ChangedPath("00_Inbox/Idea.md", "add"), ChangedPath(star, "modify"), ChangedPath("30_Areas/Games/Ring/Ring (cover).jpg", "modify"))
        assertEquals(LeaveResult.Done(2, 1), phone.library.leave(GameConsole.XBOX))
        assertEquals("asked each time", 10, phone.fetches)
    }

    @Test
    fun `a platform without a page there leaves offline too`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.library.leave(GameConsole.PSN)
        phone.games.updateLinks { it.copy(xbox = ConsoleLinks()) }
        phone.offline = true
        assertEquals(LeaveResult.Done(0, 0), phone.library.leave(GameConsole.XBOX))
        assertTrue(phone.library.gamesOf(GameConsole.XBOX).left)
    }

    @Test
    fun `a removal that stopped half-way is finished by asking again, with what was written since`() = runBlocking {
        phone.stuck = solo
        assertEquals(LeaveResult.Done(removed = 1, stayed = 1, failed = 1), phone.library.leave(GameConsole.XBOX))
        assertTrue(phone.games.links().xbox.left!!.unfinished)
        assertEquals(soloText, phone.text(solo))
        val still = phone.library.gamesOf(GameConsole.XBOX)
        assertTrue(still.inLibrary)
        assertEquals(1, still.leaving)

        phone.stuck = null
        phone.write(solo, soloText + "Written since.\n")
        assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.XBOX))
        assertEquals("the shared page is as it was after the first try", ringWithoutXbox, phone.text(ring))
        assertFalse(phone.file(solo).exists())
        val after = phone.games.links()
        assertFalse(after.xbox.left!!.unfinished)
        assertEquals("nothing forgotten on the way", setOf("11", "22", "23", "33"), after.xbox.left.links.keys)
        assertEquals(mapOf("44" to deleted), after.xbox.links)
        assertEquals(soloText + "Written since.\n", phone.kept(solo))
        assertTrue(phone.library.gamesOf(GameConsole.XBOX).left)
    }

    @Test
    fun `half-way out, what is put where a page went is another one, never taken for it`() = runBlocking {
        // A note, then a game's page made again on the desktop.
        for (another in listOf("A note of today.\n", page("Bricks", "game_state: playing") + "Started over.\n")) {
            val phone = device("another${another.length}")
            phone.stuck = solo
            assertEquals(LeaveResult.Done(removed = 1, stayed = 1, failed = 1), phone.library.leave(GameConsole.XBOX))
            phone.stuck = null
            phone.write(bricks, another)

            assertEquals("the page that had stayed, alone", 1, phone.library.gamesOf(GameConsole.XBOX).leaving)
            assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.XBOX))
            assertEquals(another, phone.text(bricks))
            assertEquals("the one that went waits", bricksText, phone.kept(bricks))

            assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))
            assertEquals(another, phone.text(bricks))
            assertTrue(phone.text(bricksBeside).endsWith("\tTwo by two.\n"))
        }
    }

    @Test
    fun `half-way back, what is put where a page still waits is another one too`() = runBlocking {
        // Right then, or once the platform was taken out again from there.
        for (takenOut in listOf(false, true)) {
            val phone = device("still$takenOut")
            phone.library.leave(GameConsole.XBOX)
            phone.stuck = solo
            assertEquals(ComeBack.Failed, phone.back(GameConsole.XBOX))
            phone.stuck = null
            if (takenOut) assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.XBOX))
            phone.write(solo, "Just a note.\n")

            assertEquals(ComeBack.Done(pages = if (takenOut) 2 else 1), phone.back(GameConsole.XBOX))
            assertEquals("Just a note.\n", phone.text(solo))
            assertEquals(soloText, phone.text(soloBeside))
            assertFalse(phone.file(GameFiles.WAITING).exists())
        }
    }

    @Test
    fun `not a game while it is on its way out, what was kept of it goes too`() = runBlocking {
        phone.stuck = solo
        phone.library.leave(GameConsole.XBOX)
        phone.stuck = null
        assertEquals(NotAGameResult.DONE, phone.games.notAGame(solo))

        assertFalse(phone.file(solo).exists())
        val links = phone.games.links()
        assertEquals(setOf(bricks), links.waiting.keys)
        assertEquals(links.kept, phone.everything().keys.filter { it.startsWith(GameFiles.WAITING) }.toSet())
        assertTrue(links.isHidden(GameConsole.XBOX, "33"))
    }

    @Test
    fun `a page written in while the games leave isn't lost`() = runBlocking {
        val since = soloText + "Written right then.\n"
        // Until the page before it goes: each is looked at right before its own turn.
        phone.onDelete = { path -> if (path == bricks) phone.write(solo, since) }
        assertEquals(LeaveResult.Done(removed = 1, stayed = 1, failed = 1), phone.library.leave(GameConsole.XBOX))
        assertEquals(since, phone.text(solo))

        phone.onDelete = {}
        assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.XBOX))
        assertEquals(since, phone.kept(solo))
    }

    @Test
    fun `connected again after a removal that stopped half-way, the page that never went is as it is now`() = runBlocking {
        phone.stuck = solo
        phone.library.leave(GameConsole.XBOX)
        phone.stuck = null
        phone.write(solo, soloText + "Written since.\n")

        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.XBOX))

        assertEquals(soloText + "Written since.\n", phone.text(solo))
        assertEquals("every title is linked again, nothing waits", links, phone.games.links())
        // What was kept of it is another text than the page's now: nothing asks for it, and nothing deletes it.
        assertEquals(listOf(soloText), phone.everything().keys.filter { it.startsWith(GameFiles.WAITING) }.map { phone.text(it) })
    }

    @Test
    fun `half-way out, a page another platform plays by then stays with it`() = runBlocking {
        phone.stuck = solo
        phone.library.leave(GameConsole.XBOX)
        phone.stuck = null
        phone.games.updateLinks { it.link("PPSA4", solo) }
        phone.write(solo, soloText + "Played on the other one.\n")

        assertEquals(LeaveResult.Done(removed = 0, stayed = 2), phone.library.leave(GameConsole.XBOX))
        assertEquals("only what went waits", setOf(bricks), phone.games.links().waiting.keys)
        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.XBOX))
        assertEquals(soloText + "Played on the other one.\n", phone.text(solo))
        assertEquals(links.copy(links = links.links + ("PPSA4" to solo)), phone.games.links())
    }

    @Test
    fun `what a platform has in the library is counted, the owner's own work named`() = runBlocking {
        val xbox = phone.library.gamesOf(GameConsole.XBOX)
        assertEquals(PlatformGames(leaving = 2, staying = 1, ownWork = listOf("Bricks"), listed = 5), xbox)
        assertTrue(xbox.inLibrary)
        // PlayStation's shared page stays with Xbox; it has no list of its own here.
        assertEquals(PlatformGames(leaving = 1, staying = 1, ownWork = listOf("Star")), phone.library.gamesOf(GameConsole.PSN))
    }

    @Test
    fun `Steam leaves and comes back like a console, its numbers never taken for Xbox's`() = runBlocking {
        val anvil = "30_Areas/Games/Anvil/Anvil.md"
        val part = "${SteamSection.HEADING}\n\n*1 of 3 achievements · 33 %*\n\n- ${SteamSection.ICON} Hello again — 2025-03-02\n\n"
        val anvilText = page("Anvil", "game_state: done") + part + "Worth a second go.\n"
        phone.write(anvil, anvilText)
        phone.write(ring, ringText.replace("The hard ones", part + "The hard ones"))
        // On Xbox 22 is Bricks; on Steam it's Ring of Ash.
        phone.games.updateLinks { it.linkConsole(GameConsole.STEAM, "22", ring).linkConsole(GameConsole.STEAM, "77", anvil) }
        phone.write(
            GameFiles.STEAM_SNAPSHOT,
            """{"syncedAt":"2026-11-27T22:40:00Z","titles":[{"titleId":"22","name":"Ring of Ash"},{"titleId":"77","name":"Anvil"},{"titleId":"78","name":"Never opened"}]}"""
        )
        val linked = phone.games.links()
        assertEquals(PlatformGames(leaving = 1, staying = 1, ownWork = listOf("Anvil"), listed = 3), phone.library.gamesOf(GameConsole.STEAM))

        assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.STEAM))

        assertFalse(phone.file(anvil).exists())
        assertEquals("both consoles' parts stay as they were", ringText, phone.text(ring))
        assertEquals(bricksText, phone.text(bricks))
        assertEquals(linked.xbox, phone.games.links().xbox)
        assertEquals(mapOf("22" to ring, "77" to anvil), phone.games.links().steam.left!!.links)

        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.STEAM))
        assertEquals(anvilText, phone.text(anvil))
        assertEquals(linked, phone.games.links())
    }

    // --- Coming back --------------------------------------------------------------------------------

    @Test
    fun `connected again, everything is as it was`() = runBlocking {
        val before = phone.everything()
        phone.library.leave(GameConsole.XBOX)
        phone.onSave = { path -> if (path == bricks) assertTrue("a page never comes back without its picture", phone.file(bricksPicture).isFile) }

        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))

        // Xbox's part of the shared page is the sync's to write again; every other file is as it was, none is left over.
        val now = phone.everything()
        assertEquals(before - ring - GameFiles.LINKS, now - ring - GameFiles.LINKS)
        assertEquals(ringWithoutXbox, phone.text(ring))
        assertEquals(links, phone.games.links())
        assertEquals("a platform that hadn't left has nothing to bring back", ComeBack.Done(0), phone.back(GameConsole.PSN))
        assertEquals(now, phone.everything())
    }

    @Test
    fun `a fresh copy of the vault holds all that comes back`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        val fresh = Device(temp.newFolder("fresh"))
        phone.vault.copyRecursively(fresh.vault)

        assertEquals(ComeBack.Done(pages = 2), fresh.back(GameConsole.XBOX))
        assertEquals(bricksText, fresh.text(bricks))
        assertArrayEquals(picture, fresh.file(bricksPicture).readBytes())
        assertEquals(soloText, fresh.text(solo))
        assertEquals(links, fresh.games.links())
    }

    @Test
    fun `a place taken meanwhile keeps what is there, and the page comes back beside it`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        // Bricks got a page again on the desktop, its own picture too, and a note of the owner's sits where Solo was.
        val again = page("Bricks", "game_state: playing", "game_cover: \"[[Bricks (cover).jpg]]\"") + "Started over.\n"
        phone.write(bricks, again)
        phone.file(bricksPicture).writeBytes(byteArrayOf(4, 5, 6))
        phone.write(solo, "Just a note.\n")

        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))

        assertEquals(again, phone.text(bricks))
        assertArrayEquals(byteArrayOf(4, 5, 6), phone.file(bricksPicture).readBytes())
        assertEquals("Just a note.\n", phone.text(solo))
        assertEquals("the same page, its picture named for it", bricksText.replace("[[Bricks (cover).jpg]]", "[[Bricks (2) (cover).jpg]]"), phone.text(bricksBeside))
        assertArrayEquals(picture, phone.file("30_Areas/Games/Bricks/Bricks (2) (cover).jpg").readBytes())
        assertEquals(soloText, phone.text(soloBeside))
        assertEquals(links.copy(xbox = links.xbox.copy(links = mapOf("11" to ring, "22" to bricksBeside, "23" to bricksBeside, "33" to soloBeside, "44" to deleted))), phone.games.links())
        assertFalse(phone.file(GameFiles.WAITING).exists())

        // It leaves and comes back from there like any other.
        val now = phone.everything()
        phone.library.leave(GameConsole.XBOX)
        phone.back(GameConsole.XBOX)
        assertEquals(now - GameFiles.LINKS, phone.everything() - GameFiles.LINKS)
    }

    @Test
    fun `a page that comes back beside a note keeps the play typed for it`() = runBlocking {
        fun minutes(device: Device) = runBlocking { device.games.dayLines(day).groupBy { it.page.title }.mapValues { (_, lines) -> lines.sumOf { it.minutes } } }
        val before = minutes(phone)
        phone.library.leave(GameConsole.XBOX)
        phone.write(solo, "Just a note.\n")

        phone.back(GameConsole.XBOX)

        assertEquals("by its own path, and by the one it had before a move", listOf(soloBeside, soloBeside), phone.typed())
        assertEquals(before, minutes(phone))
    }

    @Test
    fun `a game's page in its place keeps the play typed there`() = runBlocking {
        phone.games.addSessions(listOf(GameSessionRecord("m3", "$day", "18:00", 15, GameSessionRecord.SOURCE_MANUAL, page = bricks)))
        phone.library.leave(GameConsole.XBOX)
        phone.write(bricks, page("Bricks", "game_state: playing") + "Started over.\n")

        phone.back(GameConsole.XBOX)
        assertTrue("$bricks: ${phone.typed()}", bricks in phone.typed())
        assertTrue(phone.file(bricksBeside).isFile)
    }

    @Test
    fun `the past week's lines take the name a page comes back with`() = runBlocking {
        val yesterday = LocalDate.now().minusDays(1)
        val note = "10_Journal/$yesterday.md"
        phone.games.addSessions(listOf(GameSessionRecord("m4", "$yesterday", "21:00", 30, GameSessionRecord.SOURCE_MANUAL, page = solo)))
        phone.write(note, "# Yesterday\n\n## 🗓️ Timeline\n\n- 09:00 Coffee\n- 21:00 🎮 Solo · 30 min <!--game:Solo-->\n\n## 📝 Notes\n")
        phone.library.leave(GameConsole.XBOX)
        phone.write(solo, "Just a note.\n")

        phone.back(GameConsole.XBOX)

        val renamed = "# Yesterday\n\n## 🗓️ Timeline\n\n- 09:00 Coffee\n- 21:00 🎮 Solo · 30 min <!--game:Solo (2)-->\n\n## 📝 Notes\n"
        assertEquals(renamed, phone.text(note))
        phone.games.applyPastDay(yesterday)
        assertEquals("looked at again, the same play is there once", renamed, phone.text(note))
    }

    @Test
    fun `another picture in its picture's place never stands in for its own`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.file(bricksPicture).writeBytes(byteArrayOf(4, 5, 6))

        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))

        assertArrayEquals(byteArrayOf(4, 5, 6), phone.file(bricksPicture).readBytes())
        assertArrayEquals(picture, phone.file("30_Areas/Games/Bricks/Bricks (2) (cover).jpg").readBytes())
        assertTrue(phone.text(bricksBeside).contains("[[Bricks (2) (cover).jpg]]"))
        assertFalse(phone.file(bricks).exists())
        assertFalse(phone.file(GameFiles.WAITING).exists())

        // Its own, put there again by hand, is no reason to go elsewhere; nor is one beside a page that has none.
        phone.library.leave(GameConsole.XBOX)
        phone.file("30_Areas/Games/Bricks/Bricks (2) (cover).jpg").writeBytes(picture)
        phone.file("30_Areas/Games/Solo/Solo (cover).jpg").apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(7))
        phone.back(GameConsole.XBOX)
        assertTrue(phone.file(bricksBeside).isFile)
        assertEquals(soloText, phone.text(solo))
    }

    @Test
    fun `a page never comes back where another one waits, nor over a name of another case`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        // "Bricks (2)" is a page that waits too, and the free name after it is taken in capitals.
        phone.games.updateLinks { links ->
            val left = links.xbox.left!!
            links.copy(xbox = links.xbox.copy(left = left.copy(pages = left.pages + (bricksBeside to left.pages.getValue(solo)))))
        }
        phone.write(bricks, "A note.\n")
        phone.write("30_Areas/Games/Bricks/BRICKS (3).md", "Another.\n")

        assertEquals(ComeBack.Done(pages = 3), phone.back(GameConsole.XBOX))

        assertEquals("30_Areas/Games/Bricks/Bricks (4).md", phone.games.links().consolePage(GameConsole.XBOX, "22"))
        assertEquals(soloText, phone.text(bricksBeside))
        assertEquals("Another.\n", phone.text("30_Areas/Games/Bricks/BRICKS (3).md"))
    }

    @Test
    fun `a folder made again in another case is where its page comes back`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.write("30_Areas/Games/SOLO/Notes.md", "Mine.\n")
        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))
        assertEquals("30_Areas/Games/SOLO/Solo.md", phone.games.links().consolePage(GameConsole.XBOX, "33"))
        assertEquals(soloText, phone.text("30_Areas/Games/SOLO/Solo.md"))
    }

    @Test
    fun `two platforms' pages for one place never take each other's`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        // While Xbox's waits, Bricks gets another page, PlayStation's, and PlayStation leaves too.
        val again = page("Bricks", "game_state: playing") + "Started over.\n"
        phone.write(bricks, again)
        phone.games.updateLinks { it.link("PPSA3", bricks) }
        assertEquals(LeaveResult.Done(removed = 3, stayed = 0), phone.library.leave(GameConsole.PSN))

        phone.back(GameConsole.PSN)
        assertEquals("each finds its own", again, phone.text(bricks))
        phone.back(GameConsole.XBOX)
        assertEquals(again, phone.text(bricks))
        assertTrue(phone.text(bricksBeside).endsWith("\tTwo by two.\n"))
        assertEquals(bricks, phone.games.links().pageOf("PPSA3"))
        assertEquals(bricksBeside, phone.games.links().consolePage(GameConsole.XBOX, "22"))
        assertFalse(phone.file(GameFiles.WAITING).exists())
    }

    @Test
    fun `links json put back as it was, what was kept stays`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        // A conflict on it settled with the version from before.
        phone.write(GameFiles.LINKS, linksText())

        assertEquals(ComeBack.Done(0), phone.back(GameConsole.XBOX))
        assertEquals(LeaveResult.Done(removed = 0, stayed = 1), phone.library.leave(GameConsole.XBOX))
        phone.back(GameConsole.XBOX)
        val waiting = phone.everything().keys.filter { it.startsWith(GameFiles.WAITING) && it.endsWith(".txt") }
        assertEquals(setOf(bricksText, soloText), waiting.map { phone.text(it) }.toSet())
    }

    @Test
    fun `what was kept of a page deleted by hand, its platform comes back without it`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        assertTrue(phone.file(phone.games.links().waiting.getValue(solo).text).delete())

        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.XBOX))
        assertFalse(phone.file(solo).exists())
        assertEquals(links, phone.games.links())
    }

    @Test
    fun `a page comes back beside its notes when their folder moved`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        val moved = "40_Archives/Games/Bricks"
        phone.write("$moved/Builds/Tower.md", "A tower.\n")
        phone.file("30_Areas/Games/Bricks").deleteRecursively()
        assertTrue(phone.games.followMove("30_Areas/Games/Bricks", moved))

        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))

        assertEquals(bricksText, phone.text("$moved/Bricks.md"))
        assertArrayEquals(picture, phone.file("$moved/Bricks (cover).jpg").readBytes())
        assertFalse(phone.file(bricks).exists())
        assertEquals("$moved/Bricks.md", phone.games.links().consolePage(GameConsole.XBOX, "22"))
    }

    @Test
    fun `a note that stood in its place and moved away isn't followed`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.write("40_Archives/Idea.md", "Just a note.\n")
        val typed = phone.typed()
        assertTrue(phone.games.followMove(solo, "40_Archives/Idea.md"))
        assertEquals("nor by the play typed for the page that waits", typed, phone.typed())

        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))
        assertEquals(soloText, phone.text(solo))
        assertEquals("Just a note.\n", phone.text("40_Archives/Idea.md"))
        assertEquals(links, phone.games.links())
        assertEquals(typed, phone.typed())
    }

    @Test
    fun `the play typed for a page follows its folder while it waits, and a game's page made in its place`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        assertTrue(phone.games.followMove("30_Areas/Games", "40_Archives/Games"))
        assertEquals(listOf("40_Archives/Games/Solo/Solo.md", "00_Inbox/Solo.md"), phone.typed())
        assertTrue(phone.games.followMove("40_Archives/Games", "30_Areas/Games"))

        // The same game, begun again by hand there: its page takes the play along where it goes.
        phone.write("40_Archives/Solo.md", soloText + "Started over.\n")
        assertTrue(phone.games.followMove(solo, "40_Archives/Solo.md"))
        assertEquals(listOf("40_Archives/Solo.md", "00_Inbox/Solo.md"), phone.typed())
    }

    @Test
    fun `a game both platforms took along comes back with the one that's connected, alone`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        assertEquals("the shared page is PlayStation's alone by now", LeaveResult.Done(removed = 2, stayed = 0), phone.library.leave(GameConsole.PSN))
        assertFalse(phone.file(ring).exists())

        assertEquals(ComeBack.Done(pages = 3), phone.back(GameConsole.XBOX))
        val withoutTrophies = page("Ring of Ash", "game_state: playing", "game_favorite: true") +
            "My own words, kept to the byte.  \n\nThe hard ones wait for winter.\n\n## 📝 Notes\n\n- [x] The first bell\n"
        assertEquals(withoutTrophies, phone.text(ring))
        assertFalse("PlayStation's own game waits for PlayStation", phone.file(star).exists())
        assertEquals("Star", phone.games.past(phone.games.pages(), phone.games.links()).titles[star])

        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.PSN))
        assertEquals(starText, phone.text(star))
        assertEquals(links, phone.games.links())
    }

    @Test
    fun `a shared page moved and written in since comes back as it was last, where it went`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        // The owner files the page elsewhere and writes in it; then PlayStation leaves too.
        val moved = "40_Archives/Games/Ring/Ring.md"
        val since = ringWithoutXbox + "Written since.\n"
        phone.file(ring).delete()
        phone.write(moved, since)
        assertTrue(phone.games.followMove("30_Areas/Games/Ring", "40_Archives/Games/Ring"))
        phone.library.leave(GameConsole.PSN)
        assertFalse(phone.file(moved).exists())

        phone.back(GameConsole.XBOX)
        assertFalse("never its old text at its old place", phone.file(ring).exists())
        assertTrue(phone.text(moved), phone.text(moved).endsWith("- [x] The first bell\nWritten since.\n"))
        assertEquals(moved, phone.games.links().consolePage(GameConsole.XBOX, "11"))
        phone.back(GameConsole.PSN)
        assertEquals(moved, phone.games.links().pageOf("PPSA1"))
    }

    @Test
    fun `a shared page the owner deletes, or that isn't a game, stays gone when the platform is back`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.file(ring).delete()
        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))
        assertFalse(phone.file(ring).exists())
        assertEquals("its link stays, so no sync makes it again", ring, phone.games.links().consolePage(GameConsole.XBOX, "11"))

        phone.write(ring, ringText)
        phone.library.leave(GameConsole.XBOX)
        assertEquals(NotAGameResult.DONE, phone.games.notAGame(ring))
        phone.back(GameConsole.XBOX)
        assertFalse(phone.file(ring).exists())
        assertTrue("hidden for both", GameConsole.entries.zip(listOf("PPSA1", "11")).all { (console, id) -> phone.games.links().isHidden(console, id) })
    }

    @Test
    fun `a page brought back by one platform, then deleted, doesn't come back with the other`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.library.leave(GameConsole.PSN)
        phone.back(GameConsole.XBOX)
        assertTrue(phone.file(ring).delete())

        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.PSN))
        assertFalse(phone.file(ring).exists())
    }

    @Test
    fun `a game another platform has too finds its page again`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        assertEquals("a name no page that waits answers to", ComeBack.Done(0), phone.library.comeBack(GameConsole.PSN) { listOf(PageCandidate("PPSA7", "Paper Boats")) })

        // PlayStation lists Bricks now: its page is the one the owner had, not a blank one, without Xbox's part.
        assertEquals(ComeBack.Done(pages = 1), phone.library.comeBack(GameConsole.PSN) { listOf(PageCandidate("PPSA7", "Paper Boats"), PageCandidate("PPSA3", "BRICKS™")) })
        assertEquals(bricksText.replace(bricksSection, ""), phone.text(bricks))
        assertArrayEquals(picture, phone.file(bricksPicture).readBytes())
        assertEquals(setOf(solo), phone.games.links().waiting.keys)
        assertNotNull("Xbox is still away", phone.games.links().xbox.left)
        assertEquals("linked with it", links.links + ("PPSA3" to bricks), phone.games.links().links)

        // Xbox connected again only adds itself to it.
        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.XBOX))
        assertEquals(links.copy(links = links.links + ("PPSA3" to bricks)), phone.games.links())
    }

    @Test
    fun `pages that can't all be written back wait for the next sync`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.stuck = solo
        assertEquals(ComeBack.Failed, phone.back(GameConsole.XBOX))
        assertNotNull("it hasn't come back yet", phone.games.links().xbox.left)
        assertEquals(bricksText, phone.text(bricks))
        assertEquals("only what isn't back waits", setOf(solo), phone.games.links().waiting.keys)

        phone.stuck = null
        assertEquals(ComeBack.Done(pages = 1), phone.back(GameConsole.XBOX))
        assertEquals(soloText, phone.text(solo))
        assertEquals(links, phone.games.links())
    }

    @Test
    fun `a return that stopped half-way can still be taken out`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        phone.stuck = solo
        phone.back(GameConsole.XBOX)
        phone.stuck = null
        assertEquals("one is back", 1, phone.library.gamesOf(GameConsole.XBOX).leaving)

        assertEquals(LeaveResult.Done(removed = 1, stayed = 1), phone.library.leave(GameConsole.XBOX))

        assertFalse(phone.file(bricks).exists())
        assertEquals(setOf(bricks, solo), phone.games.links().waiting.keys)
        assertEquals(ComeBack.Done(pages = 2), phone.back(GameConsole.XBOX))
        assertEquals(links, phone.games.links())
    }

    // --- The app ending anywhere --------------------------------------------------------------------

    private var devices = 0

    /** A phone whose app ended right after the [k]th change of the disk that [doing] makes, once [before] was done. */
    private suspend fun ended(k: Int, before: suspend Device.() -> Unit = {}, doing: suspend Device.() -> Unit): Device = device("ended${devices++}").apply {
        before()
        endsAfter = k
        assertTrue("$k", runCatching { doing() }.exceptionOrNull() is CancellationException)
        endsAfter = null
    }

    private suspend fun changesOf(before: suspend Device.() -> Unit = {}, doing: suspend Device.() -> Unit): Pair<Device, Int> =
        device("whole${devices++}").let { whole ->
            whole.before()
            val start = whole.changes
            whole.doing()
            whole to whole.changes - start
        }

    private suspend fun assertSame(at: String, expected: Device, phone: Device) {
        assertEquals(at, expected.games.links(), phone.games.links())
        assertSameLibrary(at, expected, phone)
        assertEquals(at, expected.everything().keys, phone.everything().keys)
    }

    /** The same files with the same words, whatever waits. */
    private fun assertSameLibrary(at: String, expected: Device, phone: Device) {
        fun of(device: Device) = device.everything().filterKeys { it != GameFiles.LINKS && !it.startsWith(GameFiles.WAITING) }.mapValues { String(it.value.toByteArray()) }
        assertEquals(at, of(expected), of(phone))
    }

    @Test
    fun `the app ending after any write of a leaving, asking again finishes it`() = runBlocking {
        val (whole, changes) = changesOf { library.leave(GameConsole.XBOX) }
        assertTrue("$changes", changes >= 10)
        for (k in 1..changes) {
            val phone = ended(k) { library.leave(GameConsole.XBOX) }
            phone.library.leave(GameConsole.XBOX)
            assertSame("after $k of $changes", whole, phone)
        }
    }

    @Test
    fun `the app ending after any write of a leaving, connecting again brings all of it back`() = runBlocking {
        val before = phone.everything()
        val (_, changes) = changesOf { library.leave(GameConsole.XBOX) }
        for (k in 1..changes) {
            val phone = ended(k) { library.leave(GameConsole.XBOX) }
            assertTrue(phone.back(GameConsole.XBOX) is ComeBack.Done)
            assertEquals("after $k", links, phone.games.links())
            // Xbox's part of the shared page is the sync's to write again; copies kept before links.json said so are all that may stay.
            val now = phone.everything().filterKeys { !it.startsWith(GameFiles.WAITING) }
            assertEquals("after $k", before - ring - GameFiles.LINKS, now - ring - GameFiles.LINKS)
            assertTrue("after $k", phone.text(ring) in listOf(ringText, ringWithoutXbox))
        }
    }

    @Test
    fun `the app ending after any write of a return, the next sync finishes it, beside what took a place`() = runBlocking {
        val away: suspend Device.() -> Unit = {
            library.leave(GameConsole.XBOX)
            write(bricks, page("Bricks", "game_state: playing") + "Started over.\n")
        }
        val (whole, changes) = changesOf(away) { back(GameConsole.XBOX) }
        assertTrue("$changes", changes >= 8)
        val out = device("out").apply { away() }
        for (k in 1..changes) {
            val finished = ended(k, away) { back(GameConsole.XBOX) }
            assertTrue(finished.back(GameConsole.XBOX) is ComeBack.Done)
            assertSame("after $k of $changes", whole, finished)
            // Or taken out again from there, then connected for good.
            val taken = ended(k, away) { back(GameConsole.XBOX) }
            assertTrue(taken.library.leave(GameConsole.XBOX) is LeaveResult.Done)
            assertSameLibrary("after $k, out", out, taken)
            taken.back(GameConsole.XBOX)
            assertSame("after $k, out again", whole, taken)
        }
    }

    @Test
    fun `the app ending after any write of a return beside a note, the next sync finishes it with the play typed`() = runBlocking {
        val away: suspend Device.() -> Unit = {
            library.leave(GameConsole.XBOX)
            write(solo, "Just a note.\n")
        }
        val (whole, changes) = changesOf(away) { back(GameConsole.XBOX) }
        assertEquals(listOf(soloBeside, soloBeside), whole.typed())
        for (k in 1..changes) {
            val finished = ended(k, away) { back(GameConsole.XBOX) }
            assertTrue(finished.back(GameConsole.XBOX) is ComeBack.Done)
            assertSame("after $k of $changes", whole, finished)
        }
    }

    @Test
    fun `the app ending after any write of one page's return, it is never there twice`() = runBlocking {
        val away: suspend Device.() -> Unit = { library.leave(GameConsole.XBOX) }
        val again: suspend Device.() -> Unit = { library.comeBack(GameConsole.PSN) { listOf(PageCandidate("PPSA3", "Bricks")) } }
        val (whole, changes) = changesOf(away, again)
        whole.back(GameConsole.XBOX)
        for (k in 1..changes) {
            val phone = ended(k, away, again)
            phone.again()
            // A page that is there under its name is linked by the sync itself.
            phone.games.updateLinks { if (it.pageOf("PPSA3") == null) it.link("PPSA3", bricks) else it }
            phone.back(GameConsole.XBOX)
            assertFalse("after $k", phone.file(bricksBeside).exists())
            assertEquals("after $k", whole.games.links(), phone.games.links())
            assertEquals("after $k", whole.everything().keys, phone.everything().keys)
        }
    }

    @Test
    fun `a device that only reads brings nothing back`() = runBlocking {
        phone.library.leave(GameConsole.XBOX)
        val before = phone.everything()
        VaultWriteGate.readOnly = true
        assertEquals(ComeBack.Done(0), phone.back(GameConsole.XBOX))
        assertEquals(before, phone.everything())
    }

    // --- The vaults ---------------------------------------------------------------------------------

    private fun linksText(): String = """
        {"links":{"PPSA1":"$ring","PPSA2":"$star"},"hidden":["PPSA9"],
         "xbox":{"links":{"11":"$ring","22":"$bricks","23":"$bricks","33":"$solo","44":"$deleted"},"hidden":["55"]}}
    """.trimIndent()

    /** A phone's vault: the real games repository, over a real folder. */
    private inner class Device(val vault: File) {

        /** A file this device can neither delete nor write (a full disk, a file held). */
        var stuck: String? = null
        var onSave: (String) -> Unit = {}
        var onDelete: (String) -> Unit = {}

        /** The changes made to the disk so far, and how many more until the app ends (null: it doesn't). */
        var changes = 0
        var endsAfter: Int? = null

        private fun changed(done: Boolean): Boolean {
            if (done) {
                changes++
                endsAfter = endsAfter?.minus(1)
                if (endsAfter == 0) throw CancellationException("the app ended")
            }
            return done
        }

        /** What GitHub has that this phone doesn't. */
        var onGitHub: List<ChangedPath> = emptyList()
        var sharesNothing = false
        var gitFails = false
        var offline = false
        var fetches = 0

        private val files: FileRepository = mockk {
            coEvery { readFile(any()) } answers { file(firstArg()).takeIf { it.isFile }?.readText() }
            coEvery { fileExists(any()) } answers { file(firstArg()).exists() }
            coEvery { saveFileLocally(any(), any()) } answers {
                if (firstArg<String>() == stuck) throw IOException("no space")
                onSave(firstArg())
                write(firstArg(), secondArg())
                changed(true)
            }
            every { getLocalFile(any()) } answers { file(firstArg()) }
            every { moveAsideCorrupt(any()) } answers { throw AssertionError("nothing here is moved aside") }
        }
        private val notes: FileContentDao = mockk {
            coEvery { pathsContaining(any()) } answers { paths().filter { it.endsWith(".md") && file(it).readText().contains(firstArg<String>()) } }
            coEvery { pathsUnder(any()) } returns emptyList()
        }
        private val assets: AssetRepository = mockk {
            coEvery { writeAt(any(), any()) } answers {
                if (firstArg<String>() == stuck) {
                    false
                } else {
                    file(firstArg()).apply { parentFile!!.mkdirs() }.writeBytes(secondArg())
                    changed(true)
                }
            }
            coEvery { deleteAt(any()) } answers {
                onDelete(firstArg())
                firstArg<String>() != stuck && changed(file(firstArg()).delete())
            }
            coEvery { deleteFolderIfEmpty(any()) } answers { changed(file(firstArg()).let { it.list()?.isEmpty() == true && it.delete() }) }
            every { safeFile(any()) } answers { file(firstArg()).takeIf { it.isFile } }
        }
        private val controller: GameSessionController = mockk { coEvery { current() } answers { this@PlatformLibraryTest.running } }
        private val coordinator = GitSyncCoordinator()
        private val git: JGitProvider = mockk {
            coEvery { fetchOnly(any()) } answers {
                fetches++
                if (offline) Result.failure(IOException("no network")) else Result.success(Unit)
            }
            coEvery { headId() } returns "here"
            coEvery { trackedHead(any()) } answers { if (onGitHub.isEmpty() && !sharesNothing) "here" else "there" }
            coEvery { mergeBase("here", "there") } answers { if (gitFails) throw IOException("a commit that can't be read") else if (sharesNothing) null else "shared" }
            coEvery { changesBetween("shared", "there", strict = true) } answers { onGitHub }
        }

        val games = GamesRepository(files, notes, mockk(relaxed = true), coordinator, mockk(), assets)
        val library = PlatformLibrary(games, git, coordinator, controller)

        fun file(path: String) = File(vault, path)
        fun text(path: String): String = file(path).readText()
        fun write(path: String, content: String) = file(path).apply { parentFile!!.mkdirs() }.writeText(content)

        /** What is kept of the page that waits for [path]. */
        suspend fun kept(path: String): String = text(games.links().waiting.getValue(path).text)

        /** The pages the typed sessions name, in their order. */
        suspend fun typed(): List<String> = games.allSessions().filter { it.source == GameSessionRecord.SOURCE_MANUAL }.mapNotNull { it.page }

        /** [console] connected again, none of its titles new. */
        suspend fun back(console: GameConsole): ComeBack = library.comeBack(console) { emptyList() }

        private fun paths(): List<String> = vault.walkTopDown().filter { it.isFile }.map { it.relativeTo(vault).path }.toList()

        /** Every file of the vault, by path: what a refusal must leave as it was. */
        fun everything(): Map<String, List<Byte>> = paths().associateWith { file(it).readBytes().toList() }
    }
}
