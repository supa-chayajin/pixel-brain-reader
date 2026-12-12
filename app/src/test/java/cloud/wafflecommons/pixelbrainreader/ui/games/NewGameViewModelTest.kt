package cloud.wafflecommons.pixelbrainreader.ui.games

import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.NewGameCheck
import cloud.wafflecommons.pixelbrainreader.data.games.NewGameResult
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** New game (13.7, NG): one Create at a time, the page opened once written, each refusal's words. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewGameViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 12)
    private val games: GamesRepository = mockk()
    private val clock: AppClock = mockk()
    private var viewModel: NewGameViewModel? = null

    private val tower = GamePage(
        "30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, today, null
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { clock.today } returns MutableStateFlow(today)
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
    }

    private fun viewModel() = NewGameViewModel(games, clock).also { viewModel = it }

    @Test
    fun `a page written opens once, dated by AppClock's day`() = runTest(testDispatcher) {
        coEvery { games.createGame("Glass Tower", GameTemplate.SOULS_LIKE, GameState.PLAYING, today) } returns NewGameResult.Created(tower)
        val vm = viewModel()

        vm.create("Glass Tower", GameTemplate.SOULS_LIKE, GameState.PLAYING)
        assertTrue(vm.state.value.creating)
        runCurrent()

        assertEquals(NewGameUiState(), vm.state.value)
        assertEquals(tower.path, vm.created.first())
    }

    @Test
    fun `a refusal says why with the page to open, and a second tap waits for the first`() = runTest(testDispatcher) {
        val held = CompletableDeferred<Unit>()
        coEvery { games.createGame(any(), any(), any(), any()) } coAnswers {
            held.await()
            NewGameResult.Refused(NewGameCheck.Answered(tower))
        }
        val vm = viewModel()

        vm.create("glass tower", GameTemplate.OTHER, GameState.BACKLOG)
        runCurrent()
        vm.create("glass tower", GameTemplate.OTHER, GameState.BACKLOG)
        held.complete(Unit)
        runCurrent()

        coVerify(exactly = 1) { games.createGame(any(), any(), any(), any()) }
        assertFalse(vm.state.value.creating)
        assertEquals(NewGameRefusal("“Glass Tower” already has this title.", pagePath = tower.path, pageTitle = "Glass Tower"), vm.state.value.refusal)
        // The title changed: the refusal goes.
        vm.clearRefusal()
        assertNull(vm.state.value.refusal)
    }

    @Test
    fun `a write that throws reads as a page not written`() = runTest(testDispatcher) {
        coEvery { games.createGame(any(), any(), any(), any()) } throws IllegalStateException("disk")
        val vm = viewModel()

        vm.create("Glass Tower", GameTemplate.OTHER, GameState.BACKLOG)
        runCurrent()

        assertEquals(NewGameRefusal("The page couldn't be written."), vm.state.value.refusal)
        assertFalse(vm.state.value.creating)
    }

    @Test
    fun `Create waits for a title that makes a file name`() {
        assertFalse(NewGameLines.canCreate(""))
        assertFalse(NewGameLines.canCreate("   "))
        assertFalse(NewGameLines.canCreate("???"))
        assertFalse(NewGameLines.canCreate("™"))
        assertTrue(NewGameLines.canCreate("Glass Tower"))
        assertTrue(NewGameLines.canCreate(" 7 "))
        assertEquals(listOf(GameState.BACKLOG, GameState.NEXT, GameState.PLAYING), NewGameLines.STATES)
    }

    @Test
    fun `each refusal has its words and what it offers instead`() {
        assertNull(NewGameLines.refusal(NewGameResult.Created(tower)))
        // The owner's A15: a look-alike is a question, Create becomes Create anyway.
        assertEquals(
            NewGameRefusal("Looks like “Glass Tower”. Create anyway?", pagePath = tower.path, pageTitle = "Glass Tower", anyway = true),
            NewGameLines.refusal(NewGameResult.LooksLike(tower))
        )
        assertEquals(
            NewGameRefusal("The page “Glass Tower” is already where this one would go.", pagePath = tower.path, pageTitle = "Glass Tower"),
            NewGameLines.refusal(NewGameResult.Refused(NewGameCheck.Taken(tower.path, tower)))
        )
        assertEquals(
            NewGameRefusal("A note is already where this page would go.", notePath = "30_Areas/Games/Glass_Tower/glass_tower.md"),
            NewGameLines.refusal(NewGameResult.Refused(NewGameCheck.Taken("30_Areas/Games/Glass_Tower/glass_tower.md", null)))
        )
        val unknown = NewGameLines.refusal(NewGameResult.Refused(NewGameCheck.Taken(null, null)))!!
        assertNull(unknown.pagePath)
        assertNull(unknown.notePath)
        assertNull(NewGameLines.refusal(NewGameResult.Refused(NewGameCheck.Answered(null)))!!.pagePath)
        listOf(
            NewGameResult.Refused(NewGameCheck.NoTitle),
            NewGameResult.ReadOnly,
            NewGameResult.Failed
        ).forEach { result ->
            val refusal = NewGameLines.refusal(result)!!
            assertTrue(refusal.message.isNotBlank())
            assertNull(refusal.pagePath)
            assertNull(refusal.notePath)
        }
    }
}
