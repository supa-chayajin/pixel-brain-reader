package cloud.wafflecommons.pixelbrainreader.data.games.steam

import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Which Steam games find a page and which get one (15.1; the owner's answer of 29 December: the played ones). */
class SteamLinkingTest {

    private fun page(name: String) = GamePage(
        "30_Areas/Games/${name.replace(' ', '_')}.md", name, emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null
    )

    private fun game(id: String, name: String, minutes: Long = 0, lastPlayed: String? = null) =
        SteamTitleState(id, name, minutesPlayed = minutes, lastPlayed = lastPlayed)

    private val ring = page("Ring of Ash")
    private val tower = page("Glass Tower")
    private val library = SteamSnapshot(
        titles = listOf(
            game("1001", "RING OF ASH™", minutes = 90, lastPlayed = "2026-12-20T20:00:00Z"),
            game("1002", "Glass Tower"),
            game("1003", "Tin Orchard", minutes = 1, lastPlayed = "2026-12-21T20:00:00Z"),
            game("1004", "Lantern Bay"),
            game("1005", "Brick Wars", minutes = 600)
        )
    )

    @Test
    fun `a game finds its page by name, never opened or not`() {
        val links = SteamLinking.autoLinked(GameLinks(), library, listOf(ring, tower))
        assertEquals(ring.path, links.consolePage(GameConsole.STEAM, "1001"))
        // The page is there already (another platform's, or the owner's): this is that game.
        assertEquals(tower.path, links.consolePage(GameConsole.STEAM, "1002"))
        assertNull(links.consolePage(GameConsole.STEAM, "1003"))
        // Steam's links alone moved.
        assertEquals(GameLinks(), links.copy(steam = GameLinks().steam))
    }

    @Test
    fun `a link the owner made and a hidden game stay as they are`() {
        val owners = GameLinks().linkConsole(GameConsole.STEAM, "1001", tower.path).hideConsole(GameConsole.STEAM, "1002")
        assertEquals(owners, SteamLinking.autoLinked(owners, library, listOf(ring, tower)))
    }

    @Test
    fun `only a played game without a page gets one`() {
        val links = SteamLinking.autoLinked(GameLinks(), library, listOf(ring, tower)).hideConsole(GameConsole.STEAM, "1005")
        val candidate = SteamLinking.candidates(links, library).single()
        assertEquals("1003", candidate.titleId)
        assertEquals("Tin Orchard", candidate.name)
        assertEquals(Instant.parse("2026-12-21T20:00:00Z"), candidate.lastPlayed)
        // A link to a page the owner deleted counts: no new one comes.
        assertTrue(SteamLinking.candidates(links.linkConsole(GameConsole.STEAM, "1003", "30_Areas/Games/Gone.md"), library).isEmpty())
    }
}
