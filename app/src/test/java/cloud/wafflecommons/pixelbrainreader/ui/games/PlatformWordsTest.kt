package cloud.wafflecommons.pixelbrainreader.ui.games

import cloud.wafflecommons.pixelbrainreader.data.games.LeaveResult
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformGames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a platform's page says when its games leave the library, and come back (15.1, PL). */
class PlatformWordsTest {

    private val kept = "Your notes beside a page stay, and the hours you already played still count. Connect again and the pages come back as they were."
    private val games = PlatformGames(leaving = 157, staying = 17, ownWork = ('A'..'L').map { "Game $it" }, listed = 194)

    @Test
    fun `the dialog says what goes, what stays and what the owner had added`() {
        assertEquals(
            listOf(
                "The sign-in is forgotten and the nightly sync stops for Xbox.",
                "157 games are only on Xbox: their pages go. 17 are on another platform too: their pages stay, without Xbox's part.",
                "12 of the pages that go hold something you added: Game A, Game B, Game C, Game D, Game E, Game F and 6 more.",
                kept
            ),
            PlatformWords.before("Xbox", games, disconnects = true)
        )
        // Steam has a key, not a sign-in.
        assertEquals(
            "The key is forgotten and the nightly sync stops for Steam.",
            PlatformWords.before("Steam", games, disconnects = true, access = "key").first()
        )
        // Already disconnected: nothing about a sign-in.
        assertEquals(
            listOf("1 game is only on PlayStation: its page goes.", "One of the pages that go holds something you added: Ring of Ash.", kept),
            PlatformWords.before("PlayStation", PlatformGames(leaving = 1, ownWork = listOf("Ring of Ash"), listed = 1), disconnects = false)
        )
        assertEquals(
            listOf("1 is on another platform too: its page stays, without Xbox's part.", kept),
            PlatformWords.before("Xbox", PlatformGames(staying = 1), disconnects = false)
        )
    }

    @Test
    fun `the dialog says what it can while the games are counted, or can't be`() {
        val counting = PlatformWords.before("Xbox", null, disconnects = true)
        assertTrue(counting[1].startsWith("Its games leave your library: a page only Xbox has goes"))
        assertEquals(kept, counting.last())

        assertEquals(
            "Its games stay for now: the list of your games' links (links.json) can't be read.",
            PlatformWords.before("Xbox", PlatformGames(unreadable = true), disconnects = true).last()
        )
        assertEquals(
            "4 games it lists no longer show in the Games tab.",
            PlatformWords.before("Xbox", PlatformGames(listed = 4), disconnects = true).last()
        )
        // Nothing of it anywhere: the sign-in alone.
        assertEquals(1, PlatformWords.before("Xbox", PlatformGames(), disconnects = true).size)
    }

    @Test
    fun `a disconnected platform says what is still there`() {
        assertEquals("Xbox isn't connected. 157 game pages only Xbox has, 17 another platform has too.", PlatformWords.stillHere("Xbox", games))
        assertEquals("Xbox isn't connected. 1 game page only Xbox has.", PlatformWords.stillHere("Xbox", PlatformGames(leaving = 1)))
        assertEquals("Xbox isn't connected. 4 games of its list still show in the Games tab.", PlatformWords.stillHere("Xbox", PlatformGames(listed = 4)))
        assertTrue(PlatformGames(listed = 4).inLibrary)
        assertFalse(PlatformGames().inLibrary)
        assertFalse(PlatformGames(left = true, listed = 194).inLibrary)
    }

    @Test
    fun `the result counts what went, and a refusal says why and what to do`() {
        assertEquals(
            "Disconnected: Xbox no longer syncs. 157 game pages left your library, 17 stay, without Xbox's part.",
            PlatformWords.after("Xbox", LeaveResult.Done(157, 17), disconnected = true)
        )
        assertEquals("1 game page left your library.", PlatformWords.after("Xbox", LeaveResult.Done(1, 0), disconnected = false))
        assertEquals("1 stays, without PlayStation's part.", PlatformWords.after("PlayStation", LeaveResult.Done(0, 1), disconnected = false))
        // Nothing of it in the library.
        assertEquals("Disconnected: Xbox no longer syncs.", PlatformWords.after("Xbox", LeaveResult.Done(0, 0), disconnected = true))
        assertEquals("Xbox's games left your library.", PlatformWords.after("Xbox", LeaveResult.Done(0, 0), disconnected = false))
        assertEquals(
            "3 game pages left your library. 2 pages couldn't be written: tap Remove its games to finish.",
            PlatformWords.after("Xbox", LeaveResult.Done(3, 0, failed = 2), disconnected = false)
        )
        assertEquals(
            "Disconnected: Xbox no longer syncs. Its games stay for now: a session of Ring of Ash is running. End it, then tap Remove its games.",
            PlatformWords.after("Xbox", LeaveResult.Playing("Ring of Ash"), disconnected = true)
        )
        assertEquals(
            "Disconnected: Xbox no longer syncs. Its games stay for now: some of their pages changed on GitHub. Sync, then tap Remove its games.",
            PlatformWords.after("Xbox", LeaveResult.Behind, disconnected = true)
        )
        assertEquals(
            "Disconnected: Xbox no longer syncs. Its games stay for now: GitHub can't be reached, and may have newer pages. Once it can, tap Remove its games.",
            PlatformWords.after("Xbox", LeaveResult.Unreachable, disconnected = true)
        )
        listOf(LeaveResult.LinksUnreadable, LeaveResult.Failed).forEach { refusal ->
            val said = PlatformWords.after("Xbox", refusal, disconnected = false)
            assertTrue(said, said.startsWith("Xbox's games stay for now: ") && said.contains("ap Remove its games"))
        }
    }

    @Test
    fun `a sync says how many pages came back`() {
        assertEquals("", PlatformWords.back(0))
        assertEquals(" 1 game page is back.", PlatformWords.back(1))
        assertEquals(" 157 game pages are back.", PlatformWords.back(157))
    }
}
