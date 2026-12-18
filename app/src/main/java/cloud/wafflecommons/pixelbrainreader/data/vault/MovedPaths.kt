package cloud.wafflecommons.pixelbrainreader.data.vault

/**
 * A vault path after a move (15.0's MV, the owner's R36): what was at the moved path, or under it
 * when it is a folder, is now at its new place; every other path stays as it is. Pure.
 */
object MovedPaths {

    /** [path] once [from] moved to [to]: itself when it is neither [from] nor under it. */
    fun follow(path: String, from: String, to: String): String = when {
        path == from -> to
        path.startsWith("$from/") -> to + path.substring(from.length)
        else -> path
    }

    /** [paths] followed, in their order, each once; [paths] itself when none moved. */
    fun followAll(paths: List<String>, from: String, to: String): List<String> =
        if (paths.none { follow(it, from, to) != it }) paths else paths.map { follow(it, from, to) }.distinct()

    /**
     * [map] with its keys followed; [map] itself when none moved. A moved key wins over an entry
     * already at its new path (one for a file gone since: a move never lands on a taken name).
     */
    fun <V> followKeys(map: Map<String, V>, from: String, to: String): Map<String, V> {
        val (moved, kept) = map.entries.partition { follow(it.key, from, to) != it.key }
        if (moved.isEmpty()) return map
        return kept.associate { it.key to it.value } + moved.associate { follow(it.key, from, to) to it.value }
    }
}
