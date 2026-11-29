package cloud.wafflecommons.pixelbrainreader.ui.games

import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The game pickers' order (13.5, FV9): the game played last, then the ones being played, then the
 * next ones, then the favorites, then the rest, each tier A to Z. Start a session, both Link
 * pickers, the share screen's "Add the map to" and a shared image's "Picture for" all use it.
 */
class GameChooserOrderTest {

    private fun page(name: String, state: GameState, favorite: Boolean = false): GamePage {
        val key = name.replace(' ', '_')
        return GamePage("30_Areas/Games/$key/$key.md", name, emptyList(), GameTemplate.OTHER, state, null, null, favorite = favorite)
    }

    private val ringDone = page("Ring of Ash", GameState.DONE)
    private val towerPlaying = page("Glass Tower", GameState.PLAYING)
    private val orchardPlaying = page("Tin Orchard", GameState.PLAYING)
    private val bayNext = page("Lantern Bay", GameState.NEXT)
    private val bricksStarred = page("Brick Wars", GameState.BACKLOG, favorite = true)
    private val bricksTwoStarredDone = page("Brick Wars II", GameState.HUNDRED, favorite = true)
    private val bayPaused = page("Lantern Bay Tales", GameState.PAUSED)
    private val towerBacklog = page("Glass Tower Redux", GameState.BACKLOG)

    private val all = listOf(towerBacklog, bayPaused, bricksTwoStarredDone, bricksStarred, bayNext, orchardPlaying, towerPlaying, ringDone)

    private fun titles(pages: List<GamePage>) = pages.map { it.title }

    @Test
    fun `the game played last comes first, then Playing, Next, the favorites, then the rest A to Z`() {
        assertEquals(
            listOf(
                "Ring of Ash", // played last
                "Glass Tower", "Tin Orchard", // being played
                "Lantern Bay", // next
                "Brick Wars", "Brick Wars II", // the favorites, a Done one among them
                "Glass Tower Redux", "Lantern Bay Tales" // the rest
            ),
            titles(GameChooserOrder.of(all, lastPlayed = ringDone.path))
        )
    }

    @Test
    fun `the game played last comes first whatever its state`() {
        // A Done game with no star, or the next one: first all the same.
        assertEquals(ringDone, GameChooserOrder.of(all, ringDone.path).first())
        assertEquals(bayNext, GameChooserOrder.of(all, bayNext.path).first())
        // A game being played that was played last isn't listed twice: the others being played follow it.
        val order = GameChooserOrder.of(all, orchardPlaying.path)
        assertEquals(listOf("Tin Orchard", "Glass Tower", "Lantern Bay"), titles(order).take(3))
        assertEquals(all.size, order.size)
    }

    @Test
    fun `then the games being played, A to Z`() {
        val order = GameChooserOrder.of(listOf(bayNext, orchardPlaying, ringDone, towerPlaying), lastPlayed = null)
        assertEquals(listOf("Glass Tower", "Tin Orchard"), titles(order).take(2))
    }

    @Test
    fun `then the next ones, before any favorite`() {
        val order = GameChooserOrder.of(listOf(bricksStarred, bayNext, ringDone), lastPlayed = null)
        assertEquals(listOf("Lantern Bay", "Brick Wars", "Ring of Ash"), titles(order))
    }

    @Test
    fun `then the favorites wherever they stand, a favorite being played staying with Playing`() {
        val starredPlaying = page("Glass Tower Online", GameState.PLAYING, favorite = true)
        val order = GameChooserOrder.of(listOf(ringDone, bricksTwoStarredDone, bricksStarred, starredPlaying, towerBacklog), lastPlayed = null)
        assertEquals(listOf("Glass Tower Online", "Brick Wars", "Brick Wars II", "Glass Tower Redux", "Ring of Ash"), titles(order))
    }

    @Test
    fun `then the rest, A to Z whatever the case, paused and done alike`() {
        val lower = page("brick Wars Classic", GameState.DONE)
        val order = GameChooserOrder.of(listOf(ringDone, bayPaused, lower, towerBacklog), lastPlayed = null)
        assertEquals(listOf("brick Wars Classic", "Glass Tower Redux", "Lantern Bay Tales", "Ring of Ash"), titles(order))
    }

    @Test
    fun `without a game played last the order starts with Playing`() {
        val expected = listOf("Glass Tower", "Tin Orchard", "Lantern Bay", "Brick Wars", "Brick Wars II", "Glass Tower Redux", "Lantern Bay Tales", "Ring of Ash")
        assertEquals(expected, titles(GameChooserOrder.of(all, lastPlayed = null)))
        // A last played page that isn't in the list changes nothing.
        assertEquals(expected, titles(GameChooserOrder.of(all, lastPlayed = "30_Areas/Games/Gone/Gone.md")))
    }
}
