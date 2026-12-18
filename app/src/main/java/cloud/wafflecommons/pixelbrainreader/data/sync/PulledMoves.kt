package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.vault.PathMove

/**
 * The moves a pull brought (15.0's SD7), as the phone follows them. Git records files only: a folder
 * moved whole shows as each of its files moved. The phone's own files name folders too (a project's
 * root, a board, the modes' work folders), so a folder counts as moved whole at the shallowest level
 * where the folders' names agree below it and the old folder holds no file any more. Pure.
 */
object PulledMoves {

    /** The files a pull moved, from git's changes: renames only, the vault's hidden folders left out. */
    fun files(changes: List<ChangedPath>): List<PathMove> = changes.mapNotNull { change ->
        val old = change.oldPath
        if (change.change != "rename" || old.isNullOrEmpty() || old.startsWith(".") || change.path.startsWith(".")) null
        else PathMove(old, change.path)
    }

    /**
     * [files] to follow: the folders moved whole first, shallowest first, then each file no such folder
     * carries. [remains] says whether a vault folder still holds a file after the pull.
     */
    fun toFollow(files: List<PathMove>, remains: (String) -> Boolean): List<PathMove> {
        val found = LinkedHashSet<PathMove>()
        for (file in files) {
            folderPairs(file).firstOrNull { !remains(it.from) }?.let { found += it }
        }
        // A folder inside another one moved whole goes with it.
        val folders = found.filter { inner -> found.none { outer -> outer != inner && inner.from.startsWith(outer.from + "/") } }
            .sortedBy { folder -> folder.from.count { it == '/' } }
        val carried = files.filter { file -> folders.none { file.from.startsWith(it.from + "/") } }
        return folders + carried
    }

    /**
     * The folders [file]'s move may have taken it with, shallowest first: its own folder's pair, then each
     * parent's while both sides keep a folder of the same name below it.
     */
    internal fun folderPairs(file: PathMove): List<PathMove> {
        var from = file.from.substringBeforeLast('/', "")
        var to = file.to.substringBeforeLast('/', "")
        val pairs = mutableListOf<PathMove>()
        while (from.isNotEmpty() && to.isNotEmpty() && from != to) {
            pairs += PathMove(from, to)
            if (from.substringAfterLast('/') != to.substringAfterLast('/')) break
            from = from.substringBeforeLast('/', "")
            to = to.substringBeforeLast('/', "")
        }
        return pairs.reversed()
    }
}
