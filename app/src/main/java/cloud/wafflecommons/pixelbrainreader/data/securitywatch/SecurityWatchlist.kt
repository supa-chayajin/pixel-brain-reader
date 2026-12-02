package cloud.wafflecommons.pixelbrainreader.data.securitywatch

/** A package the security watch asks osv.dev about (13.6, WM1): its osv.dev ecosystem, its name, a version or none. */
data class WatchedPackage(val ecosystem: String, val name: String, val version: String? = null)

/** The watchlist as read: its packages, the lines that couldn't be read, and the packages past [SecurityWatchlist.MAX_PACKAGES]. */
data class Watchlist(val packages: List<WatchedPackage>, val unreadable: Int = 0, val overLimit: Int = 0)

/**
 * The security watch's watchlist (13.6, WM1): the vault note [PATH], one package per line,
 * `ecosystem: name`, then a version after a space when one is watched (`Maven: org.example:widget 1.4.2`,
 * `npm: @example/tool 2.0.1`, `PyPI: example-lib`), the ecosystem spelled as osv.dev lists it. The
 * ecosystem ends at the line's first ": " (a colon then a space), so a Maven name keeps its own
 * colon and an ecosystem with a release keeps its own (`Ecosystem:12: name`); the version can't be
 * glued to the name, which may hold `@` or `:` itself. A list marker or backticks around a line are
 * fine. The frontmatter, headings (#), quotes (>), HTML comments and fenced code are not packages:
 * the note explains itself there. An unreadable line is skipped and counted, never fatal. Pure.
 */
object SecurityWatchlist {

    const val PATH = "99_System/Security watchlist.md"

    /** At most this many queries a week; the packages past it are counted, not asked about. */
    const val MAX_PACKAGES = 100

    private const val MAX_ECOSYSTEM = 40
    private const val MAX_NAME = 214
    private const val MAX_VERSION = 64

    fun parse(text: String): Watchlist {
        val packages = LinkedHashSet<WatchedPackage>()
        var unreadable = 0
        var overLimit = 0
        var frontmatter = false
        var fence = false
        var comment = false
        text.lines().forEachIndexed { index, raw ->
            val line = raw.trim()
            when {
                index == 0 && line == "---" -> frontmatter = true
                frontmatter -> if (line == "---") frontmatter = false
                line.startsWith("```") || line.startsWith("~~~") -> fence = !fence
                fence -> Unit
                comment -> if (line.contains("-->")) comment = false
                line.startsWith("<!--") -> if (!line.contains("-->")) comment = true
                line.isEmpty() || line.startsWith("#") || line.startsWith(">") -> Unit
                else -> {
                    val pkg = entry(line)
                    when {
                        pkg == null -> unreadable++
                        pkg in packages -> Unit
                        packages.size >= MAX_PACKAGES -> overLimit++
                        else -> packages += pkg
                    }
                }
            }
        }
        return Watchlist(packages.toList(), unreadable, overLimit)
    }

    /** One line as a package, or null when it can't be read. */
    fun entry(line: String): WatchedPackage? {
        var body = line.trim()
        for (marker in listOf("- ", "* ", "+ ")) {
            if (body.startsWith(marker)) {
                body = body.removePrefix(marker).trim()
                break
            }
        }
        body = body.removeSurrounding("`").trim()
        val cut = body.indexOf(": ")
        if (cut <= 0) return null
        val ecosystem = ecosystemOf(body.substring(0, cut).trim()) ?: return null
        val words = body.substring(cut + 2).split(' ', '\t').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 2) return null
        val name = words[0].takeIf { it.length <= MAX_NAME && it.all(::isNameChar) } ?: return null
        val version = words.getOrNull(1)
        if (version != null && (version.length > MAX_VERSION || !version.all(::isNameChar))) return null
        return WatchedPackage(ecosystem, name, version)
    }

    /**
     * The ecosystem as typed, sent to osv.dev as is (it spells them its own way: the watchlist's
     * explanation lists them); null when it can't be one.
     */
    fun ecosystemOf(typed: String): String? =
        typed.takeIf { it.isNotEmpty() && it.length <= MAX_ECOSYSTEM && it.all { c -> (c.isLetterOrDigit() && c.code < 128) || c in " .-_:" } }

    /** A name's or a version's characters: printable ASCII, no space, nothing Markdown or HTML acts on. */
    private fun isNameChar(c: Char): Boolean = c.code in 33..126 && c !in "<>`\"'|[]#%$\\"
}
