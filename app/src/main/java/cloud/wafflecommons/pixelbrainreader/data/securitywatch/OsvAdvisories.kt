package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate

/** One advisory as the note shows it (13.6, WM1): every text from osv.dev already made safe ([SafeText]). */
data class Advisory(
    val id: String,
    val summary: String,
    val severity: String?,
    /** The affected ranges, "< 1.4.2" or "≥ 2.0.0, < 2.1.1"; or a few affected versions when there is no range. */
    val affected: List<String>,
    val fixed: List<String>,
    val published: LocalDate?
) {
    /** The only link the note carries for it: osv.dev's own https page, built from a checked id. */
    val link: String get() = "https://osv.dev/vulnerability/$id"
}

/** One package's answer: its advisories, or why it couldn't be read. */
sealed interface PackageResult {
    val pkg: WatchedPackage

    /** [skipped]: advisories left out because their id couldn't be checked; [truncated]: more pages than read. */
    data class Found(
        override val pkg: WatchedPackage,
        val advisories: List<Advisory>,
        val skipped: Int = 0,
        val truncated: Boolean = false
    ) : PackageResult

    /** [transient]: no network, a timeout, osv.dev busy (429, 5xx): worth another try. */
    data class Failed(override val pkg: WatchedPackage, val transient: Boolean) : PackageResult
}

/** osv.dev's query API (13.6, WM1), pure: the request's body and its answer, made safe. */
object OsvAdvisories {

    const val QUERY_URL = "https://api.osv.dev/v1/query"

    /** Pages read for one package at most: past them the note says there were more. */
    const val MAX_PAGES = 10

    private const val MAX_SUMMARY = 200
    private const val MAX_RANGES = 6
    private const val MAX_FIXED = 6
    private const val MAX_VERSIONS = 5
    private const val MAX_TOKEN = 2_000

    private val json = Json { ignoreUnknownKeys = true }

    /** The query for [pkg] (its version when one is watched), then the page [pageToken] names. */
    fun body(pkg: WatchedPackage, pageToken: String? = null): String = buildJsonObject {
        putJsonObject("package") {
            put("name", pkg.name)
            put("ecosystem", pkg.ecosystem)
        }
        pkg.version?.let { put("version", it) }
        pageToken?.let { put("page_token", it) }
    }.toString()

    /** One page of the answer: its advisories as osv.dev wrote them, and the next page's token. */
    data class Page(val vulns: List<JsonObject>, val nextPageToken: String?)

    /** Throws when [body] isn't osv.dev's JSON object. */
    fun page(body: String): Page {
        val root = json.parseToJsonElement(body).jsonObject
        val vulns = (root["vulns"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val token = root.string("next_page_token")?.takeIf { it.isNotBlank() && it.length <= MAX_TOKEN }
        return Page(vulns, token)
    }

    /** [vuln] as the note shows it for [pkg]; null when its id can't be checked (then it can't be linked). */
    fun advisory(vuln: JsonObject, pkg: WatchedPackage): Advisory? {
        val id = vuln.string("id")?.takeIf(::isId) ?: return null
        val rawSummary = vuln.string("summary")?.takeIf { it.isNotBlank() }
            ?: vuln.string("details")?.lineSequence()?.firstOrNull { it.isNotBlank() }
            ?: ""
        val affected = affectedOf(vuln, pkg)
        val (ranges, fixed) = versionsOf(affected)
        return Advisory(
            id = id,
            summary = SafeText.oneLine(rawSummary, MAX_SUMMARY),
            severity = severityOf(vuln, affected),
            affected = ranges,
            fixed = fixed,
            published = vuln.string("published")?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        )
    }

    /**
     * osv.dev's ids: GHSA-…, CVE-…, PYSEC-…, GO-…, and a distribution's with a colon (ABC-2022:1801,
     * ABC-SU-2024:13379-1); letters, digits, dots, dashes, underscores and a colon, never "::"
     * (a Dataview field in the link's text). The link's prefix is fixed, so a colon can't change its scheme.
     */
    fun isId(id: String): Boolean =
        id.length in 3..64 && id.first().isAsciiLetterOrDigit() && "::" !in id &&
            id.all { it.isAsciiLetterOrDigit() || it in "._-:" }

    /** The entries of `affected` about [pkg]; all of them when none names it as it was asked. */
    private fun affectedOf(vuln: JsonObject, pkg: WatchedPackage): List<JsonObject> {
        val all = (vuln["affected"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val base = pkg.ecosystem.substringBefore(':')
        val mine = all.filter { entry ->
            val p = entry["package"] as? JsonObject
            p?.string("name").equals(pkg.name, ignoreCase = true) &&
                p?.string("ecosystem")?.substringBefore(':').equals(base, ignoreCase = true)
        }
        return mine.ifEmpty { all }
    }

    /** The database's own word (GitHub's LOW … CRITICAL), else the first CVSS vector; null when none is given. */
    private fun severityOf(vuln: JsonObject, affected: List<JsonObject>): String? {
        val word = (vuln["database_specific"] as? JsonObject)?.string("severity")
            ?: affected.firstNotNullOfOrNull { (it["ecosystem_specific"] as? JsonObject)?.string("severity") }
            ?: affected.firstNotNullOfOrNull { (it["database_specific"] as? JsonObject)?.string("severity") }
        SafeText.word(word)?.let { return it }
        val scored = (vuln["severity"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        return scored.firstNotNullOfOrNull { entry ->
            val vector = SafeText.vector(entry.string("score")) ?: return@firstNotNullOfOrNull null
            listOfNotNull(SafeText.word(entry.string("type")), vector).joinToString(" ")
        }
    }

    /** The affected ranges ("< 1.4.2", "≥ 2.0.0, < 2.1.1") and the fixed versions; a few listed versions when there is no range. */
    private fun versionsOf(affected: List<JsonObject>): Pair<List<String>, List<String>> {
        val ranges = LinkedHashSet<String>()
        val fixed = LinkedHashSet<String>()
        val listed = LinkedHashSet<String>()
        affected.forEach { entry ->
            (entry["ranges"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.forEach { range ->
                // A git range's events are commits, not versions.
                if (range.string("type") == "GIT") return@forEach
                var introduced: String? = null
                (range["events"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.forEach { event ->
                    event.string("introduced")?.let { introduced = SafeText.version(it) }
                    SafeText.version(event.string("fixed"))?.let { version ->
                        fixed += version
                        ranges += span(introduced, "< $version")
                        introduced = null
                    }
                    SafeText.version(event.string("last_affected"))?.let { version ->
                        ranges += span(introduced, "≤ $version")
                        introduced = null
                    }
                }
                introduced?.let { ranges += span(it, null) }
            }
            (entry["versions"] as? JsonArray)?.forEach { element ->
                SafeText.version((element as? JsonPrimitive)?.contentOrNull)?.let { listed += it }
            }
        }
        val affectedLines = if (ranges.isNotEmpty()) {
            ranges.take(MAX_RANGES)
        } else if (listed.isNotEmpty()) {
            val shown = listed.take(MAX_VERSIONS).joinToString(", ")
            listOf(if (listed.size > MAX_VERSIONS) "$shown… (${listed.size} versions)" else shown)
        } else {
            emptyList()
        }
        return affectedLines to fixed.take(MAX_FIXED)
    }

    private fun span(introduced: String?, end: String?): String = when {
        introduced == null || introduced == "0" -> end ?: "toutes les versions"
        end == null -> "≥ $introduced"
        else -> "≥ $introduced, $end"
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}

/**
 * osv.dev's text is untrusted (13.6, WM1): one line, capped, no raw HTML, no link, nothing that
 * Markdown, Obsidian or Dataview would act on (a tag, a comment, an embed, an inline field). Pure.
 */
object SafeText {

    private const val MAX_WORD = 20
    private const val MAX_VECTOR = 120
    private const val MAX_VERSION = 64

    fun oneLine(raw: String, max: Int): String {
        val out = StringBuilder()
        var space = true
        var i = 0
        // By code point: a format character outside the first plane (the U+E0000 tags) goes too.
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val mapped: String? = when {
                Character.isISOControl(cp) || Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> " "
                // Bidi controls, zero-width characters, the invisible tags and a lone surrogate: gone.
                type == Character.FORMAT.toInt() || type == Character.SURROGATE.toInt() -> null
                cp == '<'.code -> "‹"
                cp == '>'.code -> "›"
                cp == '['.code -> "("
                cp == ']'.code -> ")"
                cp == '`'.code -> "'"
                cp == '|'.code -> "/"
                cp == '#'.code -> "＃"
                cp == '%'.code -> "％"
                cp == '$'.code -> "＄"
                else -> String(Character.toChars(cp))
            }
            when (mapped) {
                null -> Unit
                " " -> if (!space) {
                    out.append(' ')
                    space = true
                }
                else -> {
                    out.append(mapped)
                    space = false
                }
            }
        }
        // No link but the advisory's own: a word that is an address goes, a bare host or an e-mail
        // address is defanged ("example(.)org", "name(at)example(.)org"); "::" would be a Dataview field.
        val text = out.toString().trim().split(' ')
            .joinToString(" ") { word -> if (isAddress(word)) "(lien retiré)" else defang(word) }
            .replace("::", ": ")
        return cap(text, max)
    }

    /**
     * A word no reader turns into a link (the app's Linkify, Obsidian's autolinks): a dot between a
     * letter or digit and a label of two letters or more (a host's "example.org", "example.org/x")
     * becomes "(.)", an "@" between two letters or digits "(at)". Versions ("1.4.2") and
     * abbreviations ("e.g.") stay as they are.
     */
    private fun defang(word: String): String {
        if ('.' !in word && '@' !in word) return word
        val out = StringBuilder(word.length + 8)
        for ((index, c) in word.withIndex()) {
            val before = word.getOrNull(index - 1)
            val after = word.getOrNull(index + 1)
            val betweenLabels = before != null && before.isLetterOrDigit()
            when {
                c == '.' && betweenLabels && after != null && after.isLetter() && word.getOrNull(index + 2)?.isLetter() == true -> out.append("(.)")
                c == '@' && betweenLabels && after != null && after.isLetterOrDigit() -> out.append("(at)")
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    /** A short word (a severity, a vector's type): letters, digits, "-" and "_" only, upper case; null otherwise. */
    fun word(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_WORD && it.all { c -> (c.isLetterOrDigit() && c.code < 128) || c in "-_" } }
            ?.uppercase()

    /** A CVSS vector ("CVSS:3.1/AV:N/…"): its own characters only. */
    fun vector(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_VECTOR && it.all { c -> (c.isLetterOrDigit() && c.code < 128) || c in ":/._-+" } }

    /** A version: printable ASCII without spaces or Markdown; null otherwise. */
    fun version(raw: String?): String? =
        raw?.trim()?.takeIf { v -> v.isNotEmpty() && v.length <= MAX_VERSION && v.all { it.code in 33..126 && it !in "<>`\"'|[]#%$\\*" } }

    private fun isAddress(word: String): Boolean {
        val w = word.lowercase()
        return "://" in w || w.startsWith("www.") || "(www." in w || w.startsWith("mailto:") || w.startsWith("(mailto:")
    }

    private fun cap(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
