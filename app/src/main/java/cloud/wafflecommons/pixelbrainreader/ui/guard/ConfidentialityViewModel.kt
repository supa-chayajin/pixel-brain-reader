package cloud.wafflecommons.pixelbrainreader.ui.guard

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.AllowEntry
import cloud.wafflecommons.pixelbrainreader.data.guard.ConfidentialityGuard
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardCodePhoto
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardFinding
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardListCode
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardListQr
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardSettings
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHold
import cloud.wafflecommons.pixelbrainreader.data.guard.TextFold
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.PrivateNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.ui.utils.launchToTheEnd
import cloud.wafflecommons.pixelbrainreader.ui.utils.pageOpen
import com.google.zxing.common.BitMatrix
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Arrays
import javax.inject.Inject

/** The phone's list shown as a code (15.0's SD4): its modules, or the list being too long for one code. */
sealed interface GuardCodeShown {
    data class Ready(val matrix: BitMatrix, val names: Int) : GuardCodeShown
    data object TooLong : GuardCodeShown
}

@HiltViewModel
class ConfidentialityViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val guard: ConfidentialityGuard,
    private val jGitProvider: JGitProvider,
    private val gitSyncCoordinator: GitSyncCoordinator,
    private val pushScheduler: VaultPushScheduler,
    private val privateNoteRepository: PrivateNoteRepository,
    private val fileRepository: FileRepository
) : ViewModel() {

    val settings: StateFlow<GuardSettings> = guard.settings
    val held: StateFlow<List<GuardFinding>> = guard.held
    val lastCheckMillis: StateFlow<Long?> = guard.lastCheckMillis

    /** A second device's own hold (15.0's SD8): the page's first card says it. */
    val secondDeviceHold: StateFlow<SecondDeviceHold?> = guard.secondDeviceHold

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _settingsWereReset = MutableStateFlow(false)
    val settingsWereReset: StateFlow<Boolean> = _settingsWereReset.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** A hold was seen since the last clean check: when it clears, the changes must be pushed. */
    private var hadHold = false

    private val _phoneListAt = MutableStateFlow<Long?>(null)

    /** When a second device last read its phone's list (15.0's SD4); null before the first read and on the phone. */
    val phoneListAt: StateFlow<Long?> = _phoneListAt.asStateFlow()

    private val _code = MutableStateFlow<GuardCodeShown?>(null)

    /** The phone's list shown as a code, null while it isn't (15.0's SD4). */
    val code: StateFlow<GuardCodeShown?> = _code.asStateFlow()

    init {
        viewModelScope.launch {
            guard.held.collect { if (it.isNotEmpty()) hadHold = true }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { guard.current() }
            _settingsWereReset.value = guard.settingsWereReset
            if (VaultWriteGate.secondDevice) {
                _phoneListAt.value = withContext(Dispatchers.IO) {
                    GuardCodePhoto.discardLeftBehind(context.cacheDir)
                    guard.phoneListAt()
                }
            }
            check()
        }
    }

    /** The phone shows its list as a code a second device photographs (15.0's SD4). */
    fun showCode() {
        viewModelScope.launch {
            _code.value = withContext(Dispatchers.Default) {
                val settings = guard.current()
                val text = GuardListCode.encode(settings)
                val matrix = if (GuardListCode.fits(text)) GuardListQr.matrix(text) else null
                matrix?.let { GuardCodeShown.Ready(it, settings.terms.size) } ?: GuardCodeShown.TooLong
            }
        }
    }

    fun hideCode() {
        _code.value = null
    }

    /**
     * Where the camera app writes its photo of the phone's code: this app's own cache, served by its
     * FileProvider to the camera alone, never the gallery (15.0's SD4).
     */
    suspend fun photoTarget(): Uri = withContext(Dispatchers.IO) {
        FileProvider.getUriForFile(context, "${context.packageName}$SCAN_AUTHORITY", GuardCodePhoto.prepare(context.cacheDir))
    }

    /** No camera app answered. */
    fun noCamera() {
        viewModelScope.launch { _messages.send("No camera app on this device.") }
    }

    /**
     * Reads the photo the camera app took (when [taken]): the code's list joins this device's, and
     * whatever its commits held goes with the next push. The photo is deleted whatever happens.
     */
    fun readPhoto(taken: Boolean) {
        viewModelScope.launch {
            try {
                if (!taken) return@launch
                val text = withContext(Dispatchers.IO) { GuardCodePhoto.read(GuardCodePhoto.file(context.cacheDir)) }
                val list = text?.let(GuardListCode::decode)
                when {
                    text == null -> _messages.send("No code found in the photo. Try again, the code filling most of the frame.")
                    list == null -> _messages.send("This code isn't a confidentiality list.")
                    else -> {
                        val at = System.currentTimeMillis()
                        withContext(Dispatchers.IO) { guard.importPhoneList(list, at) }
                        _phoneListAt.value = at
                        pushScheduler.requestPush()
                        _messages.send(
                            when (val names = list.terms.size) {
                                1 -> "Your phone's list is read: 1 protected name. Your changes will sync."
                                else -> "Your phone's list is read: $names protected names. Your changes will sync."
                            }
                        )
                        check()
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { GuardCodePhoto.discard(context.cacheDir) }
            }
        }
    }

    /**
     * Re-runs the guard on everything pending, without committing. When a hold has just cleared,
     * the changes are queued for the next batched push.
     */
    fun check() {
        if (_checking.value) {
            // A settings change during a check: run once more with the new settings.
            recheckRequested = true
            return
        }
        _checking.value = true
        viewModelScope.launch {
            try {
                do {
                    recheckRequested = false
                    gitSyncCoordinator.mutex.withLock { jGitProvider.reviewPendingChanges() }
                        .onSuccess { findings ->
                            if (findings.isEmpty() && hadHold) {
                                hadHold = false
                                pushScheduler.requestPush()
                                _messages.send("All clear: your changes will sync.")
                            }
                        }
                        .onFailure { e ->
                            when {
                                // A second device's wait for its phone's list: the page's own row says it (15.0's SD8).
                                e is SecondDeviceHeldException && e.reason == SecondDeviceHold.WAITING_FOR_LIST -> Unit
                                e is SecondDeviceHeldException -> _messages.send(e.message.orEmpty())
                                else -> _messages.send("Check failed: ${e.message}")
                            }
                        }
                } while (recheckRequested)
            } finally {
                _checking.value = false
            }
        }
    }

    private var recheckRequested = false

    /** Adds a protected name; false when it is too short to match anything meaningful. */
    fun addTerm(raw: String): Boolean {
        val term = raw.trim()
        if (TextFold.term(term) == null) return false
        updateSettings { settings ->
            if (settings.terms.any { it.equals(term, ignoreCase = true) }) settings
            else settings.copy(terms = (settings.terms + term).sortedBy { it.lowercase() })
        }
        return true
    }

    fun removeTerm(term: String) = updateSettings { it.copy(terms = it.terms - term) }

    fun setDetectSecrets(enabled: Boolean) = updateSettings { it.copy(detectSecrets = enabled) }

    /** Lets [finding] through, in its note or in its whole folder. */
    fun allow(finding: GuardFinding, wholeFolder: Boolean) {
        val scope = if (wholeFolder) folderOf(finding.path)?.let { "$it/" } ?: return else finding.path
        updateSettings { settings ->
            val entry = AllowEntry(scope, finding.ruleKey)
            if (entry in settings.allowed) settings else settings.copy(allowed = settings.allowed + entry)
        }
    }

    fun clearAllowed() = updateSettings { it.copy(allowed = emptyList()) }

    /**
     * Encrypts the note into the private vault and deletes the clear copy. The password must open
     * the existing private notes; an existing private note with the same title is never replaced. It runs
     * to its end: cut between the two, the clear copy stayed. Once the page has closed, [say] tells how it
     * ended (15.1).
     */
    fun moveToPrivate(path: String, title: String, password: CharArray, say: (String) -> Unit) {
        launchToTheEnd {
            suspend fun tell(line: String) = if (pageOpen) _messages.send(line) else say(line)
            try {
                val safeTitle = title.trim().replace('/', '-').replace('\\', '-').removeSuffix(".md")
                if (safeTitle.isBlank()) {
                    tell("Give the private note a title.")
                    return@launchToTheEnd
                }
                if (!privateNoteRepository.verifyPassword(password)) {
                    tell("Wrong password")
                    return@launchToTheEnd
                }
                if (privateNoteRepository.getPrivateNotes().any { it.name == "$safeTitle.md.enc" }) {
                    tell("A private note with this title already exists.")
                    return@launchToTheEnd
                }
                val content = fileRepository.readFile(path)
                if (content == null) {
                    tell("The note is no longer there.")
                    return@launchToTheEnd
                }
                privateNoteRepository.createNote(safeTitle, content, password)
                fileRepository.deleteFile(path).getOrThrow()
                tell("Moved to the private vault.")
                check()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tell("Could not move the note: ${e.message}")
            } finally {
                Arrays.fill(password, '\u0000')
            }
        }
    }

    /** A settings change can create or clear holds: check again right after it. */
    private fun updateSettings(transform: (GuardSettings) -> GuardSettings) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { guard.update(transform) }
            check()
        }
    }

    companion object {
        /** The FileProvider that serves the code's photo to the camera app (the manifest's `guardscan`). */
        private const val SCAN_AUTHORITY = ".guardscan"

        /** The folder holding [path], or null for a file at the vault root. */
        fun folderOf(path: String): String? = path.substringBeforeLast('/', "").ifEmpty { null }
    }
}
