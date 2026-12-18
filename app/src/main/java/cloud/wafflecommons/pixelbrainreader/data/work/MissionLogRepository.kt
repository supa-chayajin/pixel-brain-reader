package cloud.wafflecommons.pixelbrainreader.data.work

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.local.security.CryptoManager
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultLockedException
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultSession
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.vault.MovedPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The mission log (#1): one markdown file per month, plain in a vault folder or encrypted in the
 * private vault. Every write reads the file from disk first (settled decision #8), inserts or
 * replaces one line, writes atomically and queues a push.
 */
@Singleton
class MissionLogRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fileRepository: FileRepository,
    private val cryptoManager: CryptoManager,
    private val privateVaultSession: PrivateVaultSession,
    private val pushScheduler: VaultPushScheduler,
    private val modesRepository: dagger.Lazy<ModesRepository>
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val writeMutex = Mutex()

    private val _settings = MutableStateFlow(MissionLogSettings())
    val settings: StateFlow<MissionLogSettings> = _settings.asStateFlow()

    @Volatile
    private var settingsLoaded = false

    private val _changes = MutableStateFlow(0L)

    /** Bumped after every write, so screens re-read. */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    /** Reads the settings from the vault; without a settings file the log goes into the first work folder. */
    suspend fun reloadSettings(): MissionLogSettings = withContext(Dispatchers.IO) {
        val loaded = readSettings() ?: defaultSettings()
        _settings.value = loaded
        settingsLoaded = true
        loaded
    }

    suspend fun updateSettings(transform: (MissionLogSettings) -> MissionLogSettings) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val base = readSettings() ?: run {
                if (fileRepository.fileExists(SETTINGS_PATH)) fileRepository.moveAsideCorrupt(SETTINGS_PATH)
                _settings.value
            }
            val updated = transform(base)
            fileRepository.saveFileLocally(SETTINGS_PATH, json.encodeToString(MissionLogSettings.serializer(), updated) + "\n")
            _settings.value = updated
            settingsLoaded = true
            pushScheduler.requestPush()
        }
        _changes.update { it + 1 }
    }

    /**
     * The log's folder when a move took it (15.0's MV, R36): the folder in use, its settings' or its
     * default, written into the settings only when the move took it somewhere the default doesn't
     * follow on its own (the inbox's area without work folders, or the log's own folder renamed). The
     * modes follow first, so a work folder's move already moved the default: the settings are only
     * read again then. An unreadable settings file is left as it is.
     */
    suspend fun followMove(from: String, to: String) {
        val onDisk = withContext(Dispatchers.IO) { readSettings() }
        if (onDisk != null) {
            if (MovedPaths.follow(onDisk.folder, from, to) == onDisk.folder) return
            updateSettings { it.copy(folder = MovedPaths.follow(it.folder, from, to)) }
            return
        }
        if (withContext(Dispatchers.IO) { fileRepository.fileExists(SETTINGS_PATH) }) return
        // No settings file: the folder used before the move (this process's, else the default now).
        val before = if (settingsLoaded) _settings.value.folder else defaultSettings().folder
        val followed = MovedPaths.follow(before, from, to)
        if (followed != before && followed != defaultSettings().folder) {
            updateSettings { it.copy(folder = followed) }
        } else {
            reloadSettings()
        }
    }

    /** A month's entries; none on a second device, where the mission log stays the phone's (15.0's SD6). */
    suspend fun entries(month: YearMonth): List<LogEntry> = withContext(Dispatchers.IO) {
        if (VaultWriteGate.secondDevice) return@withContext emptyList()
        read(MissionLogFormat.pathFor(currentSettings(), month))?.let(MissionLogFormat::parse).orEmpty()
    }

    /** Every entry from [from] to [to] included, oldest first: the months they span, filtered. */
    suspend fun entriesBetween(from: LocalDate, to: LocalDate): List<LogEntry> = withContext(Dispatchers.IO) {
        generateSequence(YearMonth.from(from)) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(YearMonth.from(to)) }
            .toList()
            .flatMap { entries(it) }
            .filter { it.at.toLocalDate() in from..to }
            .sortedBy { it.at }
    }

    suspend fun add(entry: LogEntry) = mutate(YearMonth.from(entry.at)) { content -> MissionLogFormat.insert(content, entry) }

    /** Replaces [old] by [new]; an entry moved to another month is removed from the old file first. */
    suspend fun update(old: LogEntry, new: LogEntry) {
        if (YearMonth.from(old.at) == YearMonth.from(new.at)) {
            mutate(YearMonth.from(old.at)) { content ->
                MissionLogFormat.replace(content, old, new) ?: throw IllegalStateException("The entry changed on disk; reload the log.")
            }
        } else {
            delete(old)
            add(new.copy(sourceLine = null))
        }
    }

    /**
     * Writes a decision record (C9) for [entry] next to the log, in its `Décisions/` folder and
     * encrypted when the log is, never over an existing note ("… (2).md"), then links it from the
     * entry's reference. Returns the note's path.
     */
    suspend fun createDecisionNote(entry: LogEntry): String = withContext(Dispatchers.IO) {
        require(entry.kind == LogKind.DECISION) { "Only a decision gets a decision note." }
        val settings = currentSettings()
        val base = DecisionRecords.path(settings, entry)
        val stem = base.removeSuffix(".enc").removeSuffix(".md")
        val extension = base.removePrefix(stem)
        var path = base
        var n = 2
        while (exists(path)) {
            path = "$stem ($n)$extension"
            n++
        }
        writeMutex.withLock { write(path, DecisionRecords.render(path, entry, LocalDate.now()), settings.encrypted) }
        // Read-the-disk-first replace of the entry's own line: a line changed meanwhile fails loudly.
        update(entry, entry.copy(reference = DecisionRecords.reference(entry.reference, path)))
        path
    }

    private suspend fun exists(path: String): Boolean =
        if (path.endsWith(".enc")) File(vaultDir, path).exists() else fileRepository.fileExists(path)

    /**
     * The monthly work report of an encrypted log (D7), written encrypted beside it in `Rapports/`
     * so its entries never land in plain text. [render] gets the note's path. Null when the report
     * is already there: the monthly job writes it once.
     */
    suspend fun writeEncryptedReport(name: String, render: (String) -> String): String? = withContext(Dispatchers.IO) {
        val settings = currentSettings()
        check(settings.encrypted) { "Only an encrypted log keeps its reports beside it." }
        val path = "${MissionLogSettings.ENCRYPTED_FOLDER}/$REPORTS_FOLDER/$name.md.enc"
        if (exists(path)) return@withContext null
        writeMutex.withLock { write(path, render(path), encrypted = true) }
        pushScheduler.requestPush()
        path
    }

    suspend fun delete(entry: LogEntry) = mutate(YearMonth.from(entry.at)) { content ->
        MissionLogFormat.replace(content, entry, null) ?: throw IllegalStateException("The entry changed on disk; reload the log.")
    }

    private suspend fun mutate(month: YearMonth, change: (String) -> String) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val settings = currentSettings()
            val path = MissionLogFormat.pathFor(settings, month)
            val current = read(path) ?: MissionLogFormat.newFile(path, month, LocalDate.now())
            write(path, change(current), settings.encrypted)
        }
        _changes.update { it + 1 }
        pushScheduler.requestPush()
    }

    private suspend fun currentSettings(): MissionLogSettings = if (settingsLoaded) _settings.value else reloadSettings()

    private suspend fun readSettings(): MissionLogSettings? {
        val raw = fileRepository.readFile(SETTINGS_PATH) ?: return null
        return runCatching { json.decodeFromString(MissionLogSettings.serializer(), raw) }.getOrNull()
    }

    private fun defaultSettings(): MissionLogSettings {
        val workFolder = modesRepository.get().config.value.workFolders.firstOrNull()
        return if (workFolder != null) MissionLogSettings(folder = "$workFolder/Mission log") else MissionLogSettings()
    }

    private suspend fun read(path: String): String? {
        if (!path.endsWith(".enc")) return fileRepository.readFile(path)
        val file = File(vaultDir, path)
        if (!file.exists()) return null
        return withPassword { password -> cryptoManager.decrypt(file.readBytes(), password) }
    }

    private suspend fun write(path: String, content: String, encrypted: Boolean) {
        VaultWriteGate.check()
        if (!encrypted) {
            fileRepository.saveFileLocally(path, content)
            return
        }
        // The encryption and the file under the session's write lock: never half of one with each password.
        withPassword { password ->
            val bytes = cryptoManager.encrypt(content, password)
            val target = File(vaultDir, path).apply { parentFile?.mkdirs() }
            val staging = File(context.filesDir, "private_staging").apply { mkdirs() }
            val temp = File(staging, "${target.name}.${System.nanoTime()}.tmp")
            try {
                FileOutputStream(temp).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    /** The encrypted log's password: the private journal's session (12.18, V3), only while it is unlocked. */
    private suspend fun <T> withPassword(block: suspend (CharArray) -> T): T =
        privateVaultSession.withPassword(locked = { PrivateVaultLockedException(LOCKED_MESSAGE) }, block = block)

    private val vaultDir: File get() = File(context.filesDir, "vault")

    companion object {
        const val SETTINGS_PATH = "10_Journal/system/mission_log.json"
        /** Where an encrypted log keeps its monthly reports (D7). */
        const val REPORTS_FOLDER = "Rapports"

        /** An encrypted log while the private journal is locked (12.18, V3). */
        const val LOCKED_MESSAGE = "Unlock the private journal to use the encrypted log."
    }
}
