package cloud.wafflecommons.pixelbrainreader.data.vault

import cloud.wafflecommons.pixelbrainreader.data.repository.LinkRepository

/** One file a move takes from [from] to [to] (vault paths; a folder's move lists each of its files). */
data class PathMove(val from: String, val to: String)

/**
 * Rewrites a note's links to moved files (15.0's MV), on [LinkExtractor]'s own grammar: `[[wikilinks]]`,
 * `![[embeds]]` and `[text](note.md)` links, never inside fenced or inline code; the frontmatter is read
 * like the rest (a game page's `game_build: "[[…]]"`).
 *
 * A link changes only when it found a moved file alone before the move and doesn't find it alone after:
 * a bare name survives a move, and a path suffix the new path still ends with stays as written. A path
 * link then names the new path in full, with `.md` only when it was written; a bare name follows a rename
 * (the owner's R29) when no other file had the old name, and becomes the full path when another file
 * already has the new one. A relative markdown link (`../`) is left as written, as the reader reads it.
 * The `!`, a `#heading`, a `^block`, an `|alias` and the rest of the line stay byte for byte. Pure.
 */
object LinkRewrite {

    /** The rewritten text and how many links changed in it. */
    data class Rewritten(val content: String, val links: Int)

    /**
     * [content] with its links to [moves] rewritten; null when none changed. [pathsBefore] and [pathsAfter]:
     * every vault file before and after the moves, to tell a link that found one file from an ambiguous one.
     */
    fun rewrite(
        content: String,
        moves: List<PathMove>,
        pathsBefore: Collection<String>,
        pathsAfter: Collection<String>
    ): Rewritten? {
        if (moves.isEmpty()) return null
        val resolver = Resolver(moves, pathsBefore, pathsAfter)
        var links = 0
        var fence: String? = null
        val lines = content.split("\n").map { line ->
            val fenceMatch = LinkExtractor.FENCE.find(line)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                fence = if (fence == null) marker else if (fence == marker) null else fence
                return@map line
            }
            if (fence != null) return@map line
            val (rewritten, count) = rewriteLine(line, resolver)
            links += count
            rewritten
        }
        return if (links == 0) null else Rewritten(lines.joinToString("\n"), links)
    }

    /** The paths to [moves] the other way round: what Undo applies to a note changed since the move. */
    fun reversed(moves: List<PathMove>): List<PathMove> = moves.map { PathMove(from = it.to, to = it.from) }

    private fun rewriteLine(line: String, resolver: Resolver): Pair<String, Int> {
        // Inline code is masked with spaces of the same length, so positions match the line itself.
        val masked = LinkExtractor.INLINE_CODE.replace(line) { " ".repeat(it.value.length) }
        val edits = mutableListOf<Pair<IntRange, String>>()
        LinkExtractor.WIKI.findAll(masked).forEach { match ->
            val group = match.groups[2] ?: return@forEach
            resolver.wikiTarget(group.value)?.let { edits += group.range to it }
        }
        LinkExtractor.MARKDOWN.findAll(masked).forEach { match ->
            val group = match.groups[1] ?: return@forEach
            resolver.markdownTarget(group.value)?.let { edits += group.range to it }
        }
        if (edits.isEmpty()) return line to 0
        val out = StringBuilder()
        var at = 0
        var count = 0
        for ((range, text) in edits.sortedBy { it.first.first }) {
            if (range.first < at) continue // overlapping matches: the first one wins
            out.append(line, at, range.first).append(text)
            at = range.last + 1
            count++
        }
        out.append(line, at, line.length)
        return out.toString() to count
    }

    private class Resolver(
        private val moves: List<PathMove>,
        private val pathsBefore: Collection<String>,
        private val pathsAfter: Collection<String>
    ) {
        private val movedFrom = moves.associateBy { it.from }

        /** A wiki target's new text (its surrounding spaces kept), or null when it stays. */
        fun wikiTarget(raw: String): String? {
            val target = raw.trim()
            if (target.isEmpty()) return null
            val newTarget = newTarget(target) ?: return null
            return raw.substring(0, raw.indexOf(target)) + newTarget + raw.substring(raw.indexOf(target) + target.length)
        }

        /** A markdown link's new target, encoded as a link target must be, or null when it stays. */
        fun markdownTarget(raw: String): String? {
            val decoded = LinkExtractor.decode(raw)
            if (decoded.contains("://") || decoded.startsWith("../")) return null
            val target = decoded.removePrefix("./")
            val newTarget = newTarget(target) ?: return null
            return encode(newTarget)
        }

        private fun newTarget(target: String): String? {
            val clean = target.replace('\\', '/').trimStart('/')
            val before = matches(clean, pathsBefore)
            val moved = before.singleOrNull()?.let(movedFrom::get) ?: return null
            if (matches(clean, pathsAfter) == listOf(moved.to)) return null // it still finds the file alone
            val writtenWithMd = clean.endsWith(".md", ignoreCase = true)
            val bare = !clean.contains('/')
            if (bare) {
                val newName = moved.to.substringAfterLast('/')
                val newBare = if (writtenWithMd || !newName.endsWith(".md")) newName else newName.removeSuffix(".md")
                if (matches(newBare, pathsAfter) == listOf(moved.to)) return newBare
            }
            return if (writtenWithMd || !moved.to.endsWith(".md")) moved.to else moved.to.removeSuffix(".md")
        }

        /** The files [target] finds among [paths], as the reader resolves it: by name, then by path suffix. */
        private fun matches(target: String, paths: Collection<String>): List<String> {
            val key = LinkExtractor.keyOf(target)
            return paths.filter { LinkExtractor.keyOfPath(it) == key && LinkRepository.pointsAt(target, it) }
        }

        /** Spaces and parentheses would end a markdown link: they are written encoded. */
        private fun encode(path: String): String =
            path.replace("%", "%25").replace(" ", "%20").replace("(", "%28").replace(")", "%29")
    }
}
