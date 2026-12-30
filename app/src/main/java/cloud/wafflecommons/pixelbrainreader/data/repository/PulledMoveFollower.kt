package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.LinkDao
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.PulledMoves
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import cloud.wafflecommons.pixelbrainreader.data.vault.LinkExtractor
import cloud.wafflecommons.pixelbrainreader.data.vault.LinkRewrite
import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.eclipse.jgit.errors.IncorrectObjectTypeException
import org.eclipse.jgit.errors.InvalidObjectIdException
import org.eclipse.jgit.errors.MissingObjectException
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Follows the moves a pull brought (15.0's SD7): a second device's, or the desktop's. The phone does
 * what it does after a move of its own ([NoteMoves]): under the git lock, the links its notes and
 * today's board still point at a moved file's old place, then, the lock released, what its files
 * name ([MoveFollowers], the folders moved whole first). A second device follows only what it keeps;
 * the read-only device nothing.
 *
 * The pull is kept in the app's files until it is followed, so a stop or a passing error (a busy
 * database) follows it at the next pull or the next start ([resume]), [MAX_TRIES] times in all (15.1);
 * following a move twice changes nothing.
 */
@Singleton
class PulledMoveFollower @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val jGitProvider: JGitProvider,
    private val fileRepository: FileRepository,
    private val noteRepository: NoteRepository,
    private val fileDao: FileDao,
    private val linkDao: LinkDao,
    private val fileContentDao: FileContentDao,
    private val dailyDashboardRepository: DailyDashboardRepository,
    private val gitSyncCoordinator: GitSyncCoordinator,
    private val pushScheduler: VaultPushScheduler,
    private val appClock: AppClock,
    private val followers: dagger.Lazy<MoveFollowers>,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val running = Mutex()

    // A pull kept while the one before is forgotten: never between forgetIf's read and its delete.
    private val markerLock = Any()
    private val marker: File get() = File(context.filesDir, MARKER)

    /** The commits a pull went from and to, kept until its moves are followed, and how many times that failed. */
    @Serializable
    internal data class Pull(val before: String, val after: String, val tries: Int = 0)

    /**
     * A pull from [beforeHead] to [afterHead] that moved files: kept, then followed in the app's scope
     * once the lock it was pulled under is released. Never fails the pull.
     */
    suspend fun pulled(beforeHead: String, afterHead: String) {
        if (VaultWriteGate.readOnlyDevice) return
        try {
            withContext(Dispatchers.IO) { keep(beforeHead, afterHead) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A pulled move couldn't be kept: ${e.javaClass.simpleName}")
        }
        scope.launch { followKept() }
    }

    /** At the start and at each pull that moved nothing: a pull a stop or an error left before its moves were followed. */
    fun resume() {
        if (VaultWriteGate.readOnlyDevice || !marker.exists()) return
        scope.launch { followKept() }
    }

    /** Follows the kept pull; a later pull kept meanwhile widens it, and is followed in the same way. */
    internal suspend fun followKept() = running.withLock {
        while (true) {
            val pull = withContext(Dispatchers.IO) { read() } ?: return@withLock
            try {
                follow(pull)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Pulled moves not followed: ${e.javaClass.simpleName}")
                // Its commits gone (a new copy of the vault), nothing is left to follow; anything else may pass.
                if (!commitsGone(e) && withContext(Dispatchers.IO) { keepForLater() }) return@withLock
            }
            if (withContext(Dispatchers.IO) { forgetIf(pull) }) return@withLock
        }
    }

    private suspend fun follow(pull: Pull) {
        val changes = jGitProvider.changesBetween(pull.before, pull.after, strict = true)
        val files = PulledMoves.files(changes)
        if (files.isEmpty()) return
        val today = appClock.today.value
        if (!VaultWriteGate.readOnly) gitSyncCoordinator.mutex.withLock { rewriteLinks(files, changes, today) }
        // The folders a file may have moved with, and which of them still hold a file after the pull.
        val remaining = files.flatMap { PulledMoves.folderPairs(it) }.map { it.from }.distinct()
            .filter { fileRepository.filesUnder(it).isNotEmpty() }.toSet()
        val moves = PulledMoves.toFollow(files) { it in remaining }
        for (move in moves) followers.get().follow(move.from, move.to, today)
        Log.i(TAG, "Followed ${files.size} pulled move(s)")
    }

    /**
     * The links the move left pointing at an old place, in the phone's notes and today's board, as
     * [NoteMoves] rewrites them after its own moves; a note the mover rewrote already changes nothing.
     */
    private suspend fun rewriteLinks(files: List<PathMove>, changes: List<ChangedPath>, today: LocalDate) {
        val added = changes.filter { it.change == "add" }.map { it.path }
        val deleted = changes.filter { it.change == "delete" }.map { it.path }
        // The index may be from before the pull or after it: both lead to the same two sets.
        val after = (fileDao.getFilePaths() + added + files.map { it.to }).toSet() - deleted.toSet() - files.map { it.from }.toSet()
        val before = after - added.toSet() - files.map { it.to }.toSet() + deleted + files.map { it.from }
        val paths = LinkRewrite.Paths(before, after)
        fun rewrite(text: String) = LinkRewrite.rewrite(text, files, paths)?.content

        var wrote = false
        val board = dailyDashboardRepository.rewriteText(today, ::rewrite)
        if (board == true) wrote = true
        val todayNote = DailyNotePaths.livePath(today)
        for (candidate in candidates(files)) {
            // Today's note is rebuilt from the board; without a board it is a note like any other.
            if (candidate == todayNote && board != null) continue
            val text = fileRepository.readFile(candidate) ?: continue
            if (MirrorNotes.isGenerated(candidate, text)) continue
            val result = rewrite(text) ?: continue
            noteRepository.saveNote(candidate, result)
            wrote = true
        }
        if (wrote) pushScheduler.requestPush()
    }

    /** The notes that may link to a moved file: by the link index, then by its name in the notes' text. */
    private suspend fun candidates(files: List<PathMove>): List<String> {
        val found = LinkedHashSet<String>()
        for (move in files) {
            found += linkDao.sourcesLinkingTo(LinkExtractor.keyOfPath(move.from))
            val name = move.from.substringAfterLast('/').removeSuffix(".md")
            for (needle in listOf(name, name.replace(" ", "%20")).distinct()) {
                if (needle.isNotBlank()) found += fileContentDao.pathsContaining(needle)
            }
        }
        return found.filter { it.endsWith(".md") && VaultSchema.typeFor(it) != VaultSchema.TYPE_PRIVATE }
    }

    private fun read(): Pull? {
        if (!marker.exists()) return null
        return try {
            json.decodeFromString(Pull.serializer(), marker.readText())
        } catch (e: Exception) {
            marker.delete()
            null
        }
    }

    /** Keeps [before] → [after]; a pull still waiting keeps its own start and its tries, so one range holds both. */
    private fun keep(before: String, after: String) = synchronized(markerLock) {
        val kept = read()
        write(Pull(kept?.before ?: before, after, kept?.tries ?: 0))
    }

    /** Whether the pull's commits aren't in the clone any more, or never were commits. */
    private fun commitsGone(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(MAX_CAUSES).any {
        it is MissingObjectException || it is InvalidObjectIdException || it is IncorrectObjectTypeException
    }

    /** Counts a follow that failed and keeps the pull for the next one; false once it has had its [MAX_TRIES]. */
    private fun keepForLater(): Boolean = synchronized(markerLock) {
        val now = read() ?: return true
        if (now.tries + 1 >= MAX_TRIES) return false
        write(now.copy(tries = now.tries + 1))
        true
    }

    /** Forgets [pull] unless a later pull widened it meanwhile; true when nothing is left to follow. */
    private fun forgetIf(pull: Pull): Boolean = synchronized(markerLock) {
        val now = read() ?: return true
        if (now != pull) return false
        marker.delete()
        true
    }

    private fun write(pull: Pull) {
        val temp = File(context.filesDir, "$MARKER.tmp")
        temp.writeText(json.encodeToString(Pull.serializer(), pull))
        if (!temp.renameTo(marker)) {
            temp.delete()
            throw java.io.IOException("The pull couldn't be kept")
        }
    }

    internal companion object {
        const val TAG = "PulledMoves"
        const val MARKER = "pulled_moves.json"

        /** How many times a pull's moves are followed before it is given up: its links still open ([GoneLinks]). */
        const val MAX_TRIES = 3
        private const val MAX_CAUSES = 16
    }
}
