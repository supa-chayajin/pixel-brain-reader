package cloud.wafflecommons.pixelbrainreader.data.repository

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDeviceWrites
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.LinkDao
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.vault.LinkExtractor
import cloud.wafflecommons.pixelbrainreader.data.vault.LinkRewrite
import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A note a move wrote: its text before and after, so Undo can put it back. */
data class RewrittenNote(val path: String, val before: String, val after: String)

/**
 * What a move did (15.0's MV), enough for Undo. [files] lists each file moved (a folder's one by one),
 * [rewritten] each note written on disk with its text before, [linkedNotes] how many notes had their links
 * changed (today's board included), [todayRewritten] whether the board in Room was.
 */
data class MoveRecord(
    val from: String,
    val to: String,
    val files: List<PathMove>,
    val rewritten: List<RewrittenNote>,
    val linkedNotes: Int,
    val today: LocalDate,
    val todayRewritten: Boolean,
    val pathsBefore: Set<String>,
    val pathsAfter: Set<String>
)

/** How a move or its Undo ended. */
sealed interface MoveOutcome {
    /** Moved, links rewritten, one commit (a commit that failed for another reason goes with the next one). */
    data class Done(val record: MoveRecord) : MoveOutcome

    /** Moved and rewritten, but the confidentiality guard holds the commit until it is reviewed. */
    data class Held(val record: MoveRecord) : MoveOutcome

    /** A read-only device: nothing moved. */
    data object ReadOnly : MoveOutcome

    /** Nothing moved, for [reason] (English: the screens show it as it is). */
    data class Refused(val reason: String) : MoveOutcome
}

/**
 * The one place a note or a folder moves (15.0's MV, the owner's R29–R31). Under the git lock: the files
 * move, every note that linked to them is read from disk and rewritten ([LinkRewrite]), today's board in
 * Room too (the burn rebuilds today's note from Room), then the vault is indexed and one commit records
 * it all; the push is requested once the lock is released. Refused: a desktop mirror, a worklog or the
 * mirrored Claude memory, which the desktop writes back at its old path, any move into or out of the
 * private folder, and today's daily note (or a folder holding it), which the burn writes in the journal.
 * A mirror, a worklog or a private note that links to a moved file is left as it is. A typed path is read
 * as a vault path first (`.` and `..` resolved), so no spelling steps around a refusal. A move that fails
 * before any other note was written is put back and refused; one that fails later keeps what it wrote,
 * recorded for Undo. [undo] (R30) moves the files back and puts each note's text back, or reverses the
 * rewrite on a note changed since; a day that has ended since gets its links back in its note on disk,
 * never from the board in Room.
 * Once the lock is released, [MoveFollowers] carries what names the old path (R36), the way back too:
 * it reaches writers of the games, the modes and the widgets, and the git lock isn't reentrant.
 * A second device (15.0's SD6) moves inside its permit, only where it may write; the notes the phone
 * keeps hold their old links, and today's board and the phone's files follow when the phone pulls the
 * move ([PulledMoveFollower], SD7).
 */
@Singleton
class NoteMoves @Inject constructor(
    private val fileRepository: FileRepository,
    private val noteRepository: NoteRepository,
    private val fileDao: FileDao,
    private val linkDao: LinkDao,
    private val fileContentDao: FileContentDao,
    private val dailyDashboardRepository: DailyDashboardRepository,
    private val vaultDiscoveryRepository: VaultDiscoveryRepository,
    private val jGitProvider: JGitProvider,
    private val gitSyncCoordinator: GitSyncCoordinator,
    private val pushScheduler: VaultPushScheduler,
    private val appClock: AppClock,
    private val followers: dagger.Lazy<MoveFollowers>
) {

    /**
     * Moves [oldPath] (a file or a folder) to [newPath]. [edit] changes the moved note's text in the same
     * commit (Inbox filing's frontmatter); it gets the note as it is on disk under the lock.
     */
    suspend fun relocate(oldPath: String, newPath: String, edit: ((String) -> String)? = null): MoveOutcome =
        withContext(Dispatchers.IO + NonCancellable) {
            val outcome = SecondDeviceWrites.permitted { relocateNow(oldPath, newPath, edit) }
            outcome.moved()?.let { followers.get().follow(it.from, it.to, appClock.today.value) }
            outcome
        }

    private suspend fun relocateNow(oldPath: String, newPath: String, edit: ((String) -> String)?): MoveOutcome {
        if (VaultWriteGate.refusesNote(null)) return MoveOutcome.ReadOnly
        val from = vaultPath(oldPath)
        val to = vaultPath(newPath)
        if (from == null || to == null) return MoveOutcome.Refused("That isn't a place in the vault: nothing moved.")
        if (from == to) return MoveOutcome.Refused("It's already there.")
        if (to.startsWith("$from/")) return MoveOutcome.Refused("A folder can't move into itself.")
        val outcome = gitSyncCoordinator.mutex.withLock {
            refusal(from, to)?.let { MoveOutcome.Refused(it) } ?: relocateLocked(from, to, edit)
        }
        if (outcome is MoveOutcome.Done) pushScheduler.requestPush()
        return outcome
    }

    /** Puts a move back (R30): the files, the notes it wrote and today's board. */
    suspend fun undo(record: MoveRecord): MoveOutcome = withContext(Dispatchers.IO + NonCancellable) {
        val outcome = SecondDeviceWrites.permitted { undoNow(record) }
        if (outcome.moved() != null) followers.get().follow(record.to, record.from, appClock.today.value)
        outcome
    }

    private suspend fun undoNow(record: MoveRecord): MoveOutcome {
        if (VaultWriteGate.refusesNote(null)) return MoveOutcome.ReadOnly
        if (!record.files.all { VaultWriteGate.permits(it.from) && VaultWriteGate.permits(it.to) }) {
            return MoveOutcome.Refused(PHONE_PLACE_BACK)
        }
        val outcome = gitSyncCoordinator.mutex.withLock { undoLocked(record) }
        if (outcome is MoveOutcome.Done) pushScheduler.requestPush()
        return outcome
    }

    private suspend fun refusal(from: String, to: String): String? {
        if (isPrivate(from) || isPrivate(to)) return "Private notes stay in the private journal: nothing moved."
        val todayNote = dailyNotePath(appClock.today.value)
        if (from == todayNote || todayNote.startsWith("$from/")) return "Today's note stays in the journal until the day ends."
        val files = fileRepository.filesUnder(from)
        if (files.isEmpty() && !fileRepository.fileExists(from)) return "It's no longer there." // an empty folder moves
        if (fileRepository.fileExists(to)) return "An item named ${to.substringAfterLast('/')} is already there."
        // A second device moves only what it may write, to where it may write: the phone's places stay its own.
        val ends = files.flatMap { listOf(it, to + it.removePrefix(from)) }
        val folders = if (files.isEmpty() || files.singleOrNull() != from) listOf(from, to) else emptyList()
        if (!ends.all(VaultWriteGate::permits) || !folders.all(VaultWriteGate::permitsFolder)) return PHONE_PLACE
        val generated = files.any { path ->
            MirrorNotes.isWorklog(path) || MirrorNotes.isClaudeMemory(path) ||
                (path.endsWith(".md") && MirrorNotes.isMirror(fileRepository.readFile(path).orEmpty()))
        }
        if (generated) return "The desktop writes this, and would write it back where it was: nothing moved."
        return null
    }

    private suspend fun relocateLocked(from: String, to: String, edit: ((String) -> String)?): MoveOutcome {
        val sources = fileRepository.filesUnder(from)
        val moves = sources.map { path -> PathMove(path, to + path.removePrefix(from)) }
        val folder = sources.singleOrNull() != from
        val pathsBefore = (fileDao.getFilePaths() + sources).toSet()
        val pathsAfter = pathsBefore - sources.toSet() + moves.map { it.to }
        val today = appClock.today.value
        // The notes that may link to a moved file, read before the index follows the move.
        val candidates = candidates(moves, folder, from)
        // A single note's text before the move: Undo puts it back whole, an edit included.
        val original = if (!folder && from.endsWith(".md")) fileRepository.readFile(from) else null

        val moved = fileRepository.moveOnDisk(from, to)
        if (moved.isFailure) return MoveOutcome.Refused("Couldn't move it: ${moved.exceptionOrNull()?.message}")

        val linkPaths = LinkRewrite.Paths(pathsBefore, pathsAfter)
        fun rewrite(text: String) = LinkRewrite.rewrite(text, moves, linkPaths)?.content
        val todayNote = dailyNotePath(today)
        val newPathOf = moves.associate { it.from to it.to }
        val rewritten = mutableListOf<RewrittenNote>()
        var edited = false
        var board: Boolean? = null
        // Room's board is rewritten row by row: a failure inside it may have changed some rows already.
        var boardStarted = false
        var linked = 0
        // A save writes the file, then indexes it: one that fails in the index has written already.
        var editing: String? = null
        var saving: RewrittenNote? = null
        try {
            if (edit != null && original != null) {
                val text = edit(original)
                if (text != original) {
                    editing = text
                    noteRepository.saveNote(to, text)
                    edited = true
                }
            }
            // Today's note is rebuilt from the board in Room; without a board it is a note like any other.
            // A second device's board is the phone's: today's links follow when the phone pulls the move.
            if (!VaultWriteGate.readOnly) {
                boardStarted = true
                board = dailyDashboardRepository.rewriteText(today, ::rewrite)
                boardStarted = false
                if (board == true) linked++
            }
            for (candidate in candidates.map { newPathOf[it] ?: it }.distinct()) {
                if (candidate == todayNote && board != null) continue
                // A note a second device leaves to the phone keeps its links until the phone follows the move.
                if (!VaultWriteGate.permits(candidate)) continue
                val text = fileRepository.readFile(candidate) ?: continue
                if (MirrorNotes.isGenerated(candidate, text)) continue
                val result = rewrite(text) ?: continue
                val rewriting = RewrittenNote(candidate, if (candidate == to && original != null) original else text, result)
                saving = rewriting
                noteRepository.saveNote(candidate, result)
                saving = null
                rewritten += rewriting
                linked++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A move stopped halfway: ${e.javaClass.simpleName}")
            // The save that failed counts as written when its file holds what it was writing.
            if (!edited && editing != null && landed(to, editing)) edited = true
            saving?.let { if (landed(it.path, it.after)) { rewritten += it; linked++ } }
            // Nothing written but the move and its own edit: put both back, as if refused.
            if (rewritten.isEmpty() && board != true && !boardStarted && putBack(to, from, original.takeIf { edited })) {
                // The edit's save indexed the note at its new path: the index follows it back.
                if (edited) reindex()
                return MoveOutcome.Refused("Couldn't move it: ${e.message ?: e.javaClass.simpleName}")
            }
            // Other notes already name the new path: the move stays, and what it wrote is recorded for Undo.
        }
        if (original != null && rewritten.none { it.path == to }) {
            // The moved note's own text now; when it can't be read back, what its edit wrote.
            val now = try {
                fileRepository.readFile(to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                editing.takeIf { edited }
            }
            if (now != null && now != original) rewritten += RewrittenNote(to, original, now)
        }
        reindex()

        val record = MoveRecord(from, to, moves, rewritten, linked, today, board == true || boardStarted, pathsBefore, pathsAfter)
        return commit(record, message(from, to, linked))
    }

    /**
     * Whether a save that failed had written [text] at [path] first ([NoteRepository.saveNote] writes the file,
     * then indexes it): the file holds it, or can't be read, so it may have.
     */
    private suspend fun landed(path: String, text: String): Boolean = try {
        fileRepository.readFile(path) == text
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true
    }

    /**
     * Puts back a move that stopped before writing anything else: [text], the moved note's own text before
     * its edit, first; then the file at [at] goes back to [backTo]. False when it couldn't.
     */
    private suspend fun putBack(at: String, backTo: String, text: String?): Boolean = try {
        if (text != null) noteRepository.saveNote(at, text)
        fileRepository.moveOnDisk(at, backTo).isSuccess
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A stopped move couldn't be put back: ${e.javaClass.simpleName}")
        false
    }

    /** The index follows the move; when it can't, the next vault scan does. */
    private suspend fun reindex() {
        try {
            vaultDiscoveryRepository.reindexAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Index not updated after a move: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun undoLocked(record: MoveRecord): MoveOutcome {
        if (fileRepository.fileExists(record.from)) return MoveOutcome.Refused("Something else is at ${record.from} now: nothing moved back.")
        if (!fileRepository.fileExists(record.to)) return MoveOutcome.Refused("It isn't at ${record.to} any more: nothing moved back.")
        val moved = fileRepository.moveOnDisk(record.to, record.from)
        if (moved.isFailure) return MoveOutcome.Refused("Couldn't move it back: ${moved.exceptionOrNull()?.message}")

        val reverse = LinkRewrite.reversed(record.files)
        val linkPaths = LinkRewrite.Paths(record.pathsAfter, record.pathsBefore)
        fun rewrite(text: String) = LinkRewrite.rewrite(text, reverse, linkPaths)?.content
        val backTo = record.files.associate { it.to to it.from }
        val undone = mutableListOf<RewrittenNote>()
        // The move's day has ended: the burn wrote its note with the new links, and Room's board may be older
        // than a desktop edit since. The note on disk gets its links back like any note; the board is left.
        val dayEnded = record.todayRewritten && record.today != appClock.today.value
        val notes = record.rewritten.map { it.path to it } +
            if (dayEnded) listOf(dailyNotePath(record.today) to null) else emptyList()
        var board = false
        var boardStarted = false
        var saving: RewrittenNote? = null
        try {
            for ((written, note) in notes) {
                val path = backTo[written] ?: written
                if (!VaultWriteGate.permits(path)) continue
                val text = fileRepository.readFile(path) ?: continue
                // Untouched since the move: its text before, whole; changed since: only the links go back.
                val restored = if (note != null && text == note.after) note.before else rewrite(text)
                if (restored != null && restored != text) {
                    val undoing = RewrittenNote(path, text, restored)
                    saving = undoing
                    noteRepository.saveNote(path, restored)
                    saving = null
                    undone += undoing
                }
            }
            if (record.todayRewritten && !dayEnded) {
                boardStarted = true
                board = dailyDashboardRepository.rewriteText(record.today, ::rewrite) == true
                boardStarted = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "An undo stopped halfway: ${e.javaClass.simpleName}")
            saving?.let { if (landed(it.path, it.after)) undone += it }
            if (undone.isEmpty() && !boardStarted && putBack(record.from, record.to, null)) {
                return MoveOutcome.Refused("Couldn't move it back: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        reindex()

        val boardBack = board || boardStarted
        val back = MoveRecord(
            record.to, record.from, reverse, undone, undone.size + if (boardBack) 1 else 0,
            record.today, boardBack, record.pathsAfter, record.pathsBefore
        )
        return commit(back, "Undo the move of ${record.from}")
    }

    /** One commit for the whole move; a confidentiality hold leaves it moved on disk and says so. */
    private suspend fun commit(record: MoveRecord, message: String): MoveOutcome {
        val failure = jGitProvider.commit(message).exceptionOrNull()
        if (failure is CommitHeldException) return MoveOutcome.Held(record)
        // Any other failure: the move is on disk all the same, and the next commit records it.
        if (failure != null) Log.w(TAG, "Move not committed yet: ${failure.javaClass.simpleName}")
        return MoveOutcome.Done(record)
    }

    /**
     * The notes that may link to a moved file: the links table, and the notes whose text names it (an
     * embedded picture, a link the index hasn't read). A folder's move changes only the links that name the
     * folder (a bare name or a path below it still finds its file), so its name is searched once. Never a
     * private note.
     */
    private suspend fun candidates(moves: List<PathMove>, folder: Boolean, from: String): List<String> {
        val found = LinkedHashSet<String>()
        for (move in moves) {
            if (move.from.endsWith(".md")) found += move.from
            found += linkDao.sourcesLinkingTo(LinkExtractor.keyOfPath(move.from))
        }
        val name = from.substringAfterLast('/')
        val needles = if (folder) listOf("$name/") else listOf(name.removeSuffix(".md"))
        for (needle in needles.flatMap { listOf(it, it.replace(" ", "%20")) }.distinct()) {
            if (needle.isNotBlank()) found += fileContentDao.pathsContaining(needle)
        }
        return found.filter { it.endsWith(".md") && !isPrivate(it) }
    }

    private fun message(from: String, to: String, linked: Int): String {
        val verb = if (from.substringBeforeLast('/', "") == to.substringBeforeLast('/', "")) "Rename" else "Move"
        val links = when (linked) {
            0 -> ""
            1 -> " (links updated in 1 note)"
            else -> " (links updated in $linked notes)"
        }
        return "$verb $from to $to$links"
    }

    private companion object {
        const val TAG = "NoteMoves"
        const val PHONE_PLACE = "Only your phone writes there: nothing moved."
        const val PHONE_PLACE_BACK = "Only your phone writes there: nothing moved back."
        const val PRIVATE_FOLDER = "99_Private"

        fun isPrivate(path: String): Boolean =
            path == PRIVATE_FOLDER || path.startsWith("$PRIVATE_FOLDER/") || path.endsWith(".md.enc")

        fun dailyNotePath(day: LocalDate): String = "10_Journal/$day.md"

        /**
         * [path] as a vault path: slashes trimmed, empty and `.` segments dropped, `..` taking the segment
         * before it; null when it climbs out of the vault or names nothing ("00_Inbox/../99_Private/x" is
         * "99_Private/x", refused as private).
         */
        fun vaultPath(path: String): String? {
            val parts = ArrayDeque<String>()
            for (part in path.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> parts.removeLastOrNull() ?: return null
                    else -> parts.addLast(part)
                }
            }
            return parts.joinToString("/").ifEmpty { null }
        }
    }
}

/** The move a [MoveOutcome] made, when the files moved (a commit held by the guard included). */
private fun MoveOutcome.moved(): MoveRecord? = when (this) {
    is MoveOutcome.Done -> record
    is MoveOutcome.Held -> record
    else -> null
}
