package cloud.wafflecommons.pixelbrainreader.data.games

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 13.3: `links.json` keeps PSN's keys as 12.17 wrote them and holds Xbox's apart. */
class GameLinksTest {

    /** The repository's own settings: unknown keys ignored, defaults not written. */
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }

    /** What an app older than 13.3 reads and writes. */
    @Serializable
    private data class LinksV1(val links: Map<String, String> = emptyMap(), val hidden: List<String> = emptyList())

    private val ring = "30_Areas/Games/Ring_of_Ash/Ring_of_Ash.md"
    private val bricks = "30_Areas/Games/Brick_Wars/Brick_Wars.md"

    @Test
    fun `PSN's keys read and write as in 13_2`() {
        val older = """{"links":{"PPSA00001_00":"$ring"},"hidden":["CUSA00002_00"]}"""
        val links = json.decodeFromString(GameLinks.serializer(), older)
        assertEquals(ring, links.pageOf("PPSA00001_00"))
        assertEquals(listOf("CUSA00002_00"), links.hidden)
        assertEquals(ConsoleLinks(), links.xbox)
        // Without an Xbox title, the file is written exactly as 13.2 wrote it.
        val written = json.encodeToString(GameLinks.serializer(), links)
        assertFalse(written.contains("xbox"))
        assertEquals(json.encodeToString(LinksV1.serializer(), LinksV1(links.links, links.hidden)), written)
        // An empty Xbox block is the default: never written.
        assertFalse(json.encodeToString(GameLinks.serializer(), links.copy(xbox = ConsoleLinks(emptyMap(), emptyList()))).contains("xbox"))
        // An Xbox block holding only hidden titles writes only them.
        val hiddenOnly = json.encodeToString(GameLinks.serializer(), links.hideConsole(GameConsole.XBOX, "1234567890"))
        assertTrue(hiddenOnly.contains("\"xbox\""))
        assertFalse(hiddenOnly.substringAfter("\"xbox\"").contains("\"links\""))
    }

    @Test
    fun `an older app's shape still reads PSN's links from a file with Xbox keys`() {
        val links = GameLinks(links = mapOf("PPSA00001_00" to ring), hidden = listOf("CUSA00002_00"))
            .linkConsole(GameConsole.XBOX, "1915865634", ring)
            .hideConsole(GameConsole.XBOX, "1234567890")
        val written = json.encodeToString(GameLinks.serializer(), links)
        assertTrue(written.contains("\"xbox\""))
        val older = json.decodeFromString(LinksV1.serializer(), written)
        assertEquals(mapOf("PPSA00001_00" to ring), older.links)
        assertEquals(listOf("CUSA00002_00"), older.hidden)
        // And it reads back whole.
        assertEquals(links, json.decodeFromString(GameLinks.serializer(), written))
        assertEquals(ring, json.decodeFromString(GameLinks.serializer(), written).consolePage(GameConsole.XBOX, "1915865634"))
    }

    @Test
    fun `console links, hides and pages are apart`() {
        var links = GameLinks()
            .link("PPSA00001_00", ring)
            .linkConsole(GameConsole.XBOX, "1915865634", ring)
            .linkConsole(GameConsole.XBOX, "1234567890", bricks)
        assertEquals(ring, links.consolePage(GameConsole.PSN, "PPSA00001_00"))
        assertNull(links.consolePage(GameConsole.XBOX, "PPSA00001_00"))
        assertNull(links.pageOf("1915865634"))
        assertEquals(listOf("1915865634"), links.consoleTitles(GameConsole.XBOX, ring))
        assertEquals(listOf("PPSA00001_00"), links.consoleTitles(GameConsole.PSN, ring))
        assertEquals(listOf("PPSA00001_00"), links.titlesOf(ring))

        links = links.hideConsole(GameConsole.XBOX, "1234567890")
        assertTrue(links.isHidden(GameConsole.XBOX, "1234567890"))
        assertFalse(links.isHidden(GameConsole.PSN, "1234567890"))
        // 13.4: a hidden title keeps its link, so Unhide gives it back as it was.
        assertEquals(bricks, links.consolePage(GameConsole.XBOX, "1234567890"))
        // Hidden twice, listed once; linked again, back in the library.
        links = links.hideConsole(GameConsole.XBOX, "1234567890")
        assertEquals(listOf("1234567890"), links.xbox.hidden)
        links = links.linkConsole(GameConsole.XBOX, "1234567890", bricks)
        assertFalse(links.isHidden(GameConsole.XBOX, "1234567890"))
        assertEquals(bricks, links.consolePage(GameConsole.XBOX, "1234567890"))

        // PSN through the console functions is PSN's own side.
        val psnHidden = links.hideConsole(GameConsole.PSN, "PPSA00001_00")
        assertEquals(listOf("PPSA00001_00"), psnHidden.hidden)
        assertTrue(psnHidden.isHidden(GameConsole.PSN, "PPSA00001_00"))
        assertEquals(ring, psnHidden.pageOf("PPSA00001_00"))
        assertEquals(links.xbox, psnHidden.xbox)
        assertEquals(ring, psnHidden.linkConsole(GameConsole.PSN, "PPSA00001_00", ring).pageOf("PPSA00001_00"))
        assertEquals(GameSessionRecord.SOURCE_PSN, GameConsole.PSN.source)
        assertEquals(GameSessionRecord.SOURCE_XBOX, GameConsole.XBOX.source)
        assertEquals("Xbox", GameConsole.XBOX.label)
    }

    @Test
    fun `Steam keeps its links, its hides and its key apart (15-1)`() {
        // The same number on Xbox and on Steam: two games.
        var links = GameLinks().linkConsole(GameConsole.XBOX, "1002", bricks).linkConsole(GameConsole.STEAM, "1002", ring)
        assertEquals(bricks, links.consolePage(GameConsole.XBOX, "1002"))
        assertEquals(ring, links.consolePage(GameConsole.STEAM, "1002"))
        assertEquals(listOf("1002"), links.consoleTitles(GameConsole.STEAM, ring))
        assertTrue(links.consoleTitles(GameConsole.XBOX, ring).isEmpty())

        links = links.hideConsole(GameConsole.STEAM, "1002")
        assertTrue(links.isHidden(GameConsole.STEAM, "1002"))
        assertFalse(links.isHidden(GameConsole.XBOX, "1002"))
        // A hide keeps the link; a link put back leaves the hide as it was.
        assertEquals(ring, links.consolePage(GameConsole.STEAM, "1002"))
        assertEquals(bricks, links.withLink(GameConsole.STEAM, "1002", bricks).consolePage(GameConsole.STEAM, "1002"))
        assertTrue(links.withLink(GameConsole.STEAM, "1002", null).isHidden(GameConsole.STEAM, "1002"))
        assertNull(links.withLink(GameConsole.STEAM, "1002", null).consolePage(GameConsole.STEAM, "1002"))

        assertEquals("steam", GameConsole.STEAM.source)
        assertEquals("Steam", GameConsole.STEAM.label)
        assertEquals(GameConsole.STEAM, GameConsole.of("steam"))
        assertEquals(GameConsole.PSN, GameConsole.of(GameSessionRecord.SOURCE_PSN))
        assertNull(GameConsole.of(GameSessionRecord.SOURCE_MANUAL))
        val played = GameSessionRecord("s", "2026-11-27", "20:00", 30, GameSessionRecord.SOURCE_STEAM, titleId = "1002")
        assertTrue(played.measured)
        assertEquals(ring, links.pageFor(played))
    }

    @Test
    fun `pageFor follows the session's source`() {
        // The same id on both consoles: each session finds its own console's page.
        val links = GameLinks().link("1915865634", bricks).linkConsole(GameConsole.XBOX, "1915865634", ring)
        fun session(source: String, titleId: String? = "1915865634", page: String? = null) =
            GameSessionRecord("s", "2026-11-27", "20:00", 30, source, titleId = titleId, page = page)
        assertEquals(bricks, links.pageFor(session(GameSessionRecord.SOURCE_PSN)))
        assertEquals(ring, links.pageFor(session(GameSessionRecord.SOURCE_XBOX)))
        assertEquals("manual.md", links.pageFor(session(GameSessionRecord.SOURCE_MANUAL, titleId = null, page = "manual.md")))
        assertNull(links.pageFor(session(GameSessionRecord.SOURCE_XBOX, titleId = "999")))
        assertNull(links.pageFor(session(GameSessionRecord.SOURCE_MANUAL, titleId = null)))
    }

    @Test
    fun `unhide brings a title back to the fold, its link untouched`() {
        val hidden = GameLinks()
            .link("PPSA00001_00", ring)
            .linkConsole(GameConsole.XBOX, "1915865634", ring)
            .hideConsole(GameConsole.PSN, "PPSA00001_00")
            .hideConsole(GameConsole.XBOX, "1915865634")
            .hideConsole(GameConsole.XBOX, "1234567890")
        // The links stay through the hide: a session still finds its page.
        assertEquals(ring, hidden.pageFor(GameSessionRecord("s", "2026-11-27", "20:00", 30, GameSessionRecord.SOURCE_XBOX, titleId = "1915865634")))
        val back = hidden.unhideConsole(GameConsole.XBOX, "1915865634").unhideConsole(GameConsole.PSN, "PPSA00001_00")
        assertFalse(back.isHidden(GameConsole.XBOX, "1915865634"))
        assertFalse(back.isHidden(GameConsole.PSN, "PPSA00001_00"))
        assertTrue(back.isHidden(GameConsole.XBOX, "1234567890"))
        assertEquals(ring, back.consolePage(GameConsole.XBOX, "1915865634"))
        assertEquals(ring, back.pageOf("PPSA00001_00"))
        // Unhiding a title that isn't hidden changes nothing; a title hidden without a link has none after.
        assertEquals(back, back.unhideConsole(GameConsole.XBOX, "999"))
        assertNull(back.unhideConsole(GameConsole.XBOX, "1234567890").consolePage(GameConsole.XBOX, "1234567890"))
        assertEquals(GameLinks(), GameLinks().hide("CUSA00002_00").unhide("CUSA00002_00"))
    }
}
