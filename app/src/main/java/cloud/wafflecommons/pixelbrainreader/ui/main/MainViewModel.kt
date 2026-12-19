package cloud.wafflecommons.pixelbrainreader.ui.main

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDeviceWrites
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.ai.GeminiRagManager
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileEntity
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.remote.GitCommitDto
import cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoveOutcome
import cloud.wafflecommons.pixelbrainreader.data.repository.MoveRecord
import cloud.wafflecommons.pixelbrainreader.data.repository.NoteMoves
import cloud.wafflecommons.pixelbrainreader.data.repository.TemplateRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultExportRepository
import cloud.wafflecommons.pixelbrainreader.data.utils.VaultFileIndex
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.utils.SoundEffectManager
import cloud.wafflecommons.pixelbrainreader.data.utils.TaskCompletionDetector
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.utils.TemplateEngine
import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import cloud.wafflecommons.pixelbrainreader.data.ai.SavedAnswer
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.ui.components.SaveState
import cloud.wafflecommons.pixelbrainreader.ui.utils.ConfettiType
import cloud.wafflecommons.pixelbrainreader.ui.utils.GlobalEffect
import cloud.wafflecommons.pixelbrainreader.ui.utils.UiEffectManager
import cloud.wafflecommons.pixelbrainreader.ui.utils.UiEvent
import cloud.wafflecommons.pixelbrainreader.widget.manager.WidgetSnapshotManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: FileRepository,
    private val dailyNoteRepository: DailyNoteRepository,
    private val templateRepository: TemplateRepository,
    private val secretManager: SecretManager,
    private val userPrefs: UserPreferencesRepository,
    private val geminiRagManager: GeminiRagManager,
    private val widgetSnapshotManager: WidgetSnapshotManager,
    uiEffectManager: UiEffectManager,
    private val gamificationRepository: GamificationRepository,
    private val syncOrchestrator: SyncOrchestrator,
    private val vaultExportRepository: VaultExportRepository,
    private val pushScheduler: VaultPushScheduler,
    soundEffectManager: SoundEffectManager,
    appClock: AppClock,
    @param:ApplicationScope private val appScope: CoroutineScope,
    vaultDiscoveryRepository: VaultDiscoveryRepository,
    private val modesRepository: ModesRepository,
    private val noteMoves: NoteMoves
) : ViewModel() {

    private val _currentPath = MutableStateFlow("")
    private val _searchQuery = MutableStateFlow("")
    private val _selectedFilePath = MutableStateFlow<String?>(null)
    private val _selectedFileName = MutableStateFlow<String?>(null)
    private val _isEditing = MutableStateFlow(false)
    private val _isLoading = MutableStateFlow(false)
    private val _isRefreshing = MutableStateFlow(false)
    private val _isSyncing = MutableStateFlow(false)
    private val _saveState = MutableStateFlow(SaveState.IDLE)
    private val _userMessage = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)
    private val _isFocusMode = MutableStateFlow(false)
    private val _showDeleteConfirmation = MutableStateFlow(false)

    private val _isIndexing = MutableStateFlow(false)
    private val _analysisResult = MutableStateFlow<String?>(null)
    private val _availableMoveDestinations = MutableStateFlow<List<String>>(emptyList())
    private val _moveDialogCurrentPath = MutableStateFlow("")
    private val _availableTemplates = MutableStateFlow<List<String>>(emptyList())
    private val _showCreateFileDialog = MutableStateFlow(false)
    private val _navigationTrigger = MutableStateFlow<String?>(null)

    /** Bumped to re-read the open file from disk: re-opened, pulled, or changed by a sync cycle. */
    private val _contentRefresh = MutableStateFlow(0L)

    /**
     * The editor's working copy of the open note (null = not being edited). Compose snapshot state,
     * updated synchronously and kept OUT of [uiState]: as part of that combine, every keystroke
     * re-emitted the whole screen state and recomposed the entire main screen.
     */
    var unsavedContent by mutableStateOf<String?>(null)
        private set

    val hasUnsavedChanges: Boolean
        get() = unsavedContent != null

    /** Last content written to disk per note path — skips redundant saves. Main thread only. */
    private val savedContents = mutableMapOf<String, String>()

    /** The real current day (follows midnight), for "is this today's note?" checks. */
    val today: StateFlow<LocalDate> = appClock.today

    /** Where `![[image.png]]` embeds point, resolved in memory from the Room file index. */
    val attachmentIndex: StateFlow<VaultFileIndex> = vaultDiscoveryRepository.observeAttachmentIndex()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultFileIndex.EMPTY)

    /** Note names for the editor's `[[` completion, minus what the current mode hides. */
    val noteNames: StateFlow<List<String>> = vaultDiscoveryRepository.observeNotePaths()
        .combine(modesRepository.visibility) { paths, visibility ->
            paths.filter(visibility::isVisible).map { it.substringAfterLast('/').removeSuffix(".md") }.distinct()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Global Effects (One-shot)
    val globalEffects = uiEffectManager.effects

    init {
        // XP can be granted anywhere (habits, widgets, health bonuses); the domain only reports the
        // level-up, the UI decides to celebrate it.
        gamificationRepository.levelUps
            .onEach { uiEffectManager.tryTriggerEffect(GlobalEffect.Confetti(ConfettiType.LEVEL_UP)) }
            .launchIn(viewModelScope)
    }

    // Global Sync State (observable by UI)
    val globalSyncState = syncOrchestrator.syncState

    // Live label of the repo-sync sub-step (pull/push/index…) for the Repo & File-detail
    // pull-to-refresh indicators. Null when no repo sync is running.
    val repoSyncStatus: StateFlow<String?> = repository.syncStatus

    /** The tabs the current mode hides (E1, 12.21). */
    val hiddenTabs: StateFlow<Set<String>> = modesRepository.visibility
        .map { it.hiddenTabs }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    // Persisted custom order of the regular nav-bar destinations (the "Daily" button is fixed).
    val navBarOrder: StateFlow<List<String>> = userPrefs.navBarOrder
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            UserPreferencesRepository.DEFAULT_NAVBAR_ORDER
        )

    // Event Channel
    private val _uiEvent = MutableSharedFlow<UiEvent>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val uiEvent = _uiEvent.asSharedFlow()

    /**
     * One-shot signal to force-open the Detail pane. Needed for folder-insight: its pseudo-filename
     * ("Folder_Insight.md") doesn't change between runs, so the selectedFileName-diff navigation
     * effect wouldn't re-open the pane when re-analyzing while an insight is already showing.
     */
    private val _openDetailEvent = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val openDetailEvent = _openDetailEvent.asSharedFlow()

    // Reactive File List. The search query is debounced: each change runs a LIKE query over the
    // whole file index, which used to fire on every keystroke.
    private val _filesFlow = combine(
        _currentPath,
        _searchQuery.debounce { query -> if (query.isBlank()) 0L else SEARCH_DEBOUNCE_MS }
    ) { path, query -> path to query }
        .flatMapLatest { (path, query) ->
            if (query.isBlank()) repository.getFiles(path) else repository.searchFiles(query)
        }
        // Work / Personal / Off and screen-share safe: hidden folders never reach the list or search.
        .combine(modesRepository.visibility) { files, visibility ->
            if (visibility == Visibility.ALL) files else files.filter { visibility.isVisible(it.path) }
        }

    // Reactive File Content (a one-shot disk read, re-run on every content refresh).
    private val _selectedFileContent = combine(_selectedFilePath, _contentRefresh) { path, _ -> path }
        .flatMapLatest { path ->
            if (path == null) flowOf(null) else repository.getFileContentFlow(path).flowOn(Dispatchers.IO)
        }

    /** Precomputed, sorted view of the file list. */
    private data class FileView(val dtos: List<GithubFileDto>, val folders: List<String>)

    // Map + sort the file list OFF the main thread and only when the files themselves change.
    private val _fileView = _filesFlow
        .map { files ->
            val dtos = files
                .map { it.toDto() }
                .filter { !it.name.startsWith(".") }
                .sortedWith(compareBy({ it.type != "dir" }, { it.name }))
            val folders = files
                .filter { it.type == "dir" }
                .map { it.path }
                .distinct()
                .sorted()
            FileView(dtos, folders)
        }
        .flowOn(Dispatchers.Default)

    private data class BrowserSlice(
        val path: String,
        val query: String,
        val fileView: FileView,
        val paneWidth: Float,
        val navigationTrigger: String?
    )

    private data class DocumentSlice(
        val selectedPath: String?,
        val selectedName: String?,
        val content: String?,
        val isEditing: Boolean,
        val saveState: SaveState,
        /** A desktop mirror or a worklog ([MirrorNotes.isGenerated]): read-only, no editor. */
        val isGenerated: Boolean,
        val isWorklog: Boolean
    )

    private data class ProgressSlice(
        val isLoading: Boolean,
        val isRefreshing: Boolean,
        val isSyncing: Boolean,
        val isIndexing: Boolean,
        val isFocusMode: Boolean
    )

    private data class MessageSlice(
        val userMessage: String?,
        val error: String?,
        val showDeleteConfirmation: Boolean
    )

    private data class DialogSlice(
        val analysis: String?,
        val moveDestinations: List<String>,
        val moveDialogPath: String,
        val templates: List<String>,
        val showCreateFileDialog: Boolean
    )

    /** List-pane width while the split handle is dragged: applied instantly, persisted once the drag settles. */
    private val _draggedPaneWidth = MutableStateFlow<Float?>(null)

    init {
        // One DataStore write per settled drag instead of one per drag event (each write rewrote
        // the preferences file and re-emitted the whole screen state).
        _draggedPaneWidth
            .debounce(400L)
            .onEach { width -> width?.let { userPrefs.setListPaneWidth(it) } }
            .launchIn(viewModelScope)
    }

    private val listPaneWidth = combine(userPrefs.listPaneWidth, _draggedPaneWidth) { stored, dragged -> dragged ?: stored }

    // --- The Unified Reactive State (typed slices instead of a 26-way untyped Array combine) ---
    val uiState: StateFlow<UiState> = combine(
        combine(_currentPath, _searchQuery, _fileView, listPaneWidth, _navigationTrigger) { path, query, fileView, width, trigger ->
            BrowserSlice(path, query, fileView, width, trigger)
        },
        combine(_selectedFilePath, _selectedFileName, _selectedFileContent, _isEditing, _saveState) { path, name, content, editing, saveState ->
            // A desktop mirror or a worklog is never shown in the editor, even when the pull turned the open note into one.
            val generated = MirrorNotes.isGenerated(path, content)
            DocumentSlice(path, name, content, editing && !generated, saveState, generated, MirrorNotes.isWorklog(path))
        },
        combine(_isLoading, _isRefreshing, _isSyncing, _isIndexing, _isFocusMode) { loading, refreshing, syncing, indexing, focus ->
            ProgressSlice(loading, refreshing, syncing, indexing, focus)
        },
        combine(_userMessage, _error, _showDeleteConfirmation) { message, error, showDelete ->
            MessageSlice(message, error, showDelete)
        },
        combine(_analysisResult, _availableMoveDestinations, _moveDialogCurrentPath, _availableTemplates, _showCreateFileDialog) { analysis, destinations, movePath, templates, showCreate ->
            DialogSlice(analysis, destinations, movePath, templates, showCreate)
        }
    ) { browser, document, progress, messages, dialogs ->
        UiState(
            searchQuery = browser.query,
            currentPath = browser.path,
            files = browser.fileView.dtos,
            selectedFileContent = document.content,
            selectedFileName = document.selectedName,
            selectedFilePath = document.selectedPath,
            isLoading = progress.isLoading,
            isRefreshing = progress.isRefreshing,
            isSyncing = progress.isSyncing,
            isIndexing = progress.isIndexing,
            saveState = document.saveState,
            userMessage = messages.userMessage,
            error = messages.error,
            isFocusMode = progress.isFocusMode,
            isEditing = document.isEditing,
            isGeneratedNote = document.isGenerated,
            isWorklogNote = document.isWorklog,
            listPaneWidth = browser.paneWidth,
            folders = browser.fileView.folders,
            analysisResult = dialogs.analysis,
            availableMoveDestinations = dialogs.moveDestinations,
            moveDialogCurrentPath = dialogs.moveDialogPath,
            showDeleteConfirmation = messages.showDeleteConfirmation,
            availableTemplates = dialogs.templates,
            showCreateFileDialog = dialogs.showCreateFileDialog,
            navigationTrigger = browser.navigationTrigger
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState(isLoading = true))

    private val _autoSaveTrigger = MutableStateFlow<String?>(null)

    // Flag to track if the current import session came from an external Intent

    // The file targeted by a swipe-delete. Null means "delete the currently open file"
    // (the detail-pane top-bar delete action). Kept out of uiState — the UI never reads it.
    private var pendingDeleteFile: GithubFileDto? = null

    // Cache for valid move destinations during a move operation
    private var cachedValidMoveDestinations: List<String> = emptyList()

    init {
        // Keep the global sound-effects flag in sync with the user's preference.
        userPrefs.soundEffectsEnabled
            .onEach { soundEffectManager.enabled = it }
            .launchIn(viewModelScope)

        // A note that the new mode hides (switching to Personal, sharing the screen) closes.
        modesRepository.visibility
            .onEach { visibility ->
                val open = _selectedFilePath.value
                if (open != null && !visibility.isVisible(open)) closeFile()
            }
            .launchIn(viewModelScope)

        viewModelScope.launch(Dispatchers.IO) {
            widgetSnapshotManager.updateSnapshot()
        }

        _autoSaveTrigger
            .debounce(AUTOSAVE_DEBOUNCE_MS)
            .onEach { content -> if (content != null && hasUnsavedChanges) saveFile() }
            .launchIn(viewModelScope)

        // A completed sync cycle (pull-to-refresh on any screen) may have pulled a newer version
        // of the open note.
        syncOrchestrator.syncState
            .onEach { state -> if (state is SyncState.Success) onVaultContentChanged() }
            .launchIn(viewModelScope)
    }

    fun updateListPaneWidth(width: Float) {
        _draggedPaneWidth.value = width
    }

    fun loadFolder(path: String) {
        _currentPath.value = path
        _error.value = null
    }

    /** Pull-to-refresh on the file list. */
    fun refreshCurrentFolder() = syncWithRemote()

    /**
     * Pull-to-refresh on the open note. It used to do nothing at all: it only acted on a download
     * URL, which vault files no longer have.
     */
    fun refreshCurrentFile() = syncWithRemote()

    /** Commit → pull → push, then refresh everything derived from the vault (Room, open note, widgets). */
    private fun syncWithRemote() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            _isSyncing.value = true
            try {
                // Save what the editor holds first, so the pull can never clobber unsaved typing.
                flushEditor()
                val (owner, repo) = withContext(Dispatchers.IO) { secretManager.getRepoInfo() }
                if (owner == null || repo == null) return@launch

                val result = repository.syncRepository(owner, repo)
                syncOrchestrator.afterReadOnlyPull() // a read-only device: tripwire + today's board
                if (result.isSuccess) {
                    _error.value = null
                    // The pull may have brought new mood/habit/chore JSON: rebuild Room from it.
                    syncOrchestrator.reconcileVaultIntoRoom()
                    onVaultContentChanged()
                    widgetSnapshotManager.updateSnapshot()
                } else {
                    val errorMsg = result.exceptionOrNull()?.localizedMessage ?: "Unknown error"
                    _error.value = "Sync Failed: $errorMsg"
                    _uiEvent.emit(UiEvent.ShowToast("Sync Failed ❌: $errorMsg"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiEvent.emit(UiEvent.ShowToast("Sync Error ⚠️: ${e.localizedMessage}"))
            } finally {
                _isRefreshing.value = false
                _isSyncing.value = false
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun loadFile(file: GithubFileDto) {
        saveEditorInBackground()
        _selectedFileName.value = file.name
        _selectedFilePath.value = file.path
        _isEditing.value = false
        unsavedContent = null
        _error.value = null
        // (Re)read it from disk — also when re-opening the file that is already selected.
        _contentRefresh.update { it + 1 }
    }

    /**
     * Open a vault file by relative path from a non-browser surface (e.g. an AI
     * source-citation chip). Content flows reactively from the selected path;
     * the "home" navigation trigger routes back to the file browser, whose
     * selectedFileName effect opens the detail pane. A path that is gone opens where its note
     * went (15.0's MV, R36: a Chat source saved before a move), through [FileRepository.resolveLink].
     */
    fun openVaultFile(path: String) {
        if (path.startsWith("[[") || (!path.contains("/") && !path.endsWith(".md", ignoreCase = true))) {
            onWikiLinkClick(path)
            _navigationTrigger.value = "home"
            return
        }
        viewModelScope.launch {
            loadFile(fileAt(path))
            _navigationTrigger.value = "home"
        }
    }

    /**
     * Open a vault note from the notes tab itself (the brain map, 15.0's BM): as [openVaultFile], a
     * gone path opening where its note went, then the detail pane, without the round trip through
     * the tab's navigation.
     */
    fun openNoteInPlace(path: String) {
        viewModelScope.launch {
            loadFile(fileAt(path))
            _openDetailEvent.tryEmit(Unit)
        }
    }

    /** The note at [path], read from the disk first (a note just written may not be indexed yet), else where git says it went. */
    private suspend fun fileAt(path: String): GithubFileDto {
        val target = if (repository.fileExists(path)) {
            path
        } else {
            repository.resolveLink(path)?.takeIf { it.type == "file" }?.path ?: path
        }
        return GithubFileDto(
            name = target.substringAfterLast('/'),
            path = target,
            type = "file",
            downloadUrl = null,
            sha = null,
            lastModified = System.currentTimeMillis()
        )
    }

    fun closeFile() {
        saveEditorInBackground()
        _selectedFileName.value = null
        _selectedFilePath.value = null
        _isEditing.value = false
        unsavedContent = null
    }

    fun toggleEditMode() {
        val next = !_isEditing.value
        if (next) {
            // A read-only device edits nothing; a second device its own notes (15.0's SD6).
            if (VaultWriteGate.refusesNote(_selectedFilePath.value)) return
            if (openNoteIsGenerated()) {
                _userMessage.value = readOnlyMessageFor(_selectedFilePath.value)
                return
            }
            if (unsavedContent == null) {
                val current = uiState.value.selectedFileContent
                unsavedContent = current ?: ""
                // What the editor starts from is what's on disk.
                val path = _selectedFilePath.value
                if (path != null && current != null) savedContents[path] = current
            }
        } else {
            // Leaving the editor saves right away instead of waiting for the typing debounce.
            saveFile()
        }
        _isEditing.value = next
    }

    /** A desktop script rewrites the open note (a mirror, a worklog): an edit made here would be overwritten. */
    private fun openNoteIsGenerated(): Boolean =
        MirrorNotes.isGenerated(_selectedFilePath.value, unsavedContent ?: uiState.value.selectedFileContent)

    private fun readOnlyMessageFor(path: String?): String = if (MirrorNotes.isWorklog(path)) WORKLOG_READ_ONLY else MIRROR_READ_ONLY

    fun onContentChanged(newContent: String) {
        if (VaultWriteGate.refusesNote(_selectedFilePath.value)) return // a read-only device edits nothing
        val oldContent = unsavedContent ?: uiState.value.selectedFileContent ?: ""
        TaskCompletionDetector.newlyCompletedTasks(oldContent, newContent).forEach { task ->
            // Task was just checked off! Process XP.
            viewModelScope.launch {
                gamificationRepository.processTaskCompletion(task)
                _uiEvent.emit(UiEvent.ShowToast("Quest Completed! ✨"))
            }
        }

        unsavedContent = newContent
        _saveState.value = SaveState.UNSAVED
        _autoSaveTrigger.value = newContent
    }

    /**
     * Saves the open note: a local write plus a batched background push. Autosave runs this on
     * every typing pause; it used to run a full network commit → pull → push each time (holding the
     * git lock) and toast "Saved & Synced".
     */
    fun saveFile() {
        val path = _selectedFilePath.value ?: return
        // Nothing to save where this device never edits: a read-only device, a note the phone keeps.
        if (!VaultWriteGate.allowsNote(path)) return
        val content = unsavedContent ?: return
        if (savedContents[path] == content) return

        viewModelScope.launch {
            _saveState.value = SaveState.SAVING
            try {
                writeNote(path, content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _saveState.value = SaveState.ERROR
                _uiEvent.emit(UiEvent.ShowToast("Save failed ❌: ${e.message}"))
                return@launch
            }
            if (unsavedContent != content) {
                // The user kept typing while this version was being written.
                _saveState.value = SaveState.UNSAVED
                return@launch
            }
            _saveState.value = SaveState.SAVED
            delay(SAVED_BADGE_MS)
            if (_saveState.value == SaveState.SAVED) _saveState.value = SaveState.IDLE
        }
    }

    fun forceSaveImmediate() {
        if (hasUnsavedChanges) {
            saveFile()
        }
    }

    /** The note's text right before the last Time Machine restore, so the restore can be undone. */
    private data class RestoreBackup(val path: String, val content: String)
    private var restoreBackup: RestoreBackup? = null

    private val _restoreUndo = MutableStateFlow<String?>(null)
    /** Non-null while the last restore can be undone: the snackbar message offering "Undo". */
    val restoreUndo: StateFlow<String?> = _restoreUndo.asStateFlow()

    /**
     * Replaces the open note with a version from its git history. Unlike [onContentChanged] this is
     * not a user edit: tasks that were already checked in the old version must not grant XP again.
     */
    fun restoreRevision(historicalContent: String) {
        val path = _selectedFilePath.value ?: return
        if (VaultWriteGate.refusesNote(path)) return // a read-only device restores nothing
        val current = unsavedContent ?: uiState.value.selectedFileContent ?: return
        if (current == historicalContent) return
        if (MirrorNotes.isGenerated(path, current)) {
            _userMessage.value = readOnlyMessageFor(path)
            return
        }
        restoreBackup = RestoreBackup(path, current)
        replaceEditorContent(historicalContent)
        saveFile()
        _restoreUndo.value = "Version restored"
    }

    /** Puts back the text the last [restoreRevision] replaced. */
    fun undoRestore() {
        val backup = restoreBackup ?: return
        restoreBackup = null
        _restoreUndo.value = null
        if (_selectedFilePath.value == backup.path) {
            replaceEditorContent(backup.content)
            saveFile()
        } else {
            viewModelScope.launch {
                try {
                    writeNote(backup.path, backup.content)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiEvent.emit(UiEvent.ShowToast("Undo failed: ${e.message}"))
                }
            }
        }
    }

    /** The undo snackbar went away without being used. */
    fun restoreUndoShown() {
        _restoreUndo.value = null
        restoreBackup = null
    }

    private fun replaceEditorContent(newContent: String) {
        unsavedContent = newContent
        _saveState.value = SaveState.UNSAVED
        _autoSaveTrigger.value = newContent
    }

    suspend fun getFileCommitHistory(path: String = _selectedFilePath.value ?: ""): List<GitCommitDto> {
        // Encrypted notes are ciphertext in git: their history can't be shown or restored here.
        if (path.isEmpty() || path.endsWith(".enc")) return emptyList()
        return repository.getFileCommitHistory(path)
    }

    suspend fun getFileContentAtCommit(path: String = _selectedFilePath.value ?: "", commitId: String): String? {
        if (path.isEmpty() || path.endsWith(".enc")) return null
        return repository.getFileContentAtCommit(path, commitId)
    }

    /**
     * Local write + batched background push; a no-op when [content] is already on disk. The permit lets a
     * second device write its notes (15.0's SD6); its lowest writer still checks where.
     */
    private suspend fun writeNote(path: String, content: String) {
        if (savedContents[path] == content) return
        SecondDeviceWrites.permitted { repository.saveFileLocally(path, content) }
        savedContents[path] = content
        pushScheduler.requestPush()
    }

    /** Writes the editor copy of the open note to disk if it holds anything unsaved. */
    private suspend fun flushEditor() {
        val path = _selectedFilePath.value ?: return
        val content = unsavedContent ?: return
        writeNote(path, content)
    }

    /** Saves the CURRENT note's pending edits before it is replaced or closed. */
    private fun saveEditorInBackground() {
        val path = _selectedFilePath.value ?: return
        val content = unsavedContent ?: return
        if (savedContents[path] == content) return
        viewModelScope.launch {
            try {
                writeNote(path, content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiEvent.emit(UiEvent.ShowToast("Save failed ❌: ${e.message}"))
            }
        }
    }

    /** The vault changed on disk (pull, sync cycle): show the refreshed version of the open note. */
    private fun onVaultContentChanged() {
        val path = _selectedFilePath.value
        val editorCopy = unsavedContent
        // Only an editor copy holding nothing unsaved follows the disk; unsaved typing is kept.
        if (path != null && editorCopy != null && savedContents[path] == editorCopy) {
            if (!_isEditing.value) {
                unsavedContent = null
            } else {
                // Still editing: adopt the file as the pull left it — otherwise the next keystroke
                // saves the pre-pull copy over whatever the pull brought in.
                viewModelScope.launch {
                    val onDisk = try {
                        repository.readFile(path)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    } ?: return@launch
                    if (_selectedFilePath.value == path && unsavedContent === editorCopy) {
                        savedContents[path] = onDisk
                        unsavedContent = onDisk
                    }
                }
            }
        }
        _contentRefresh.update { it + 1 }
    }

    /**
     * viewModelScope is already cancelled here, and with it any typing autosave or pause flush still
     * in flight: finishing the activity right after typing lost the last edits. They are written from
     * the application scope instead.
     */
    override fun onCleared() {
        val path = _selectedFilePath.value ?: return
        val content = unsavedContent ?: return
        if (savedContents[path] == content) return
        if (!VaultWriteGate.allowsNote(path)) return
        appScope.launch {
            try {
                SecondDeviceWrites.permitted { repository.saveFileLocally(path, content) }
                pushScheduler.requestPush()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MainViewModel", "Final save of the open note failed", e)
            }
        }
    }

    fun navigateBack(): Boolean {
        val path = _currentPath.value
        if (path.isNotEmpty()) {
            _currentPath.value = if (path.contains("/")) path.substringBeforeLast("/") else ""
            _error.value = null
            return true
        }
        return false
    }

    fun toggleFocusMode() {
        _isFocusMode.value = !_isFocusMode.value
    }

    private fun FileEntity.toDto() = GithubFileDto(
        name = name,
        path = path,
        type = type,
        downloadUrl = downloadUrl,
        sha = sha,
        lastModified = localModifiedTimestamp ?: lastSyncedAt
    )

    fun userMessageShown() {
        _userMessage.value = null
    }

    fun consumeNavigationTrigger() {
        _navigationTrigger.value = null
    }

    /**
     * Programmatically navigate to a top-level [route], driven from a widget tap / launcher
     * shortcut. The route is validated at the intent boundary ([cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav.screenToRoute]);
     * the existing `navigationTrigger` LaunchedEffect in MainScreen performs the actual navigation.
     */
    fun requestNavigation(route: String) {
        _navigationTrigger.value = route
    }

    fun requestDeleteFile(file: GithubFileDto? = null) {
        if (VaultWriteGate.refusesNote(file?.path ?: _selectedFilePath.value)) return
        // A swipe-delete passes the row's file so we can delete it WITHOUT opening it first
        // (opening caused the doc to flash into the detail pane before the confirm dialog).
        pendingDeleteFile = file
        _showDeleteConfirmation.value = true
    }

    fun dismissDeleteConfirmation() {
        _showDeleteConfirmation.value = false
        pendingDeleteFile = null
    }

    fun confirmDeleteFile() {
        _showDeleteConfirmation.value = false
        val target = pendingDeleteFile
        pendingDeleteFile = null

        // Prefer the explicit swipe target; otherwise fall back to the open file.
        val path = target?.path
            ?: _selectedFilePath.value
            ?: _selectedFileName.value?.let { name -> uiState.value.files.find { it.name == name }?.path }
            ?: return
        val selected = _selectedFilePath.value
        val deletesOpenFile = selected != null && (selected == path || selected.startsWith("$path/"))

        viewModelScope.launch {
            _isSyncing.value = true
            _userMessage.value = "Deleting file..."

            val result = SecondDeviceWrites.permitted { repository.deleteFile(path) }
            _isSyncing.value = false

            if (result.isSuccess) {
                savedContents.keys.removeAll { it == path || it.startsWith("$path/") }
                // Only close the detail pane if the deleted item held the open file. Never touch
                // _currentPath — the user stays in the current folder's list. The editor copy is
                // dropped first so closing can't write the deleted note back.
                if (deletesOpenFile) {
                    unsavedContent = null
                    closeFile()
                }
                pushScheduler.requestPush()
                _userMessage.value = "File Deleted"
            } else {
                val msg = result.exceptionOrNull()?.message ?: "Unknown"
                _error.value = "Delete Failed: $msg"
                _uiEvent.emit(UiEvent.ShowToast("Delete Failed ❌: $msg"))
            }
        }
    }

    fun renameFile(newName: String, targetFile: GithubFileDto? = null) {
        val path = targetFile?.path ?: _selectedFilePath.value ?: return
        if (VaultWriteGate.refusesNote(path)) return
        // A rename stays in its folder: a slash or a dot name would move it somewhere else (Move does that).
        if (newName.isBlank() || newName == "." || newName == ".." || newName.contains('/') || newName.contains('\\')) {
            _error.value = "Rename failed: a name can't be empty, hold a slash, or be \".\" or \"..\""
            return
        }
        val isDirectory = uiState.value.files.find { it.path == path }?.type == "dir"
        val parentPath = if (path.contains("/")) path.substringBeforeLast("/") else ""
        // A note keeps its .md; any other file is named in full (a picture renamed got ".png.md").
        val finalNewName = if (isDirectory || !path.endsWith(".md") || newName.endsWith(".md")) newName else "$newName.md"
        val finalNewPath = if (parentPath.isNotEmpty()) "$parentPath/$finalNewName" else finalNewName
        if (finalNewPath == path) return

        relocate(
            oldPath = path,
            newPath = finalNewPath,
            progressMessage = "Renaming ${if (isDirectory) "folder" else "file"}...",
            successMessage = "Renamed",
            failurePrefix = "Rename failed"
        )
    }

    fun moveFile(file: GithubFileDto, targetFolder: String) {
        if (VaultWriteGate.refusesNote(file.path)) return
        val newPath = if (targetFolder.isEmpty()) file.name else "$targetFolder/${file.name}"
        if (file.path == newPath) {
            _userMessage.value = "Item is already in this folder"
            return
        }

        relocate(
            oldPath = file.path,
            newPath = newPath,
            progressMessage = "Moving to ${if (targetFolder.isEmpty()) "Root" else targetFolder}...",
            successMessage = "Moved",
            failurePrefix = "Move failed"
        )
    }

    /** The last move, while its snackbar can still undo it (15.0's MV, the owner's R30). */
    private var lastMove: MoveRecord? = null
    private var moveOffers = 0L

    private val _moveUndo = MutableStateFlow<MoveUndoOffer?>(null)
    /** Non-null while the last move can be undone: the snackbar's offer of "Undo" ([MoveUndoWindow]). */
    val moveUndo: StateFlow<MoveUndoOffer?> = _moveUndo.asStateFlow()

    /**
     * A rename or a move through [NoteMoves]: the links to it are rewritten and one commit records it all;
     * the push is batched. The open note follows its new path, and the disk when a link in it changed.
     */
    private fun relocate(oldPath: String, newPath: String, progressMessage: String, successMessage: String, failurePrefix: String) {
        viewModelScope.launch {
            _isSyncing.value = true
            _userMessage.value = progressMessage
            val outcome = try {
                // Pending edits of the open note are saved first, so they move with it.
                flushEditor()
                noteMoves.relocate(oldPath, newPath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MoveOutcome.Refused(e.message ?: "unknown error")
            } finally {
                _isSyncing.value = false
            }
            when (outcome) {
                is MoveOutcome.Done -> moved(outcome.record, MoveLines.done(successMessage, outcome.record.linkedNotes))
                is MoveOutcome.Held -> moved(outcome.record, MoveLines.held(successMessage))
                is MoveOutcome.Refused -> _error.value = "$failurePrefix: ${outcome.reason}"
                MoveOutcome.ReadOnly -> Unit // the gate already said so
            }
        }
    }

    private fun moved(record: MoveRecord, message: String) {
        followRelocation(record.from, record.to)
        onVaultContentChanged()
        lastMove = record
        _moveUndo.value = MoveUndoOffer(++moveOffers, message, SystemClock.elapsedRealtime())
    }

    /**
     * Moves the last move back, and the links it rewrote, when [offerId] is still the last move's offer and
     * its window is open; an older snackbar's answer, or one long after, does nothing.
     */
    fun undoMove(offerId: Long) {
        val offer = _moveUndo.value?.takeIf { it.id == offerId } ?: return
        val record = lastMove
        lastMove = null
        _moveUndo.value = null
        if (record == null || !MoveUndoWindow.canAct(offer, SystemClock.elapsedRealtime())) return
        viewModelScope.launch {
            _isSyncing.value = true
            val outcome = try {
                flushEditor()
                noteMoves.undo(record)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MoveOutcome.Refused(e.message ?: "unknown error")
            } finally {
                _isSyncing.value = false
            }
            when (outcome) {
                is MoveOutcome.Done, is MoveOutcome.Held -> {
                    followRelocation(record.to, record.from)
                    onVaultContentChanged()
                    _userMessage.value = if (outcome is MoveOutcome.Held) MoveLines.held("Moved back") else "Moved back"
                }
                is MoveOutcome.Refused -> _error.value = "Undo failed: ${outcome.reason}"
                MoveOutcome.ReadOnly -> Unit
            }
        }
    }

    /** The snackbar of offer [offerId] went away without being used; a newer move's offer stays. */
    fun moveUndoShown(offerId: Long) {
        if (_moveUndo.value?.id != offerId) return
        _moveUndo.value = null
        lastMove = null
    }

    /**
     * Keeps the open note (and its save bookkeeping) on its new path. Only the name used to be
     * updated, so the next save silently recreated the note at its OLD path.
     */
    private fun followRelocation(oldPath: String, newPath: String) {
        val selected = _selectedFilePath.value ?: return
        val relocated = when {
            selected == oldPath -> newPath
            selected.startsWith("$oldPath/") -> newPath + selected.removePrefix(oldPath)
            else -> return
        }
        savedContents.remove(selected)?.let { savedContents[relocated] = it }
        _selectedFilePath.value = relocated
        _selectedFileName.value = relocated.substringAfterLast('/')
    }

    /**
     * Smart Move Preparation.
     * Fetches folders and filters unavailable destinations.
     */
    fun prepareMove(targetFile: GithubFileDto) {
        if (VaultWriteGate.refusesNote(targetFile.path)) return
        viewModelScope.launch {
            val allFolders = repository.getAllFolders()

            // Filter global list once
            cachedValidMoveDestinations = allFolders.filter { folderPath ->
                // Rule 1: Exclude hidden folders (start with .)
                if (folderPath.split("/").any { it.startsWith(".") }) return@filter false

                // Rule 2: Cannot move folder into itself or its descendants
                if (targetFile.type == "dir") {
                    if (folderPath == targetFile.path) return@filter false
                    if (folderPath.startsWith("${targetFile.path}/")) return@filter false
                }

                true
            }.sorted()

            // Initialize the dialog at the root.
            updateMoveDialogContent("")
        }
    }

    fun navigateToMoveFolder(path: String) {
        updateMoveDialogContent(path)
    }

    fun navigateUp() {
        val current = _currentPath.value
        if (current.isNotEmpty()) {
            val parent = if (current.contains("/")) current.substringBeforeLast("/") else ""
            loadFolder(parent)
        }
    }

    fun navigateUpMoveFolder() {
        val current = _moveDialogCurrentPath.value
        if (current.isNotEmpty()) {
            val parent = if (current.contains("/")) current.substringBeforeLast("/") else ""
            updateMoveDialogContent(parent)
        }
    }

    private fun updateMoveDialogContent(currentPath: String) {
        val displayedFolders = cachedValidMoveDestinations.filter { folderPath ->
            if (currentPath.isEmpty()) !folderPath.contains("/")
            else folderPath.startsWith("$currentPath/") && !folderPath.substringAfter("$currentPath/").contains("/")
        }
        _moveDialogCurrentPath.value = currentPath
        _availableMoveDestinations.value = displayedFolders
    }

    fun openCreateFileDialog() {
        if (VaultWriteGate.refusesNote(null)) return
        viewModelScope.launch {
            _availableTemplates.value = templateRepository.getAvailableTemplates()
            _showCreateFileDialog.value = true
        }
    }

    fun dismissCreateFileDialog() {
        _showCreateFileDialog.value = false
    }

    /** The form fields of [templateName] (its `{{variables}}` but date, time and title). */
    suspend fun templateVariables(templateName: String): List<String> {
        val content = repository.getFileContentFlow("${TemplateRepository.TEMPLATE_FOLDER}/$templateName").firstOrNull() ?: return emptyList()
        return TemplateEngine.variables(content)
    }

    fun createNewFile(filename: String? = null, templateName: String? = null, values: Map<String, String> = emptyMap()) {
        val parentPath = _currentPath.value
        val finalName = if (filename.isNullOrBlank()) "Untitled_${System.currentTimeMillis()}.md" else (if (filename.endsWith(".md")) filename else "$filename.md")
        val fullPath = if (parentPath.isNotEmpty()) "$parentPath/$finalName" else finalName
        if (VaultWriteGate.refusesNote(fullPath)) return

        viewModelScope.launch {
            val title = finalName.substringBeforeLast(".")
            var content = if (VaultSchema.isDailyNote(fullPath)) {
                ""
            } else {
                // A blank note still carries the vault's standard frontmatter and its one H1 (R1, R3).
                VaultSchema.frontmatter(title = title, path = fullPath, date = LocalDate.now()) + "\n# $title\n"
            }
            if (!templateName.isNullOrBlank()) {
                val templatePath = "${TemplateRepository.TEMPLATE_FOLDER}/$templateName"
                val templateContent = repository.getFileContentFlow(templatePath).firstOrNull() ?: ""
                content = TemplateEngine.apply(templateContent, title, values)
            }

            SecondDeviceWrites.permitted { repository.saveFileLocally(fullPath, content) }
            savedContents[fullPath] = content
            pushScheduler.requestPush()
            _showCreateFileDialog.value = false

            val newDto = GithubFileDto(
                name = finalName,
                path = fullPath,
                type = "file",
                downloadUrl = null,
                lastModified = System.currentTimeMillis()
            )
            loadFile(newDto)
            _isEditing.value = true
            unsavedContent = content
        }
    }

    /**
     * Folder Insight / RAG Pivot
     * Analyzes current folder contents and generates an index.
     */
    fun analyzeCurrentFolder() {
        if (VaultWriteGate.readOnly) return // no AI on a read-only device
        // The current listing is already the DIRECT children (no subdirectories), filtered
        // to files — exactly the "direct folder only" scope requested. No hard 10-file cap
        // here; GeminiRagManager bounds the work internally and summarizes file-by-file.
        val files = uiState.value.files.filter { it.type == "file" }
        if (files.isEmpty()) {
            _userMessage.value = "No files to analyze here."
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _userMessage.value = "Analyzing folder…"
            val fileContexts = files.mapNotNull { file ->
                val content = repository.getFileContentFlow(file.path).firstOrNull()
                if (content != null) Pair(file.name, content) else null
            }

            geminiRagManager.analyzeFolder(fileContexts) { done, total ->
                _userMessage.value = "Analyzing folder… ($done/$total)"
            }.fold(
                onSuccess = { rawSummary ->
                    val summary = rawSummary
                        .replace(Regex("^```markdown\\s*", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("^```\\s*", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("\\s*```$"), "").trim()
                    _isLoading.value = false
                    _userMessage.value = "Folder summary ready ✨"
                    // Folder insight is a READ-ONLY, ephemeral pseudo-document. Save the note that
                    // was open, then detach from any real file path — otherwise saveFile()/autosave
                    // would write this summary into that note, silently corrupting it. With
                    // path == null, saveFile() early-returns on its `_selectedFilePath` guard.
                    saveEditorInBackground()
                    _selectedFilePath.value = null
                    _selectedFileName.value = "Folder_Insight.md"
                    unsavedContent = summary
                    _isEditing.value = false
                    _saveState.value = SaveState.IDLE
                    // Force-open the Detail pane even if the pseudo-filename didn't change, so a
                    // re-run while an insight is already open still surfaces the fresh result.
                    _openDetailEvent.tryEmit(Unit)
                },
                onFailure = { e ->
                    // Surface the real failure — NEVER write the error text into a note body.
                    _isLoading.value = false
                    val reason = e.localizedMessage ?: e.message ?: "AI model unavailable"
                    _userMessage.value = "Analysis failed: $reason"
                }
            )
        }
    }

    /** Export the whole vault as a ZIP to a user-picked SAF destination (outside the app). */
    fun exportVault(outputUri: android.net.Uri) {
        viewModelScope.launch {
            _userMessage.value = "Exporting vault…"
            vaultExportRepository.exportVaultZip(outputUri) { done, total ->
                _userMessage.value = "Exporting vault… ($done/$total)"
            }.fold(
                onSuccess = { count -> _userMessage.value = "$count files exported ✅" },
                onFailure = { e ->
                    val reason = e.localizedMessage ?: e.message ?: "unknown error"
                    _userMessage.value = "Export failed: $reason"
                }
            )
        }
    }

    fun appendContent(text: String) {
        if (VaultWriteGate.refusesNote(_selectedFilePath.value)) return
        val currentContent = unsavedContent ?: uiState.value.selectedFileContent ?: ""

        val newContent = if (currentContent.isBlank()) text else "$currentContent\n\n$text"
        onContentChanged(newContent)
        _isEditing.value = true
    }

    fun onWikiLinkClick(linkText: String) {
        val whole = linkText.replace(WIKI_LINK_BRACKETS, "").split("|")[0].trim().removeSuffix("/")
        // `[[Note#Heading]]` and `[[Note#^block]]` open the note: what follows `#` is a place in it.
        // A name holding `#` itself ("Sprint #12 review") is tried whole, then before each `#` from the last.
        val beforeHeading = whole.substringBefore('#').trim().removeSuffix("/")
        // `[[#Heading]]` names a place in the note already open.
        if (beforeHeading.isEmpty()) return

        viewModelScope.launch {
            val targets = linkTargets(whole)
            for (target in targets) {
                if (openLinkTarget(target)) return@launch
            }
            _userMessage.value = "Target '${targets.getOrElse(1) { whole }}' not found"
        }
    }

    /** What a link's text may name: all of it, then what comes before each `#`, the last one first. */
    private fun linkTargets(whole: String): List<String> = buildList {
        add(whole)
        var cut = whole.lastIndexOf('#')
        while (cut > 0) {
            add(whole.substring(0, cut).trim().removeSuffix("/"))
            cut = whole.lastIndexOf('#', cut - 1)
        }
    }.filter { it.isNotEmpty() }.distinct()

    /** Opens the folder or the file [target] names; false when nothing answers to it. */
    private suspend fun openLinkTarget(target: String): Boolean {
        val matchingFolder = repository.getAllFolders().find { it.equals(target, ignoreCase = true) || it.endsWith("/$target", ignoreCase = true) }
        if (matchingFolder != null) {
            loadFolder(matchingFolder)
            _userMessage.value = "📂 Opened ${matchingFolder.substringAfterLast("/")}"
            return true
        }
        val entity = repository.resolveLink(target) ?: return false
        if (entity.type == "dir") {
            loadFolder(entity.path)
            _userMessage.value = "📂 Opened ${entity.name}"
        } else {
            loadFile(entity.toDto())
        }
        return true
    }

    /** A chat answer as an inbox note, with the notes the model saw as a `## Sources` section (E13). */
    fun saveChatToInbox(content: String, sources: List<String> = emptyList()) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch {
            val folderName = "00_Inbox"
            repository.createLocalFolder(folderName)
            // ROOT: the timestamp is part of a file name and must stay ASCII.
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
            val path = "$folderName/AI_Note_$timestamp.md"
            val title = "AI note " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())
            val note = VaultSchema.frontmatter(title = title, path = path, date = LocalDate.now(), tags = listOf("inbox", "ai")) +
                "\n# $title\n\n" + content.trim() + "\n" + SavedAnswer.sourcesSection(sources)
            repository.saveFileLocally(path, note)
            pushScheduler.requestPush()
            _userMessage.value = "Saved to $folderName"
        }
    }

    fun onTodayClicked(pathOverride: String? = null, startEditing: Boolean = false) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val notePath = pathOverride ?: dailyNoteRepository.getOrCreateTodayNote()
                val noteName = notePath.substringAfterLast("/")
                val dto = GithubFileDto(name = noteName, path = notePath, type = "file", downloadUrl = null, sha = null, lastModified = System.currentTimeMillis())
                loadFile(dto)
                _isLoading.value = false
                _isEditing.value = startEditing && !VaultWriteGate.readOnly
                _navigationTrigger.value = "home"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isLoading.value = false
                _error.value = "Failed to open Daily Note: ${e.message}"
            }
        }
    }

    private companion object {
        const val AUTOSAVE_DEBOUNCE_MS = 1_500L
        const val SAVED_BADGE_MS = 2_500L
        const val SEARCH_DEBOUNCE_MS = 250L
        const val MIRROR_READ_ONLY = "Generated note: edit the source on the desktop"
        const val WORKLOG_READ_ONLY = "Worklog: written by the desktop, rewritten on its next run"
        val WIKI_LINK_BRACKETS = Regex("[\\[\\]]")
    }
}

data class UiState(
    val searchQuery: String = "",
    val currentPath: String = "",
    val files: List<GithubFileDto> = emptyList(),
    val selectedFileContent: String? = null,
    val selectedFileName: String? = null,
    val selectedFilePath: String? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isSyncing: Boolean = false,
    val isIndexing: Boolean = false,
    val saveState: SaveState = SaveState.IDLE,
    val userMessage: String? = null,
    val error: String? = null,
    val isFocusMode: Boolean = false,
    val isEditing: Boolean = false,
    /** The open note is a desktop mirror or a worklog ([MirrorNotes.isGenerated]): read-only, no editor. */
    val isGeneratedNote: Boolean = false,
    /** The open note is a desktop worklog: the read-only banner says so. */
    val isWorklogNote: Boolean = false,
    val folders: List<String> = emptyList(),
    val showDeleteConfirmation: Boolean = false,
    val listPaneWidth: Float = 300f,
    val availableMoveDestinations: List<String> = emptyList(),
    val moveDialogCurrentPath: String = "",
    val availableTemplates: List<String> = emptyList(),
    val showCreateFileDialog: Boolean = false,
    val navigationTrigger: String? = null,
    val analysisResult: String? = null
)
