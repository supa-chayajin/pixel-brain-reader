package cloud.wafflecommons.pixelbrainreader.data.games

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What links.json keeps of a console that left with its games (15.1, PL), pure. */
class LeftPlatformTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }

    private val ring = "30_Areas/Games/Ring/Ring.md"
    private val bricks = "30_Areas/Games/Bricks/Bricks.md"
    private val deleted = "30_Areas/Games/Deleted/Deleted.md"
    private val kept = WaitingPage("Bricks", "10_Journal/data/games/waiting/Bricks-0123456789abcdef.txt", "10_Journal/data/games/waiting/Bricks-fedcba9876543210.jpg")
    private val another = WaitingPage("The other Bricks", "10_Journal/data/games/waiting/Bricks-1111111111111111.txt")
    private val other = "40_Archives/Games/Bricks/Bricks.md"

    private fun moving(page: WaitingPage) = page.copy(moving = true)

    /** Ring on both consoles, Bricks on Xbox alone, and an Xbox title whose page the owner deleted. */
    private val links = GameLinks(
        links = mapOf("PPSA1" to ring),
        hidden = listOf("PPSA9"),
        xbox = ConsoleLinks(links = mapOf("11" to ring, "22" to bricks, "33" to deleted), hidden = listOf("44", "22"))
    )

    /** Xbox gone with Bricks, whose page waits; Ring's stayed for PlayStation. */
    private val gone = links.leaving(GameConsole.XBOX, setOf(ring, bricks), mapOf(bricks to kept)).gone(GameConsole.XBOX)
    private val waits = Waiting(GameConsole.XBOX, bricks, kept)

    private fun xboxSession(title: String) =
        GameSessionRecord("x$title", "2026-11-20", "20:00", 60, GameSessionRecord.SOURCE_XBOX, titleId = title)

    @Test
    fun `a console leaves with the titles of the pages that are there, the others and what's hidden as they were`() {
        val after = links.leaving(GameConsole.XBOX, setOf(ring, bricks), mapOf(bricks to kept))

        // Its page may be there still: one standing at its place is itself.
        assertEquals(LeftPlatform(mapOf("11" to ring, "22" to bricks), mapOf(bricks to moving(kept)), unfinished = true), after.leftOf(GameConsole.XBOX))
        assertEquals(mapOf(bricks to moving(kept)), after.waiting)
        // The page the owner deleted: its link stays, so it stays deleted.
        assertEquals(mapOf("33" to deleted), after.linksOf(GameConsole.XBOX))
        assertEquals(listOf("44", "22"), after.xbox.hidden)
        // PlayStation has nothing to do with it.
        assertEquals(links.links, after.links)
        assertEquals(links.hidden, after.hidden)
        assertNull(after.leftOf(GameConsole.PSN))

        assertEquals(LeftPlatform(mapOf("11" to ring, "22" to bricks), mapOf(bricks to kept)), after.gone(GameConsole.XBOX).leftOf(GameConsole.XBOX))
        assertEquals("a console that hasn't left has nothing to end", links, links.gone(GameConsole.XBOX))
    }

    @Test
    fun `a page that stayed is on its way still, the ones that went are out`() {
        val both = links.linkConsole(GameConsole.XBOX, "66", other)
        val after = both.leaving(GameConsole.XBOX, setOf(ring, bricks, other), mapOf(bricks to kept, other to another)).gone(GameConsole.XBOX, stayed = setOf(other))

        assertEquals(mapOf(bricks to kept, other to moving(another)), after.leftOf(GameConsole.XBOX)!!.pages)
        assertTrue("asked again, it goes too", after.leftOf(GameConsole.XBOX)!!.unfinished)
        // A shared page that couldn't be written: every page is out, and there is something left to do.
        val shared = both.leaving(GameConsole.XBOX, setOf(ring, bricks), mapOf(bricks to kept)).gone(GameConsole.XBOX, whole = false)
        assertEquals(mapOf(bricks to kept), shared.leftOf(GameConsole.XBOX)!!.pages)
        assertTrue(shared.leftOf(GameConsole.XBOX)!!.unfinished)
        // Asked again, one that isn't there any more went the first time.
        val again = after.leaving(GameConsole.XBOX, setOf(ring), emptyMap())
        assertEquals(mapOf(bricks to kept, other to another), again.leftOf(GameConsole.XBOX)!!.pages)
    }

    @Test
    fun `asked again half-way, it takes what is still linked and forgets nothing`() {
        val half = links.leaving(GameConsole.XBOX, setOf(bricks), mapOf(bricks to kept))
        val whole = half.leaving(GameConsole.XBOX, setOf(ring), mapOf(ring to another))
        assertEquals(setOf("11", "22"), whole.leftOf(GameConsole.XBOX)!!.links.keys)
        assertEquals(mapOf(bricks to kept, ring to moving(another)), whole.waiting)
        assertEquals(setOf(kept.text, kept.picture, another.text), whole.kept)
    }

    @Test
    fun `two consoles' pages for one place wait apart, each found by its own first`() {
        // Bricks got another page meanwhile, PlayStation's, and it leaves too.
        val both = gone.link("PPSA3", bricks).leaving(GameConsole.PSN, setOf(bricks), mapOf(bricks to another)).gone(GameConsole.PSN)

        assertEquals(kept, both.waitingAt(bricks, GameConsole.XBOX)!!.page)
        assertEquals(another, both.waitingAt(bricks, GameConsole.PSN)!!.page)
        assertNull(both.waitingAt(ring))

        val withoutPsn = both.brought(listOf(both.waitingAt(bricks, GameConsole.PSN)!!))
        assertEquals("the other one waits on", Waiting(GameConsole.XBOX, bricks, kept), withoutPsn.waitingAt(bricks, GameConsole.PSN))
        assertEquals(setOf(kept.text, kept.picture), withoutPsn.kept)
    }

    @Test
    fun `back, its titles are linked again, to a page the owner deleted meanwhile too, and what's hidden stays hidden`() {
        val back = gone.brought(listOf(waits)).back(GameConsole.XBOX)
        assertEquals(links, back)
        // Linking a title by hand shows it again; coming back must not.
        assertEquals(listOf("44", "22"), back.xbox.hidden)
    }

    @Test
    fun `back, a link made meanwhile wins`() {
        val elsewhere = gone.linkConsole(GameConsole.XBOX, "22", ring)
        assertEquals(ring, elsewhere.back(GameConsole.XBOX).consolePage(GameConsole.XBOX, "22"))
    }

    @Test
    fun `on its way back, a page's new place is said first, its titles with it`() {
        // Ring went too, with PlayStation: both consoles' titles name a page that waits.
        val both = gone.leaving(GameConsole.PSN, setOf(ring), mapOf(ring to another)).gone(GameConsole.PSN)
        val beside = "30_Areas/Games/Ring/Ring (2).md"

        val returning = both.returning(GameConsole.XBOX, mapOf(waits to bricks, both.waitingAt(ring)!! to beside))

        assertEquals(mapOf("11" to beside, "22" to bricks), returning.leftOf(GameConsole.XBOX)!!.links)
        assertEquals(mapOf("PPSA1" to beside), returning.leftOf(GameConsole.PSN)!!.links)
        assertEquals("one found at its place there is itself", mapOf(bricks to moving(kept), beside to moving(another)), returning.waiting)
        val (first, second) = returning.waitingAt(bricks)!! to returning.waitingAt(beside)!!
        assertEquals("once they are in the library, none waits", emptyMap<String, WaitingPage>(), returning.brought(listOf(first, second)).waiting)
        assertEquals("one that couldn't be written is out as before", mapOf(beside to another), returning.brought(listOf(first), out = listOf(second)).waiting)
        // Stopped there, Remove its games still takes Xbox's out; PlayStation isn't coming back.
        assertTrue(returning.leftOf(GameConsole.XBOX)!!.unfinished)
        assertFalse(returning.leftOf(GameConsole.PSN)!!.unfinished)
        assertTrue("for New game, no console is coming back", both.returning(null, emptyMap()) == both)
    }

    @Test
    fun `a session finds the page its title had with its own console only`() {
        assertEquals(bricks, gone.leftPageFor(xboxSession("22")))
        assertNull(gone.leftPageFor(xboxSession("33")))
        assertNull(gone.leftPageFor(xboxSession("22").copy(source = GameSessionRecord.SOURCE_PSN)))
        assertNull(gone.leftPageFor(GameSessionRecord("m", "2026-11-20", "20:00", 60, GameSessionRecord.SOURCE_MANUAL, page = bricks)))
    }

    @Test
    fun `not a game, its titles are hidden for the console that left too, and nothing of it waits`() {
        val after = gone.notAGame(ring).notAGame(bricks)
        assertEquals(listOf("PPSA9", "PPSA1"), after.hidden)
        assertEquals(listOf("44", "22", "11"), after.xbox.hidden)
        assertTrue(after.waiting.isEmpty())

        // Another page stood there meanwhile: the one that waits, and its titles, wait on.
        val linked = gone.link("PPSA3", bricks).notAGame(bricks, another = true)
        assertEquals(listOf("PPSA9", "PPSA3"), linked.hidden)
        assertEquals(gone.xbox, linked.xbox)
    }

    @Test
    fun `a moved folder takes the page that waits, its titles and the other links`() {
        val once = gone.followed("30_Areas/Games", "40_Archives/Games")
        assertEquals(mapOf("40_Archives/Games/Bricks/Bricks.md" to kept), once.waiting)
        assertEquals("40_Archives/Games/Bricks/Bricks.md", once.leftPageFor(xboxSession("22")))
        assertEquals("40_Archives/Games/Ring/Ring.md", once.pageOf("PPSA1"))
        assertEquals(gone, once.followed("40_Archives/Games", "30_Areas/Games"))
        // A move that names none of them changes nothing.
        assertEquals(gone, gone.followed("20_Projects", "40_Archives"))

        // Two pages that wait never end up on one path.
        val both = links.leaving(GameConsole.XBOX, setOf(bricks), mapOf(bricks to kept, other to another)).gone(GameConsole.XBOX)
        assertEquals(both, both.followed("30_Areas/Games/Bricks", "40_Archives/Games/Bricks"))
    }

    @Test
    fun `a note that stood in a waiting page's place moves alone`() {
        assertEquals(gone, gone.followed(bricks, "00_Inbox/Bricks.md"))
        // The page that stayed is followed, its Xbox title with it.
        val filed = gone.followed(ring, "40_Archives/Ring.md")
        assertEquals("40_Archives/Ring.md", filed.pageOf("PPSA1"))
        assertEquals("40_Archives/Ring.md", filed.leftPageFor(xboxSession("11")))
        // Stopped half-way, it may be there still: then the page that moves is itself.
        val half = links.leaving(GameConsole.XBOX, setOf(bricks), mapOf(bricks to kept)).followed(bricks, "40_Archives/Bricks.md")
        assertEquals(mapOf("40_Archives/Bricks.md" to moving(kept)), half.waiting)
        assertEquals("40_Archives/Bricks.md", half.leftPageFor(xboxSession("22")))
        // Where it waits then, for the play typed for it.
        assertEquals(bricks, gone.waitingAfter(bricks, bricks, "00_Inbox/Bricks.md"))
        assertEquals(other, gone.waitingAfter(bricks, "30_Areas", "40_Archives"))
        assertNull("no page waits there", gone.waitingAfter(ring, "30_Areas", "40_Archives"))
    }

    @Test
    fun `links json without a console that left is written as before, and one with it is read back`() {
        val before = json.encodeToString(GameLinks.serializer(), links)
        assertFalse(before.contains("left") || before.contains("pages"))

        val both = gone.leaving(GameConsole.PSN, setOf(ring), mapOf(ring to another))
        val text = json.encodeToString(GameLinks.serializer(), both)
        assertEquals(both, json.decodeFromString(GameLinks.serializer(), text))
        // The names on disk are kept for good.
        listOf("left", "links", "pages", "unfinished", "title", "text", "picture", "moving").forEach { assertTrue(it, text.contains("\"$it\":")) }

        // A console that left with no page still says it left.
        val none = GameLinks().leaving(GameConsole.XBOX, emptySet(), emptyMap()).gone(GameConsole.XBOX)
        val read = json.decodeFromString(GameLinks.serializer(), json.encodeToString(GameLinks.serializer(), none))
        assertEquals(LeftPlatform(), read.leftOf(GameConsole.XBOX))
    }

    @Test
    fun `what waits has a file of its own, by its page's path and what it holds`() {
        val text = "Half the castle is up.".toByteArray()
        val name = GameFiles.waiting(bricks, text, "txt")
        assertTrue(name, Regex("10_Journal/data/games/waiting/Bricks-[0-9a-f]{16}\\.txt").matches(name))
        assertEquals(name, GameFiles.waiting(bricks, text, "txt"))
        assertNotEquals(name, GameFiles.waiting(bricks, "Down again.".toByteArray(), "txt"))
        assertNotEquals("the same words on another page", name, GameFiles.waiting("40_Archives/Bricks.md", text, "txt"))
        // A name any disk takes, however long the page's is.
        val long = GameFiles.waiting("Games/" + "Le château d'été : \uD83C\uDFF0 (2) ".repeat(9) + ".md", text, "jpg").substringAfterLast('/')
        assertTrue(long, long.length < 90 && Regex("[\\p{L}0-9_-]+\\.jpg").matches(long))
    }
}
