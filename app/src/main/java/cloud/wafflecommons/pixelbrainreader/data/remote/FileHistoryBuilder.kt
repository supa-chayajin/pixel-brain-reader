package cloud.wafflecommons.pixelbrainreader.data.remote

import cloud.wafflecommons.pixelbrainreader.data.utils.FrontmatterManager

/**
 * Builds a [FileHistory] from git's changes, applied oldest first (15.0's MV). A rename carries the old
 * path's record to the new one, so a moved note keeps its first appearance and counts the move as one
 * commit; its last change moves only when its body changed (the owner's R33: a move that also edits the
 * frontmatter, as Inbox filing does, isn't an edit). A path whose last event was a delete starts a life
 * of its own when it comes back. The latest author time wins the last change whatever the order (a
 * rebase keeps author times, and a merge's branches come in either order). Pure.
 */
class FileHistoryBuilder(seed: FileHistory = FileHistory()) {

    private val lastChanged = HashMap(seed.lastChanged)
    private val firstSeen = HashMap(seed.firstSeen)
    private val changes = HashMap(seed.changes)
    private val moved = HashMap(seed.moved)
    private val formerPaths = HashMap(seed.formerPaths)
    private val deleted = HashSet(seed.deleted)

    /** A path's record, taken out of the maps while a rename carries it. */
    private class Record(val first: Long?, val last: Long?, val count: Int, val former: List<String>)

    /** A new file: a path deleted earlier starts its own life again. */
    fun add(path: String, at: Long) {
        if (path in deleted) take(path)
        touch(path, at)
    }

    /**
     * A change in place. On a path with no record that one live file came from, the change lands on that
     * file: walked oldest first, a merge's other side can edit the old path after this side moved it, and
     * git carried the edit into the moved file.
     */
    fun modify(path: String, at: Long) = touch(successorOf(path) ?: path, at)

    /** A delete: the record stays (its last change is the delete, as before 15.0), marked deleted. */
    fun delete(path: String, at: Long) {
        touch(path, at)
        deleted += path
    }

    /** A copy: the new path is a new file. */
    fun copy(to: String, at: Long) = add(to, at)

    /**
     * A rename (a move) from [from] to [to] at [at]; [bodyChanged] says whether the note's body changed
     * with it. A [from] without a record (its life behind a shallow boundary) still marks [to] moved.
     */
    fun rename(from: String, to: String, at: Long, bodyChanged: Boolean) {
        val carried = take(from)
        // A path deleted earlier and reused by the move starts afresh; a live one (a merge where one side
        // edited the old path and the other moved it) is folded in.
        val reused = to in deleted
        val existing = take(to).takeUnless { reused }
        val lastBefore = listOfNotNull(carried?.last, existing?.last).maxOrNull()
        firstSeen[to] = listOfNotNull(carried?.first, existing?.first, at).min()
        lastChanged[to] = if (bodyChanged || lastBefore == null) maxOf(at, lastBefore ?: at) else lastBefore
        changes[to] = (carried?.count ?: 0) + (existing?.count ?: 0) + 1
        moved[to] = FileMove(from, at)
        formerPaths[to] = ((carried?.former.orEmpty() + from) + existing?.former.orEmpty()).distinct().filter { it != to }
    }

    fun build(): FileHistory = FileHistory(
        HashMap(lastChanged), HashMap(firstSeen), HashMap(changes), HashMap(moved), HashMap(formerPaths), HashSet(deleted)
    )

    private fun touch(path: String, at: Long) {
        lastChanged.merge(path, at, ::maxOf)
        firstSeen.merge(path, at, ::minOf)
        changes.merge(path, 1, Int::plus)
        deleted -= path
    }

    /** The one live file that was once at [path], when [path] has no record of its own; else null. */
    private fun successorOf(path: String): String? {
        if (path in lastChanged || path in firstSeen || path in changes) return null
        return formerPaths.entries.filter { (live, former) -> path in former && live !in deleted }.singleOrNull()?.key
    }

    private fun take(path: String): Record? {
        val first = firstSeen.remove(path)
        val last = lastChanged.remove(path)
        val count = changes.remove(path)
        moved.remove(path)
        val former = formerPaths.remove(path).orEmpty()
        deleted -= path
        if (first == null && last == null && count == null) return null
        return Record(first, last, count ?: 0, former)
    }

    companion object {
        /** Whether a note's body changed, its frontmatter aside (R33). */
        fun bodyChanged(before: String, after: String): Boolean =
            FrontmatterManager.stripFrontmatter(before).trim() != FrontmatterManager.stripFrontmatter(after).trim()
    }
}
