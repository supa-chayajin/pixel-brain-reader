package cloud.wafflecommons.pixelbrainreader.data.vault

/**
 * Where a link to a vault path that is gone leads now (15.0's MV, the owner's R32 and R36): a note
 * moved after the link was written (by a desktop, or before the app rewrote links), or a Chat
 * source saved before a move. Pure.
 */
object GoneLinks {

    /**
     * The path [target] (a vault path, `.md` optional) leads to now: where git's history says the
     * file went ([movedTo], kept only when [paths] holds it), else the only entry of [paths] with the
     * same name, case ignored, or, when a folder shares the name, the only note of it (a game's page
     * beside its own folder); null when neither names exactly one.
     */
    fun resolve(target: String, paths: Collection<String>, movedTo: (String) -> String?): String? {
        val candidates = if (target.endsWith(".md", ignoreCase = true)) listOf(target) else listOf(target, "$target.md")
        val known = paths.toSet()
        candidates.firstNotNullOfOrNull { candidate -> movedTo(candidate)?.takeIf { it in known } }?.let { return it }
        val names = candidates.map { it.substringAfterLast('/') }
        val matches = known.filter { path -> names.any { path.substringAfterLast('/').equals(it, ignoreCase = true) } }
        return matches.singleOrNull() ?: matches.filter { it.endsWith(".md", ignoreCase = true) }.singleOrNull()
    }
}
