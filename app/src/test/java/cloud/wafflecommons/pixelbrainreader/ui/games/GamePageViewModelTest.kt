package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.lifecycle.SavedStateHandle
import cloud.wafflecommons.pixelbrainreader.data.capture.PhotoReader
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementRecord
import cloud.wafflecommons.pixelbrainreader.data.games.AchievementSetFile
import cloud.wafflecommons.pixelbrainreader.data.games.GameArtRules
import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameGuidesView
import cloud.wafflecommons.pixelbrainreader.data.games.GameLinks
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.GamesConfig
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GuideCreateResult
import cloud.wafflecommons.pixelbrainreader.data.games.GuideKind
import cloud.wafflecommons.pixelbrainreader.data.games.GuideNote
import cloud.wafflecommons.pixelbrainreader.data.games.NotAGameResult
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.SteamSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.SteamTitleState
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * A game page's heart (13.5, FV3): shown at once, kept over a reload that read the page before the
 * tap's save, and put back by a refused write unless tapped again since, over mocked repositories.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GamePageViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val path = "30_Areas/Games/Tin_Orchard/Tin_Orchard.md"
    private val ticks = MutableStateFlow(0)

    /** The page on disk: what each load reads first. */
    private var content = page(favorite = false)

    private val games: GamesRepository = mockk()
    private val controller: GameSessionController = mockk()
    private val clock: AppClock = mockk()
    private val pictures: GamePictureSource = mockk()
    private val modes: ModesRepository = mockk()
    private val running = MutableStateFlow<RunningGame?>(null)
    private var viewModel: GamePageViewModel? = null

    private fun page(favorite: Boolean) = """
        ---
        game_template: other
        game_state: backlog
        game_favorite: $favorite
        ---
        # Tin Orchard
    """.trimIndent() + "\n"

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { games.changes } returns ticks
        coEvery { games.pageContent(path) } answers { content }
        coEvery { games.pages() } returns emptyList()
        coEvery { games.links() } returns GameLinks()
        coEvery { games.snapshot() } returns null
        coEvery { games.allSessions() } returns emptyList()
        every { games.resolver(any(), any()) } returns { _: GameSessionRecord -> null }
        coEvery { games.history(any()) } returns emptyList()
        coEvery { games.guides(any()) } returns GameGuidesView.EMPTY
        coEvery { games.config() } returns GamesConfig()
        every { controller.running } returns running
        every { clock.today } returns MutableStateFlow(LocalDate.of(2026, 11, 27))
        coEvery { pictures.artFor(any<GamePage>()) } returns GameArtRules.initialsOnly("Tin Orchard")
        every { modes.visibility } returns MutableStateFlow(Visibility())
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    private fun viewModel(): GamePageViewModel {
        val handle: SavedStateHandle = mockk()
        every { handle.get<String>("page") } returns path
        return GamePageViewModel(handle, games, controller, clock, pictures, mockk<PhotoReader>(), modes).also { viewModel = it }
    }

    private val GamePageViewModel.heart: Boolean? get() = state.value.page?.favorite

    @Test
    fun `a refused write puts the heart back and says so`() = runTest(testDispatcher) {
        coEvery { games.setFavorite(path, any(), any()) } returns false
        val vm = viewModel()
        runCurrent()
        assertEquals(false, vm.heart)

        vm.setFavorite(true)
        // At once, before the write runs.
        assertEquals(true, vm.heart)
        runCurrent()

        assertEquals(false, vm.heart)
        assertEquals("Couldn't save the favorite", vm.messages.first())
    }

    @Test
    fun `a refused write after a second tap keeps the second tap's heart`() = runTest(testDispatcher) {
        val refusal = CompletableDeferred<Unit>()
        coEvery { games.setFavorite(path, true, any()) } coAnswers { refusal.await(); false }
        coEvery { games.setFavorite(path, false, any()) } coAnswers { ticks.value += 1; true }
        val vm = viewModel()
        runCurrent()

        vm.setFavorite(true)
        runCurrent()
        vm.setFavorite(false)
        runCurrent()
        refusal.complete(Unit)
        runCurrent()

        assertEquals(false, vm.heart)
        assertEquals("Couldn't save the favorite", vm.messages.first())
    }

    @Test
    fun `a reload that read the page before the tap's save never shows the old heart`() = runTest(testDispatcher) {
        // The save writes the page, then ticks the games files, as GamesRepository's does.
        coEvery { games.setFavorite(path, true, any()) } coAnswers {
            content = page(favorite = true)
            ticks.value += 1
            true
        }
        val vm = viewModel()
        runCurrent()
        val hearts = mutableListOf<Boolean?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { hearts += it.page?.favorite } }

        // A checklist tick's reload, held once it has read the page (unstarred).
        val held = CompletableDeferred<Unit>()
        coEvery { games.pages() } coAnswers { held.await(); emptyList() }
        ticks.value = 1
        runCurrent()
        // The heart tapped meanwhile, and saved; then the held reload ends, and the save's.
        vm.setFavorite(true)
        runCurrent()
        held.complete(Unit)
        runCurrent()

        assertEquals(listOf(true), hearts.dropWhile { it != true }.distinct())
        assertEquals(true, vm.heart)
    }

    // --- Builds & guides (13.6, GV1, GV2) ---------------------------------------------------------

    private val folder = "30_Areas/Games/Tin_Orchard"
    private val build = GuideNote("$folder/Builds/Ember duelist.md", GuideKind.BUILD, "Ember duelist", "Ember duelist", "Fire first", pinned = true)

    @Test
    fun `a page on Steam shows its hours and achievements, a platform it isn't on never read (15-1)`() = runTest(testDispatcher) {
        coEvery { games.links() } returns GameLinks().linkConsole(GameConsole.STEAM, "1001", path).linkConsole(GameConsole.STEAM, "1005", path)
        coEvery { games.steamSnapshot() } returns SteamSnapshot(
            titles = listOf(
                SteamTitleState("1001", "Tin Orchard", minutesPlayed = 90), SteamTitleState("1005", "Tin Orchard Demo", minutesPlayed = 30),
                SteamTitleState("1002", "Another game", minutesPlayed = 600)
            )
        )
        coEvery { games.achievementSet(GameConsole.STEAM, "1001") } returns AchievementSetFile(
            "1001", "Tin Orchard",
            achievements = listOf(AchievementRecord("ACH_A", "First Apple"), AchievementRecord("ACH_B", "Last Apple", earnedAt = "2026-11-02T12:00:00Z"))
        )
        coEvery { games.achievementSet(GameConsole.STEAM, "1005") } returns null
        val vm = viewModel()
        runCurrent()

        val state = vm.state.value
        assertEquals("Tin Orchard", state.page?.title)
        assertEquals(2.0, state.hours!!, 1e-9)
        assertTrue("Steam measured it: the typed hours no longer count", state.measured)
        assertEquals(listOf("Last Apple", "First Apple"), state.steamAchievements.lines.map { it.record.name })
        assertEquals(1, state.steamAchievements.earned)
        assertTrue("nothing of it in Xbox's card", state.achievements.lines.isEmpty())
        assertEquals("both can be hidden by Not a game", 2, state.consoleTitles)
        coVerify(exactly = 0) { games.xboxSnapshot() }
        coVerify(exactly = 0) { games.achievementSet(GameConsole.XBOX, any()) }
    }

    @Test
    fun `the page lists its guides, and the Notes card the other notes only`() = runTest(testDispatcher) {
        val guides = GameGuidesView(mapOf(GuideKind.BUILD to listOf(build)), listOf("$folder/Lore.md"))
        coEvery { games.guides(any()) } returns guides
        val vm = viewModel()
        runCurrent()

        assertEquals(guides, vm.state.value.guides)
        assertEquals(listOf("$folder/Lore.md"), vm.state.value.folderNotes)
    }

    @Test
    fun `a new note opens once written, and each refusal says why`() = runTest(testDispatcher) {
        coEvery { games.createGuide(any(), GuideKind.BOSS, "Hollow warden", any(), any()) } returns
            GuideCreateResult.Created("$folder/Bosses/Hollow warden.md", fromTemplate = true)
        coEvery { games.createGuide(any(), GuideKind.QUEST, any(), any(), any()) } returns GuideCreateResult.NoFolder
        coEvery { games.createGuide(any(), GuideKind.GUIDE, any(), any(), any()) } returns GuideCreateResult.Failed
        val vm = viewModel()
        runCurrent()

        vm.createGuide(GuideKind.BOSS, "Hollow warden", mapOf("idea" to "Dodge left"))
        runCurrent()
        assertEquals("$folder/Bosses/Hollow warden.md", vm.opened.first())
        coVerify { games.createGuide(match { it.path == path }, GuideKind.BOSS, "Hollow warden", mapOf("idea" to "Dodge left"), LocalDate.of(2026, 11, 27)) }

        vm.createGuide(GuideKind.QUEST, "Lost bell", emptyMap())
        runCurrent()
        assertEquals("This game's page has no folder of its own", vm.messages.first())
        vm.createGuide(GuideKind.GUIDE, "Tin roads", emptyMap())
        runCurrent()
        assertEquals("Couldn't write the note", vm.messages.first())
    }

    @Test
    fun `a pin on the running game's page shows on its notification, a failed one says so`() = runTest(testDispatcher) {
        coEvery { games.setBuild(path, build.path, any()) } returns true
        coEvery { games.setBuild(path, null, any()) } returns false
        coEvery { controller.restore(any()) } returns Unit
        running.value = RunningGame(1_794_686_400_000L, path)
        val vm = viewModel()
        runCurrent()

        vm.setBuild(build.path)
        runCurrent()
        coVerify(exactly = 1) { controller.restore(any()) }

        vm.setBuild(null)
        runCurrent()
        assertEquals("Couldn't save the pinned build", vm.messages.first())
        coVerify(exactly = 1) { controller.restore(any()) }
    }

    @Test
    fun `nothing is pinned on a read-only device`() = runTest(testDispatcher) {
        val vm = viewModel()
        runCurrent()
        VaultWriteGate.readOnly = true

        vm.setBuild(build.path)
        runCurrent()
        coVerify(exactly = 0) { games.setBuild(any(), any(), any()) }
    }

    @Test
    fun `a second Not a game while the first waits does nothing, and the page closes once`() = runTest(testDispatcher) {
        val lock = CompletableDeferred<Unit>()
        coEvery { games.notAGame(path) } coAnswers {
            lock.await()
            NotAGameResult.DONE
        }
        val vm = viewModel()
        runCurrent()
        val closes = mutableListOf<Unit>()
        val collecting = launch { vm.closed.collect { closes += it } }

        vm.notAGame()
        runCurrent()
        vm.notAGame()
        runCurrent()
        lock.complete(Unit)
        runCurrent()

        coVerify(exactly = 1) { games.notAGame(path) }
        assertEquals(1, closes.size)
        collecting.cancel()
    }
}
