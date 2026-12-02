package cloud.wafflecommons.pixelbrainreader.data.vault

/**
 * Surgical frontmatter edits: one key's line changes and every other byte of the note stays as it
 * was written. Re-serializing the whole block through a YAML library rewrites quoting, list style and
 * key order — the vault's own linter and canonical mutator own those, so the app never does it to an
 * existing note.
 *
 * Only top-level `key: value` lines are handled. A key whose value continues on indented lines (a
 * block list) is replaced together with those lines.
 */
object FrontmatterLines {

    /** One item of a list key: [line] as written (without `\r`), [value] as [getList] reads it. */
    data class ListItem(val line: String, val value: String)

    private val KEY_LINE = Regex("""^([A-Za-z0-9_-]+)\s*:(.*)$""")
    private val INLINE_LIST = Regex("""^\[(.*)]$""")

    /** Line indices of the opening and closing `---`, or null when the note has no frontmatter. */
    private data class Block(val open: Int, val close: Int)

    private fun locate(lines: List<String>): Block? {
        var i = 0
        while (i < lines.size && lines[i].isBlank()) i++
        if (i >= lines.size || lines[i].trimEnd() != "---") return null
        val close = (i + 1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" } ?: return null
        if (close == i + 1) {
            // Legacy "hollow" block (`---\n---\n<yaml>\n---`): the real one follows.
            val realClose = (close + 1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" }
            if (realClose != null && looksLikeYaml(lines.subList(close + 1, realClose))) return Block(close, realClose)
            return null
        }
        // A leading `---` thematic break is not frontmatter.
        return if (looksLikeYaml(lines.subList(i + 1, close))) Block(i, close) else null
    }

    private fun looksLikeYaml(block: List<String>): Boolean {
        val first = block.map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return false
        return KEY_LINE.matches(first)
    }

    /** True when [content] opens with a frontmatter block. */
    fun hasFrontmatter(content: String): Boolean = locate(content.split("\n")) != null

    /** The index of [content]'s first line (split on `\n`) after its frontmatter block; 0 without one. */
    fun bodyStart(content: String): Int = locate(content.split("\n"))?.let { it.close + 1 } ?: 0

    /** The top-level keys of the frontmatter, in order. */
    fun keys(content: String): List<String> {
        val lines = content.split("\n")
        val block = locate(lines) ?: return emptyList()
        return (block.open + 1 until block.close).mapNotNull { idx ->
            if (lines[idx].startsWith(" ") || lines[idx].startsWith("\t")) null
            else KEY_LINE.find(lines[idx].trimEnd('\r'))?.groupValues?.get(1)
        }
    }

    /** The scalar value of [key], without its quotes; null when absent. */
    fun get(content: String, key: String): String? {
        val lines = content.split("\n")
        val block = locate(lines) ?: return null
        val idx = keyLine(lines, block, key) ?: return null
        return unquote(KEY_LINE.find(lines[idx].trimEnd('\r'))!!.groupValues[2].trim())
    }

    /** The list value of [key] (inline `[a, b]` or a block list); empty when absent. */
    fun getList(content: String, key: String): List<String> {
        val lines = content.split("\n")
        val block = locate(lines) ?: return emptyList()
        val idx = keyLine(lines, block, key) ?: return emptyList()
        val inline = KEY_LINE.find(lines[idx].trimEnd('\r'))!!.groupValues[2].trim()
        INLINE_LIST.find(inline)?.let { match ->
            return splitInline(match.groupValues[1]).map { unquote(it.trim()) }.filter { it.isNotEmpty() }
        }
        if (inline.isNotEmpty()) return listOf(unquote(inline))
        return continuation(lines, block, idx)
            .map { lines[it].trim() }
            .filter { it.startsWith("- ") || it == "-" }
            .map { unquote(it.removePrefix("-").trim()) }
            .filter { it.isNotEmpty() }
    }

    /**
     * Sets [key] to the raw YAML [rawValue]. An existing line is replaced in place (with its
     * indented continuation lines); a missing standard key goes to its R1 position, any other key
     * before the closing `---`. A note without frontmatter gets a block holding just this key.
     */
    fun set(content: String, key: String, rawValue: String): String {
        val lines = content.split("\n").toMutableList()
        val newLine = "$key: $rawValue"
        val block = locate(lines)
            ?: return "---\n$newLine\n---\n" + content.trimStart('\n')
        val idx = keyLine(lines, block, key)
        if (idx != null) {
            val cont = continuation(lines, block, idx)
            val crlf = lines[idx].endsWith("\r")
            cont.reversed().forEach { lines.removeAt(it) }
            lines[idx] = if (crlf) "$newLine\r" else newLine
            return lines.joinToString("\n")
        }
        lines.add(insertionIndex(lines, block, key), newLine)
        return lines.joinToString("\n")
    }

    /** Sets [key] to a block list (`[]` when empty), the vault's list style. */
    fun setList(content: String, key: String, values: List<String>): String {
        if (values.isEmpty()) return set(content, key, "[]")
        val marker = "\u0000list"
        return set(content, key, marker).replace("$key: $marker", "$key:\n" + values.joinToString("\n") { "  - $it" })
    }

    /**
     * [key]'s list items in order: a block list's item lines kept as written; an inline list's or a
     * scalar's values as new lines `"  - " + VaultSchema.doubleQuoted(value)`. Blank values left out;
     * empty when the key is absent or empty (`key:`, `key: []`, `key: ''`).
     */
    fun listItems(content: String, key: String): List<ListItem> {
        val lines = content.split("\n")
        val block = locate(lines) ?: return emptyList()
        val idx = keyLine(lines, block, key) ?: return emptyList()
        val inline = KEY_LINE.find(lines[idx].trimEnd('\r'))!!.groupValues[2].trim()
        INLINE_LIST.find(inline)?.let { match ->
            return splitInline(match.groupValues[1]).map { unquote(it.trim()) }.filter { it.isNotEmpty() }.map(::newItem)
        }
        if (inline.isNotEmpty()) return listOfNotNull(unquote(inline).takeIf { it.isNotEmpty() }?.let(::newItem))
        return continuation(lines, block, idx)
            .map { lines[it].trimEnd('\r') }
            .filter { line -> line.trim().let { it.startsWith("- ") || it == "-" } }
            .map { line -> ListItem(line, unquote(line.trim().removePrefix("-").trim())) }
            .filter { it.value.isNotEmpty() }
    }

    private fun newItem(value: String): ListItem = ListItem("  - " + VaultSchema.doubleQuoted(value), value)

    /**
     * [key] as a block list of [lines] written verbatim (`key: []` when empty), in the key's place
     * (a missing key goes where [set] puts it). A key line ending in `\r` gives `\r\n` between the
     * written lines.
     */
    fun setListLines(content: String, key: String, lines: List<String>): String {
        if (lines.isEmpty()) return set(content, key, "[]")
        val marker = "\u0000list"
        val keyed = set(content, key, marker)
        val written = "$key: $marker"
        // The `\r` that followed the key's line stays after the marker and ends the last item's line.
        val sep = if (keyed.contains(written + "\r")) "\r\n" else "\n"
        return keyed.replace(written, "$key:" + sep + lines.joinToString(sep))
    }

    /** Removes [key] (and its continuation lines); unchanged when absent. */
    fun remove(content: String, key: String): String {
        val lines = content.split("\n").toMutableList()
        val block = locate(lines) ?: return content
        val idx = keyLine(lines, block, key) ?: return content
        (continuation(lines, block, idx) + idx).sortedDescending().forEach { lines.removeAt(it) }
        return lines.joinToString("\n")
    }

    private fun keyLine(lines: List<String>, block: Block, key: String): Int? =
        (block.open + 1 until block.close).firstOrNull { idx ->
            val line = lines[idx]
            !line.startsWith(" ") && !line.startsWith("\t") &&
                KEY_LINE.find(line.trimEnd('\r'))?.groupValues?.get(1) == key
        }

    /** Indented (or list-item) lines that belong to the key on line [idx]. */
    private fun continuation(lines: List<String>, block: Block, idx: Int): List<Int> {
        val out = mutableListOf<Int>()
        var k = idx + 1
        while (k < block.close) {
            val line = lines[k]
            val belongs = line.startsWith(" ") || line.startsWith("\t") || line.trimStart().startsWith("- ")
            if (!belongs || line.isBlank()) break
            out += k
            k++
        }
        return out
    }

    private fun insertionIndex(lines: List<String>, block: Block, key: String): Int {
        val order = VaultSchema.STANDARD_KEYS.indexOf(key)
        if (order < 0) return block.close
        // After the last present standard key that comes before [key] in R1 order…
        val before = VaultSchema.STANDARD_KEYS.take(order).mapNotNull { keyLine(lines, block, it) }.maxOrNull()
        if (before != null) {
            val cont = continuation(lines, block, before)
            return (cont.lastOrNull() ?: before) + 1
        }
        // …or before the first present standard key that comes after it.
        val after = VaultSchema.STANDARD_KEYS.drop(order + 1).mapNotNull { keyLine(lines, block, it) }.minOrNull()
        return after ?: block.close
    }

    /**
     * An inline list's items (13.4): split on the commas outside quotes. A quote opens only at an
     * item's start (after spaces), so an apostrophe inside a word is no quote; inside `"…"` a
     * backslash and the character after it are one unit, inside `'…'` a doubled `''` is one; an
     * unclosed quote runs to the end.
     */
    private fun splitInline(inner: String): List<String> {
        val items = mutableListOf<String>()
        val item = StringBuilder()
        var quote: Char? = null
        var atStart = true
        var i = 0
        while (i < inner.length) {
            val ch = inner[i]
            when (quote) {
                '"' -> {
                    item.append(ch)
                    if (ch == '\\' && i + 1 < inner.length) {
                        item.append(inner[i + 1])
                        i++
                    } else if (ch == '"') {
                        quote = null
                    }
                }
                '\'' -> {
                    item.append(ch)
                    if (ch == '\'') {
                        if (i + 1 < inner.length && inner[i + 1] == '\'') {
                            item.append('\'')
                            i++
                        } else {
                            quote = null
                        }
                    }
                }
                else -> if (ch == ',') {
                    items += item.toString()
                    item.setLength(0)
                    atStart = true
                } else {
                    if (atStart && (ch == '"' || ch == '\'')) quote = ch
                    if (!ch.isWhitespace()) atStart = false
                    item.append(ch)
                }
            }
            i++
        }
        items += item.toString()
        return items
    }

    private fun unquote(raw: String): String {
        val value = raw.trim()
        if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        }
        if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length - 1).replace("''", "'")
        }
        return value
    }
}
