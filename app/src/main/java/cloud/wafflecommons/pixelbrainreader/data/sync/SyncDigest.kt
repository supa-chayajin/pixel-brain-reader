package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.PulledMoveFollower
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A note a pull moved or renamed (15.0's MV): its path before and after. */
@Serializable
data class MovedNote(val from: String, val to: String)

/** What the last pull brought from the remote (E5): notes added, changed, moved and removed. */
@Serializable
data class SyncDigest(
    val atMillis: Long,
    val added: List<String>,
    val modified: List<String>,
    val deleted: List<String>,
    val dismissed: Boolean = false,
    /** What concerns you, per project (C4): your TODO lines, Claude's reports, hand-offs picked up. */
    val forYou: List<ProjectNews> = emptyList(),
    /** HEAD before and after that pull (K3, 12.20): a note's "Since your last sync". Null in older digests. */
    val beforeHead: String? = null,
    val afterHead: String? = null,
    /** The notes it moved or renamed (15.0's MV, the owner's R35), never among [added] or [deleted]. */
    val moved: List<MovedNote> = emptyList()
) {
    val total: Int get() = added.size + modified.size + deleted.size + moved.size

    /** The notes the pull brought, changed or moved: the file list marks them (K3, the owner's D4). */
    val brought: Set<String> get() = (added + modified + moved.map { it.to }).toSet()

    /** What the pull did to [path], for its history; null when it didn't touch it or the heads aren't known. */
    fun changeFor(path: String): SyncChange? {
        val move = moved.firstOrNull { it.to == path }
        if (path !in added && path !in modified && move == null) return null
        val before = beforeHead ?: return null
        val after = afterHead ?: return null
        return SyncChange(
            beforeHead = before, afterHead = after, atMillis = atMillis, isNew = path in added, beforePath = move?.from
        )
    }

    /** The top folders the changes landed in, busiest first. */
    fun folders(): List<Pair<String, Int>> = (added + modified + deleted + moved.map { it.to })
        .groupingBy { it.substringBefore('/', "Vault") }
        .eachCount()
        .entries.sortedByDescending { it.value }
        .map { it.key to it.value }

    companion object {
        /** Notes only: the app's own JSON (health, habits, moods…) and the git plumbing aren't news. */
        fun of(changes: List<ChangedPath>, atMillis: Long): SyncDigest {
            val notes = changes.filter { it.path.endsWith(".md") && !it.path.startsWith(".") }
            val (moves, rest) = notes.partition { it.change == "rename" && it.oldPath != null }
            return SyncDigest(
                atMillis = atMillis,
                added = rest.filter { it.change == "add" || it.change == "rename" }.map { it.path }.sorted(),
                modified = rest.filter { it.change == "modify" }.map { it.path }.sorted(),
                deleted = rest.filter { it.change == "delete" }.map { it.path }.sorted(),
                moved = moves.map { MovedNote(from = it.oldPath.orEmpty(), to = it.path) }.sortedBy { it.to }
            )
        }
    }
}

/**
 * What one pull did to a note: its text at [beforeHead] (none when [isNew]) became its text at [afterHead].
 * [beforePath]: the path it had before, when the pull moved it (15.0's MV); null = the same path.
 */
data class SyncChange(
    val beforeHead: String,
    val afterHead: String,
    val atMillis: Long,
    val isNew: Boolean,
    val beforePath: String? = null
)

/**
 * What the digest's "for you" lists between two commits (C4), read from git alone; 15.0's vault pings
 * read it the same way between what was pulled and what GitHub holds. [hasOwnHandoff] tells whether a
 * candidate sub-project folder holds its own hand-off file; [strict] makes a text that can't be read
 * throw instead of reading as absent.
 */
internal suspend fun readProjectNews(
    jGitProvider: JGitProvider,
    changes: List<ChangedPath>,
    fromId: String,
    toId: String,
    strict: Boolean = false,
    hasOwnHandoff: suspend (String) -> Boolean
): List<ProjectNews> {
    val subRoots = changes.mapNotNull { WhatsNew.subProjectCandidate(it.path) }.distinct().filter { hasOwnHandoff(it) }.toSet()
    val wanted = changes.filter { it.change != "delete" && WhatsNew.needsContent(it.path, subRoots) }.map { it.path }
    // A moved file's earlier text is at its earlier path.
    val earlierPath = changes.mapNotNull { change -> change.oldPath?.let { change.path to it } }.toMap()
    return WhatsNew.of(
        changes,
        before = wanted.associateWith { jGitProvider.getFileContentAtCommit(earlierPath[it] ?: it, fromId, strict) },
        after = wanted.associateWith { jGitProvider.getFileContentAtCommit(it, toId, strict) },
        subRoots = subRoots
    )
}

/** Keeps the last pull's digest (in `filesDir`, it is about this device's syncs) until dismissed. */
@Singleton
class SyncDigestRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val jGitProvider: JGitProvider,
    private val vaultPings: dagger.Lazy<VaultPingCheck>,
    private val pulledMoves: dagger.Lazy<PulledMoveFollower>
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file: File get() = File(context.filesDir, FILE)

    private val _digest = MutableStateFlow<SyncDigest?>(null)
    val digest: StateFlow<SyncDigest?> = _digest.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun load() = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        _digest.value = runCatching { if (file.exists()) json.decodeFromString(SyncDigest.serializer(), file.readText()) else null }.getOrNull()
        loaded = true
    }

    /**
     * Records what a pull changed between [beforeHead] and the HEAD after it. Never fails a sync:
     * a digest is a convenience. An empty pull keeps the previous digest. A pull that moved files has
     * the moves followed (15.0's SD7); any other gives the moves an error left behind another try
     * (15.1). Then the vault pings (15.0's VP) look at what still waits: what they announced is here
     * now, and their notice goes.
     */
    suspend fun recordPull(beforeHead: String?) {
        val moves = recordDigest(beforeHead)
        if (!moves) pulledMoves.get().resume()
        pingsAfterPull()
    }

    /** A read-only device's copy made GitHub's again (no digest): the vault pings' notice follows. */
    suspend fun afterReset() = pingsAfterPull()

    private suspend fun pingsAfterPull() {
        try {
            vaultPings.get().afterPull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Vault pings after the pull skipped: ${e.javaClass.simpleName}")
        }
    }

    /** True when the pull moved files, handed to [PulledMoveFollower]. */
    private suspend fun recordDigest(beforeHead: String?): Boolean {
        if (beforeHead == null) return false
        var moves = false
        try {
            val after = jGitProvider.headId() ?: return false
            if (after == beforeHead) return false
            val changes = jGitProvider.changesBetween(beforeHead, after)
            // Any file's move, attachments included: the phone follows them after the lock (15.0's SD7).
            moves = PulledMoves.files(changes).isNotEmpty()
            if (moves) pulledMoves.get().pulled(beforeHead, after)
            val digest = SyncDigest.of(changes, System.currentTimeMillis())
            if (digest.total == 0) return moves
            save(digest.copy(forYou = forYou(changes, beforeHead, after), beforeHead = beforeHead, afterHead = after))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sync digest skipped: ${e.message}")
        }
        return moves
    }

    /** Reads the projects' TODO and hand-off files at both ends of the pull; a failure only loses the "for you" part. */
    private suspend fun forYou(changes: List<ChangedPath>, beforeHead: String, afterHead: String): List<ProjectNews> = try {
        // Sub-projects are the folders with their own Handoff.md, as the pull left them on disk.
        val vault = File(context.filesDir, "vault")
        readProjectNews(jGitProvider, changes, beforeHead, afterHead) { root ->
            withContext(Dispatchers.IO) { File(vault, "$root/${DeskHandoffFormat.FILE_NAME}").isFile }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "What's new for you skipped: ${e.message}")
        emptyList()
    }

    suspend fun dismiss() {
        _digest.value?.let { save(it.copy(dismissed = true)) }
    }

    /**
     * A fresh clone ([cloud.wafflecommons.pixelbrainreader.data.device.LocalCopyReset]): the old copy's
     * digest goes from memory with its file. A login runs in the process that read it, and "From your
     * last sync" otherwise described the old vault until a pull changed something (15.0's SD8 check).
     */
    suspend fun forget() = withContext(Dispatchers.IO) {
        _digest.value = null
        loaded = true
        File(context.filesDir, FILE).delete()
    }

    private suspend fun save(digest: SyncDigest) = withContext(Dispatchers.IO) {
        _digest.value = digest
        loaded = true
        runCatching {
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(json.encodeToString(SyncDigest.serializer(), digest))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private companion object {
        const val TAG = "SyncDigest"
        const val FILE = "sync_digest.json"
    }
}
