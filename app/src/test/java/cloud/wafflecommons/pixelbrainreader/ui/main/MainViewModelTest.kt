package cloud.wafflecommons.pixelbrainreader.ui.main

import cloud.wafflecommons.pixelbrainreader.data.ai.GeminiRagManager
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileEntity
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoveOutcome
import cloud.wafflecommons.pixelbrainreader.data.repository.MoveRecord
import cloud.wafflecommons.pixelbrainreader.data.repository.NoteMoves
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove
import cloud.wafflecommons.pixelbrainreader.data.repository.TemplateRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultExportRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.utils.SoundEffectManager
import cloud.wafflecommons.pixelbrainreader.ui.utils.UiEffectManager
import cloud.wafflecommons.pixelbrainreader.widget.manager.WidgetSnapshotManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val fileRepository: FileRepository = mockk(relaxed = true)
    private val dailyNoteRepository: DailyNoteRepository = mockk(relaxed = true)
    private val templateRepository: TemplateRepository = mockk(relaxed = true)
    private val secretManager: SecretManager = mockk(relaxed = true)
    private val userPrefs: UserPreferencesRepository = mockk(relaxed = true)
    private val geminiRagManager: GeminiRagManager = mockk(relaxed = true)
    private val widgetSnapshotManager: WidgetSnapshotManager = mockk(relaxed = true)
    private val uiEffectManager: UiEffectManager = mockk(relaxed = true)
    private val gamificationRepository: GamificationRepository = mockk(relaxed = true)
    private val syncOrchestrator: SyncOrchestrator = mockk(relaxed = true)
    private val vaultExportRepository: VaultExportRepository = mockk(relaxed = true)
    private val pushScheduler: VaultPushScheduler = mockk(relaxed = true)
    private val soundEffectManager: SoundEffectManager = mockk(relaxed = true)
    private val appClock: AppClock = mockk(relaxed = true)
    private val vaultDiscoveryRepository: cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository = mockk(relaxed = true)
    private val modesRepository: cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository = mockk(relaxed = true)
    private val noteMoves: NoteMoves = mockk(relaxed = true)

    private lateinit var viewModel: MainViewModel
    private val testDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { appClock.today } returns MutableStateFlow(LocalDate.of(2026, 1, 1))
        every { appClock.foregroundEvents } returns MutableSharedFlow()
        every { syncOrchestrator.syncState } returns MutableStateFlow(SyncState.Idle)
        every { fileRepository.getFiles(any()) } returns flowOf(emptyList())
        every { fileRepository.getFileContentFlow(any()) } returns flowOf("")
        every { userPrefs.listPaneWidth } returns flowOf(360f)
        every { userPrefs.soundEffectsEnabled } returns flowOf(true)
        every { modesRepository.visibility } returns
            MutableStateFlow(cloud.wafflecommons.pixelbrainreader.data.modes.Visibility.ALL)
        every { vaultDiscoveryRepository.observeAttachmentIndex() } returns
            flowOf(cloud.wafflecommons.pixelbrainreader.data.utils.VaultFileIndex.EMPTY)
        every { vaultDiscoveryRepository.observeNotePaths() } returns flowOf(emptyList())

        viewModel = MainViewModel(
            repository = fileRepository,
            dailyNoteRepository = dailyNoteRepository,
            templateRepository = templateRepository,
            secretManager = secretManager,
            userPrefs = userPrefs,
            geminiRagManager = geminiRagManager,
            widgetSnapshotManager = widgetSnapshotManager,
            uiEffectManager = uiEffectManager,
            gamificationRepository = gamificationRepository,
            syncOrchestrator = syncOrchestrator,
            vaultExportRepository = vaultExportRepository,
            pushScheduler = pushScheduler,
            soundEffectManager = soundEffectManager,
            appClock = appClock,
            appScope = CoroutineScope(testDispatcher),
            vaultDiscoveryRepository = vaultDiscoveryRepository,
            modesRepository = modesRepository,
            noteMoves = noteMoves
        )
    }

    @After
    fun tearDown() {
        // flowOn(Dispatchers.Default) and withContext(Dispatchers.IO) inside: wait for them before Main goes away.
        viewModel.cancelAndAwait()
        Dispatchers.resetMain()
    }

    @Test
    fun `a renamed picture keeps its own name, a note keeps its md, and the move offers Undo`() = runTest {
        val record = MoveRecord(
            "00_Inbox/Plan.md", "00_Inbox/Roadmap.md", listOf(PathMove("00_Inbox/Plan.md", "00_Inbox/Roadmap.md")),
            emptyList(), 2, LocalDate.of(2026, 1, 1), false, emptySet(), emptySet()
        )
        coEvery { noteMoves.relocate(any(), any(), any()) } returns MoveOutcome.Done(record)
        coEvery { noteMoves.undo(any()) } returns MoveOutcome.Done(record)

        viewModel.renameFile("sunset.png", GithubFileDto("photo.png", "assets/photo.png", "file", null))
        coVerify(timeout = 5_000) { noteMoves.relocate("assets/photo.png", "assets/sunset.png", any()) }
        val first = withTimeout(5_000) { viewModel.moveUndo.first { it != null } }!!
        viewModel.renameFile("Roadmap", GithubFileDto("Plan.md", "00_Inbox/Plan.md", "file", null))
        coVerify(timeout = 5_000) { noteMoves.relocate("00_Inbox/Plan.md", "00_Inbox/Roadmap.md", any()) }
        val offer = withTimeout(5_000) { viewModel.moveUndo.first { it != null && it.id != first.id } }!!
        assertEquals("Renamed · links updated in 2 notes", offer.message)

        // The first rename's snackbar answers late: the second move's offer stays.
        viewModel.moveUndoShown(first.id)
        viewModel.undoMove(first.id)
        assertEquals(offer, viewModel.moveUndo.value)

        viewModel.undoMove(offer.id)

        coVerify(timeout = 5_000) { noteMoves.undo(record) }
        assertEquals(null, viewModel.moveUndo.value)
    }

    @Test
    fun `a rename never takes a slash or a dot name, which would move the note`() = runTest {
        for (name in listOf("../99_Private/Plan", "Sub/Plan", "..", ".", " ")) {
            viewModel.renameFile(name, GithubFileDto("Plan.md", "00_Inbox/Plan.md", "file", null))
        }
        coVerify(exactly = 0) { noteMoves.relocate(any(), any(), any()) }
    }

    @Test
    fun refreshCurrentFolder_SyncsRepository_AndReconcilesVault() = runTest {
        val owner = "owner"
        val repo = "repo"
        every { secretManager.getRepoInfo() } returns Pair(owner, repo)
        coEvery { fileRepository.syncRepository(owner, repo) } returns Result.success(Unit)

        viewModel.refreshCurrentFolder()

        // The refresh reads the repository info on Dispatchers.IO, a real thread advanceUntilIdle()
        // doesn't wait for: each verification waits for its call instead.
        coVerify(timeout = 5_000) { fileRepository.syncRepository(owner, repo) }
        coVerify(timeout = 5_000) { syncOrchestrator.reconcileVaultIntoRoom() }
        coVerify(timeout = 5_000) { widgetSnapshotManager.updateSnapshot() }
    }

    @Test
    fun refreshCurrentFolder_DoesNotReconcile_OnFailure() = runTest {
        val owner = "owner"
        val repo = "repo"
        every { secretManager.getRepoInfo() } returns Pair(owner, repo)
        coEvery { fileRepository.syncRepository(owner, repo) } returns Result.failure(Exception("Network error"))

        viewModel.refreshCurrentFolder()

        // Past the Dispatchers.IO hop, the failure is recorded before anything could reconcile.
        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.error != null } }
        }
        assertEquals("Sync Failed: Network error", state.error)
        coVerify { fileRepository.syncRepository(owner, repo) }
        coVerify(exactly = 0) { syncOrchestrator.reconcileVaultIntoRoom() }
    }

    @Test
    fun restoreRevision_WritesTheOldVersion_WithoutGrantingTaskXp_AndCanBeUndone() = runTest {
        val path = "20_Projects/plan.md"
        viewModel.loadFile(
            cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto(
                name = "plan.md", path = path, type = "file",
                downloadUrl = null, sha = null, lastModified = 0L
            )
        )
        viewModel.onContentChanged("- [ ] ship it\n")
        advanceUntilIdle()

        // The old version had the task checked: restoring it is not the user completing a task.
        viewModel.restoreRevision("- [x] ship it\n")
        advanceUntilIdle()

        coVerify(exactly = 0) { gamificationRepository.processTaskCompletion(any()) }
        coVerify { fileRepository.saveFileLocally(path, "- [x] ship it\n") }
        assertEquals("- [x] ship it\n", viewModel.unsavedContent)
        assertEquals("Version restored", viewModel.restoreUndo.value)

        viewModel.undoRestore()
        advanceUntilIdle()

        coVerify { fileRepository.saveFileLocally(path, "- [ ] ship it\n") }
        assertEquals("- [ ] ship it\n", viewModel.unsavedContent)
        assertEquals(null, viewModel.restoreUndo.value)
    }

    @Test
    fun aDesktopMirror_NeverOpensInTheEditor_NorTakesARestore() = runTest {
        val path = "20_Projects/21_Demo/Repo/Docs/guide.md"
        val mirror = "---\ntitle: \"Guide\"\nmirror_of: \"demo:docs/guide.md\"\n---\n# Guide\n"
        every { fileRepository.getFileContentFlow(path) } returns flowOf(mirror)
        viewModel.loadFile(
            cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto(
                name = "guide.md", path = path, type = "file",
                downloadUrl = null, sha = null, lastModified = 0L
            )
        )
        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.isGeneratedNote } }
        }
        assertEquals(false, state.isEditing)

        viewModel.toggleEditMode()
        viewModel.restoreRevision("---\ntitle: \"Guide\"\n---\n# An older guide\n")
        advanceUntilIdle()

        // Entering the editor would have copied the note into the editor buffer.
        assertEquals(null, viewModel.unsavedContent)
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun aDesktopWorklog_NeverOpensInTheEditor_NorTakesARestore() = runTest {
        // A plain note by its content: only its path says the desktop's worktrace rewrites it.
        val path = "20_Projects/21_Demo/Worklog/2026-11-10.md"
        val worklog = "---\ntitle: \"Worklog 2026-11-10\"\n---\n## 🧬 Commits\n\n- demo: abc123 feat: x\n"
        every { fileRepository.getFileContentFlow(path) } returns flowOf(worklog)
        viewModel.loadFile(
            cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto(
                name = "2026-11-10.md", path = path, type = "file",
                downloadUrl = null, sha = null, lastModified = 0L
            )
        )
        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.isGeneratedNote && it.selectedFileContent != null } }
        }
        assertEquals(true, state.isWorklogNote)
        assertEquals(false, state.isEditing)

        viewModel.toggleEditMode()
        viewModel.restoreRevision("---\ntitle: \"Worklog\"\n---\n## 🧬 Commits\n")
        advanceUntilIdle()

        assertEquals(null, viewModel.unsavedContent)
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun timeMachine_IsDisabledForEncryptedNotes() = runTest {
        assertEquals(emptyList<Any>(), viewModel.getFileCommitHistory("99_Private/diary.md.enc"))
        assertEquals(null, viewModel.getFileContentAtCommit("99_Private/diary.md.enc", "abc"))
        coVerify(exactly = 0) { fileRepository.getFileCommitHistory(any(), any()) }
    }

    @Test
    fun openVaultFile_ResolvesWikiLink_AndTriggersHomeNavigation() = runTest {
        viewModel.openVaultFile("[[My Note]]")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                viewModel.uiState.first { it.navigationTrigger == "home" }
            }
        }
        assertEquals("home", state.navigationTrigger)
        coVerify { fileRepository.resolveLink("My Note") }
    }

    @Test
    fun openVaultFile_OpensAGonePathWhereItsNoteWent() = runTest {
        // 15.0 (MV, R36): a Chat source saved before the note moved.
        coEvery { fileRepository.fileExists("00_Inbox/Plan.md") } returns false
        coEvery { fileRepository.resolveLink("00_Inbox/Plan.md") } returns
            FileEntity(path = "30_Areas/Plan.md", name = "Plan.md", type = "file", downloadUrl = null)

        viewModel.openVaultFile("00_Inbox/Plan.md")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.navigationTrigger == "home" } }
        }
        assertEquals("30_Areas/Plan.md", state.selectedFilePath)
    }

    @Test
    fun openVaultFile_OpensAPathOnDiskAsIs() = runTest {
        coEvery { fileRepository.fileExists("00_Inbox/Plan.md") } returns true

        viewModel.openVaultFile("00_Inbox/Plan.md")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.navigationTrigger == "home" } }
        }
        assertEquals("00_Inbox/Plan.md", state.selectedFilePath)
        coVerify(exactly = 0) { fileRepository.resolveLink(any()) }
    }

    @Test
    fun onWikiLinkClick_OpensTheNoteOfALinkToAHeading() = runTest {
        coEvery { fileRepository.resolveLink("Plan#Goals") } returns null
        coEvery { fileRepository.resolveLink("Plan") } returns
            FileEntity(path = "30_Areas/Plan.md", name = "Plan.md", type = "file", downloadUrl = null)

        viewModel.onWikiLinkClick("Plan#Goals")
        viewModel.onWikiLinkClick("#Goals")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.selectedFilePath == "30_Areas/Plan.md" } }
        }
        assertEquals("30_Areas/Plan.md", state.selectedFilePath)
        // The whole name first, then the note before the heading; "#Goals" alone asks nothing.
        coVerify(exactly = 2) { fileRepository.resolveLink(any()) }
    }

    @Test
    fun onWikiLinkClick_OpensANoteWhoseNameHoldsAHash() = runTest {
        coEvery { fileRepository.resolveLink("2026-12-18 Sprint #12 review") } returns
            FileEntity(path = "21_Work/Réunions/2026-12-18 Sprint #12 review.md", name = "2026-12-18 Sprint #12 review.md", type = "file", downloadUrl = null)

        viewModel.onWikiLinkClick("[[2026-12-18 Sprint #12 review]]")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.selectedFilePath != null } }
        }
        assertEquals("21_Work/Réunions/2026-12-18 Sprint #12 review.md", state.selectedFilePath)
        coVerify(exactly = 0) { fileRepository.resolveLink("2026-12-18 Sprint") }
    }

    @Test
    fun onWikiLinkClick_OpensANoteWhoseNameHoldsAHashAtOneOfItsHeadings() = runTest {
        coEvery { fileRepository.resolveLink("2026-12-18 Sprint #12 review#Goals") } returns null
        coEvery { fileRepository.resolveLink("2026-12-18 Sprint #12 review") } returns
            FileEntity(path = "21_Work/Réunions/2026-12-18 Sprint #12 review.md", name = "2026-12-18 Sprint #12 review.md", type = "file", downloadUrl = null)

        viewModel.onWikiLinkClick("[[2026-12-18 Sprint #12 review#Goals]]")

        val state = withContext(Dispatchers.Default) {
            withTimeout(5_000) { viewModel.uiState.first { it.selectedFilePath != null } }
        }
        assertEquals("21_Work/Réunions/2026-12-18 Sprint #12 review.md", state.selectedFilePath)
        // Before the last `#` first: the text before the first one is never asked.
        coVerify(exactly = 0) { fileRepository.resolveLink("2026-12-18 Sprint") }
    }
}
