package cloud.wafflecommons.pixelbrainreader.data.remote

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.revwalk.filter.RevFilter
import org.eclipse.jgit.util.io.DisabledOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A note's last move (15.0's MV): the path it had before, and when (author time, epoch millis). */
@Serializable
data class FileMove(val from: String, val at: Long)

/**
 * Per vault path, from git: last change and first appearance (epoch millis, author time), commit count.
 * A moved file keeps its life under its new path (15.0's MV): [moved] holds its last move and
 * [formerPaths] every path it had before, oldest first. [deleted]: the paths whose last event was a
 * delete (their record stays, dated by it).
 */
data class FileHistory(
    val lastChanged: Map<String, Long> = emptyMap(),
    val firstSeen: Map<String, Long> = emptyMap(),
    val changes: Map<String, Int> = emptyMap(),
    val moved: Map<String, FileMove> = emptyMap(),
    val formerPaths: Map<String, List<String>> = emptyMap(),
    val deleted: Set<String> = emptySet()
) {
    /** Where the file once at [oldPath] lives now; null when it never moved, is gone, or two files claim it. */
    fun movedTo(oldPath: String): String? =
        formerPaths.entries.filter { (path, former) -> oldPath in former && path !in deleted }.singleOrNull()?.key
}

/**
 * When each vault file was last changed IN GIT (epoch millis, by author time), when it first
 * appeared, and how many commits touched it; a moved file keeps its life under its new name (15.0's
 * MV: renames detected, the commits applied oldest first through [FileHistoryBuilder]).
 *
 * A file's on-disk mtime is useless as "last edited": every clone, pull or checkout rewrites it,
 * so after a re-clone every note looks brand new. The history is walked once and the result is
 * cached outside the vault at the last commit HEAD shares with GitHub's branch as last fetched,
 * which a pull's rebase never rewrites: later calls walk only the commits GitHub's branch gained
 * since, and the phone's own unpushed commits are walked on top, in memory, whenever HEAD moves
 * (a few commits; a pull rebases them, so they are never kept on disk). A cached commit that
 * left that history (GitHub's branch rewritten, a reset) is walked again whole: the commits it
 * left behind can't be taken back out of the figures. Read-only on the repository, so it never
 * takes the git lock.
 */
@Singleton
class GitFileAges @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    /**
     * The history at commit [head] (the last one shared with GitHub when it was walked). [version] below
     * [SNAPSHOT_VERSION]: a cache from before renames were followed (3) — walk it all again. [shallow]: the
     * shallow clone's boundary it was walked at ("" = the whole history). A clone starts shallow and its
     * history arrives in steps with the same HEAD: a snapshot walked on a shorter history is walked again,
     * never extended.
     */
    @Serializable
    private data class Snapshot(
        val head: String,
        val lastChanged: Map<String, Long>,
        val firstSeen: Map<String, Long> = emptyMap(),
        val changes: Map<String, Int> = emptyMap(),
        val version: Int = 1,
        val shallow: String = "",
        val moved: Map<String, FileMove> = emptyMap(),
        val formerPaths: Map<String, List<String>> = emptyMap(),
        val deleted: Set<String> = emptySet()
    ) {
        fun toHistory() = FileHistory(lastChanged, firstSeen, changes, moved, formerPaths, deleted)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    /** HEAD's history as last computed, with the shallow boundary it saw; in memory only. */
    private class HeadHistory(val head: String, val shallow: String, val history: FileHistory)

    @Volatile
    private var memory: Snapshot? = null

    @Volatile
    private var headHistory: HeadHistory? = null

    private val vaultDir: File get() = File(context.filesDir, "vault")
    private val cacheFile: File get() = File(context.filesDir, CACHE_FILE)

    /** Vault-relative path → last commit time touching it. Empty if the vault isn't a git repo. */
    suspend fun lastChanged(): Map<String, Long> = history().lastChanged

    /** The whole per-path history. Empty if the vault isn't a git repo. */
    suspend fun history(): FileHistory = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                compute()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "File ages unavailable: ${e.message}")
                lastKnown()
            } catch (e: LinkageError) {
                // A JGit class R8 broke (NoClassDefFoundError, ExceptionInInitializerError…) is an
                // Error, not an Exception: still never worth crashing the screen over.
                Log.w(TAG, "File ages unavailable (linkage): ${e.message}")
                lastKnown()
            }
        }
    }

    private fun lastKnown(): FileHistory = headHistory?.history ?: memory?.toHistory() ?: FileHistory()

    /**
     * A fresh clone ([cloud.wafflecommons.pixelbrainreader.data.device.LocalCopyReset]): the old copy's
     * history leaves memory with its cache file, so a failed walk of the new one never answers with it.
     */
    fun forget() {
        headHistory = null
        memory = null
    }

    private fun compute(): FileHistory {
        if (!File(vaultDir, ".git").isDirectory) return FileHistory()
        Git.open(vaultDir).use { git ->
            val repo = git.repository
            val head = repo.resolve("HEAD") ?: return FileHistory()
            val boundary = runCatching { repo.objectDatabase.shallowCommits }.getOrDefault(emptySet())
            val shallowKey = boundary.map { it.name }.sorted().joinToString(",")
            // HEAD's history depends on HEAD and the boundary alone: a fetch that moved GitHub's branch changes neither.
            headHistory?.takeIf { it.head == head.name && it.shallow == shallowKey }?.let { return it.history }

            val shared = sharedWithGitHub(repo, head)
            val snapshot = snapshotAt(repo, shared, shallowKey, boundary)
            val history = if (shared.name == head.name) {
                snapshot.toHistory()
            } else {
                FileHistoryBuilder(snapshot.toHistory()).also { walk(repo, it, head, shared, boundary) }.build()
            }
            headHistory = HeadHistory(head.name, shallowKey, history)
            return history
        }
    }

    /**
     * The history at [commit]: the cached one when it was walked there, extended when it was walked at an
     * ancestor, else walked whole (GitHub's branch rewritten, a reset, a deeper shallow clone). Kept on disk,
     * except while HEAD is detached.
     */
    private fun snapshotAt(repo: Repository, commit: ObjectId, shallowKey: String, boundary: Set<ObjectId>): Snapshot {
        val cached = (memory ?: readCache())?.takeIf { it.version >= SNAPSHOT_VERSION && it.shallow == shallowKey }
        if (cached?.head == commit.name) {
            memory = cached
            return cached
        }
        val base = cached?.takeIf { isAncestor(repo, it.head, commit) }
        val builder = FileHistoryBuilder(base?.toHistory() ?: FileHistory())
        walk(repo, builder, commit, base?.let { ObjectId.fromString(it.head) }, boundary)
        val built = builder.build()
        val snapshot = Snapshot(
            commit.name, built.lastChanged, built.firstSeen, built.changes, SNAPSHOT_VERSION, shallowKey,
            built.moved, built.formerPaths, built.deleted
        )
        // A pull's rebase detaches HEAD until it ends or is aborted: a snapshot taken there is never kept.
        if (onBranch(repo)) {
            memory = snapshot
            writeCache(snapshot)
        }
        return snapshot
    }

    private fun onBranch(repo: Repository): Boolean =
        runCatching { repo.fullBranch }.getOrNull()?.startsWith(Constants.R_HEADS) == true

    /**
     * The last commit [head] shares with GitHub's copy of its branch as last fetched (their merge base): a
     * pull's rebase moves the phone's own commits, never that one. [head] itself when there is no such
     * branch or common commit (a vault never pushed, a detached HEAD in the middle of a rebase).
     */
    private fun sharedWithGitHub(repo: Repository, head: ObjectId): ObjectId {
        val branch = runCatching { repo.branch }.getOrNull() ?: return head
        val remote = repo.resolve("refs/remotes/$REMOTE/$branch") ?: return head
        if (remote.name == head.name) return head
        return runCatching {
            RevWalk(repo).use { walk ->
                walk.revFilter = RevFilter.MERGE_BASE
                walk.markStart(walk.parseCommit(head))
                walk.markStart(walk.parseCommit(remote))
                walk.next()?.copy()
            }
        }.getOrNull() ?: head
    }

    /** Applies the commits reachable from [tip] and not from [since] to [builder], oldest first. */
    private fun walk(repo: Repository, builder: FileHistoryBuilder, tip: ObjectId, since: ObjectId?, boundary: Set<ObjectId>) {
        RevWalk(repo).use { walk ->
            // Oldest first, parents before children: a rename carries what came before it.
            walk.sort(RevSort.TOPO)
            walk.sort(RevSort.REVERSE, true)
            walk.markStart(walk.parseCommit(tip))
            since?.let { walk.markUninteresting(walk.parseCommit(it)) }
            DiffFormatter(DisabledOutputStream.INSTANCE).use { diff ->
                diff.setRepository(repo) // before the rename detector, which needs the reader
                diff.isDetectRenames = true
                diff.renameDetector?.apply {
                    renameScore = RENAME_SCORE
                    renameLimit = RENAME_LIMIT
                    skipContentRenamesForBinaryFiles = true
                    bigFileThreshold = BODY_LIMIT
                }
                for (commit in walk) {
                    // A shallow clone's oldest commit has no parent here: diffed against nothing it
                    // would date every file to it. Those files have no age until the history comes.
                    if (commit in boundary) continue
                    val parentTree = if (commit.parentCount > 0) walk.parseCommit(commit.getParent(0)).tree else null
                    // Author time: a rebase (every pull here) rewrites the COMMIT time of local commits.
                    val time = commit.authorIdent.whenAsInstant.toEpochMilli()
                    for (entry in diff.scan(parentTree, commit.tree)) {
                        when (entry.changeType) {
                            DiffEntry.ChangeType.ADD -> builder.add(entry.newPath, time)
                            DiffEntry.ChangeType.MODIFY -> builder.modify(entry.newPath, time)
                            DiffEntry.ChangeType.DELETE -> builder.delete(entry.oldPath, time)
                            DiffEntry.ChangeType.COPY -> builder.copy(entry.newPath, time)
                            DiffEntry.ChangeType.RENAME ->
                                builder.rename(entry.oldPath, entry.newPath, time, bodyChanged(repo, entry))
                        }
                    }
                }
            }
        }
    }

    /** Whether [cachedHead] is in [head]'s history (a separate walk: the check resets the walk it runs on). */
    private fun isAncestor(repo: Repository, cachedHead: String, head: ObjectId): Boolean =
        runCatching {
            RevWalk(repo).use { check ->
                check.isMergedInto(check.parseCommit(ObjectId.fromString(cachedHead)), check.parseCommit(head))
            }
        }.getOrDefault(false)

    /**
     * Whether a renamed file's body changed with the move (R33: a frontmatter edit, as Inbox filing makes,
     * isn't an edit). Same blob: no; a note under [BODY_LIMIT] on both sides: its body compared; anything
     * else that changed (another kind of file, a note too large to read): yes.
     */
    private fun bodyChanged(repo: Repository, entry: DiffEntry): Boolean {
        val before = entry.oldId.toObjectId()
        val after = entry.newId.toObjectId()
        if (before == after) return false
        if (!entry.newPath.endsWith(".md") || !entry.oldPath.endsWith(".md")) return true
        return runCatching {
            repo.newObjectReader().use { reader ->
                fun text(id: ObjectId): String? =
                    reader.open(id).takeIf { it.size <= BODY_LIMIT }?.let { String(it.cachedBytes, Charsets.UTF_8) }
                val old = text(before) ?: return@use true
                val new = text(after) ?: return@use true
                FileHistoryBuilder.bodyChanged(old, new)
            }
        }.getOrDefault(true)
    }

    private fun readCache(): Snapshot? = runCatching {
        if (cacheFile.exists()) json.decodeFromString<Snapshot>(cacheFile.readText()) else null
    }.getOrNull()

    private fun writeCache(snapshot: Snapshot) {
        runCatching {
            val tmp = File(cacheFile.parentFile, "$CACHE_FILE.tmp")
            tmp.writeText(json.encodeToString(Snapshot.serializer(), snapshot))
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.delete()
                tmp.renameTo(cacheFile)
            }
        }.onFailure { Log.w(TAG, "Couldn't cache file ages: ${it.message}") }
    }

    private companion object {
        const val TAG = "GitFileAges"
        const val CACHE_FILE = "git_file_ages.json"
        const val REMOTE = "origin"
        const val SNAPSHOT_VERSION = 3

        /** JGit's own similarity score for a rename, and the limit Time Machine's walk uses (DiffConfig's default). */
        const val RENAME_SCORE = 60
        const val RENAME_LIMIT = 400

        /** The largest note whose body is compared on a rename, and the detector's content limit. */
        const val BODY_LIMIT = 1 shl 20
    }
}
