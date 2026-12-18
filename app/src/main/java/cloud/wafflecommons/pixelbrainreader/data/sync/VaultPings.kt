package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One thing the desktop left the owner on GitHub (15.0's VP): one of the sync digest's three events. */
data class PingItem(val root: String, val kind: Kind, val text: String) {
    enum class Kind { LINE, REPORT, PICKED_UP }

    /** What a look remembers it announced. */
    val key: String get() = listOf(root, kind.name, text).joinToString(KEY_SEPARATOR)

    private companion object {
        const val KEY_SEPARATOR = "\u001F"
    }
}

/**
 * The notice a look posts: its [name] (all a hidden lock screen shows), its [title], one line of [text],
 * the item [lines] it lists, the [more] items it leaves out, the [held] line counting what screen-share
 * safe hides, all [count] items.
 */
data class PingNotice(
    val name: String,
    val title: String,
    val text: String,
    val lines: List<String>,
    val more: Int,
    val held: String?,
    val count: Int
) {
    /** The expanded notice: the items listed, "+N more" of them, then what screen-share safe hides. */
    val bigLines: List<String> get() = lines + listOfNotNull(more.takeIf { it > 0 }?.let { "+$it more" }, held)
}

/** What the vault pings keep on the device (15.0's VP), never in the vault. */
data class PingState(
    /** The items the notice announced, by [PingItem.key]. */
    val announced: Set<String> = emptySet(),
    /** "<HEAD>|<tracked head>" when last read: while neither moves, there is nothing to read again. */
    val signature: String = "",
    val lastLookAt: Long = 0L,
    val lastLookFailed: Boolean = false,
    /** Minutes from the newest commit a look fetched to its notice, the newest last. */
    val delays: List<Long> = emptyList()
)

/**
 * The vault pings' rules (15.0's VP, the owner's answers of 2026-11-27 and 2026-12-18), pure: the sync
 * digest's three events as items, the one notice that lists them, and the measured delays the push
 * question waits on.
 */
object VaultPings {

    /** The notice's name on the phone, where everything waiting came from elsewhere: the desktops. */
    const val TITLE = "From the desktop"

    /** Its name on a read-only device, where the phone's own pushes wait too. */
    const val READ_ONLY_TITLE = "New on GitHub"

    /** The lines a notice lists, the screen-share safe count included, before "+N more". */
    const val MAX_LINES = 5

    /** The delays kept, the oldest dropped first. */
    const val MAX_DELAYS = 30

    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    fun items(news: List<ProjectNews>): List<PingItem> = news.flatMap { n ->
        n.myLines.map { PingItem(n.root, PingItem.Kind.LINE, it) } +
            n.reports.map { PingItem(n.root, PingItem.Kind.REPORT, it) } +
            n.pickedUp.map { PingItem(n.root, PingItem.Kind.PICKED_UP, it) }
    }

    fun name(readOnly: Boolean): String = if (readOnly) READ_ONLY_TITLE else TITLE

    /** The items no look announced yet. */
    fun fresh(items: List<PingItem>, announced: Set<String>): List<PingItem> = items.filter { it.key !in announced }

    /**
     * The notice, named [name], for every item still waiting, in the sync digest's words, each with its
     * project. A project [hidden] says (screen-share safe) keeps its text out: its items count in one
     * line, which is never left out. "+N more" counts items, never lines.
     */
    fun notice(items: List<PingItem>, name: String = TITLE, hidden: (String) -> Boolean): PingNotice? {
        if (items.isEmpty()) return null
        val (shown, kept) = items.partition { !hidden(it.root) }
        val held = kept.size.takeIf { it > 0 }?.let { "$it hidden by screen-share safe" }
        val listed = shown.take(if (held != null) MAX_LINES - 1 else MAX_LINES).map(::line)
        val title = if (items.size == 1) name else "$name · ${items.size} new"
        // The collapsed line: the first item listed, else the hidden count, and the items it leaves out.
        val first = listed.firstOrNull() ?: held.orEmpty()
        val rest = items.size - if (listed.isNotEmpty()) 1 else kept.size
        val text = if (rest > 0) "$first · +$rest more" else first
        return PingNotice(name, title, text, listed, shown.size - listed.size, held, items.size)
    }

    /** "☐ Send the notes · App", "📄 Audit · App", "✓ Picked up: Ship it · App". */
    fun line(item: PingItem): String {
        val project = projectDisplayName(item.root.substringAfterLast('/'))
        return when (item.kind) {
            PingItem.Kind.LINE -> "☐ ${item.text} · $project"
            PingItem.Kind.REPORT -> "📄 ${item.text.substringAfterLast('/').removeSuffix(".md")} · $project"
            PingItem.Kind.PICKED_UP -> "✓ Picked up: ${item.text} · $project"
        }
    }

    /** [delays] with [minutes] added last, the oldest dropped past [MAX_DELAYS]; a clock ahead counts 0. */
    fun withDelay(delays: List<Long>, minutes: Long): List<Long> = (delays + minutes.coerceAtLeast(0)).takeLast(MAX_DELAYS)

    /** The median of [delays] (the lower middle of an even count), or null without any. */
    fun median(delays: List<Long>): Long? = delays.sorted().takeIf { it.isNotEmpty() }?.let { it[(it.size - 1) / 2] }

    /** Settings › Reminders' line: when the last look was, and how long the pings took. */
    fun statusLine(state: PingState, now: Long, zone: ZoneId): String {
        if (state.lastLookAt <= 0L) return "No look at GitHub yet."
        val at = Instant.ofEpochMilli(state.lastLookAt).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val whenText = if (at.toLocalDate() == today) "at ${at.format(TIME)}" else "on ${at.format(DAY)} at ${at.format(TIME)}"
        val look = if (state.lastLookFailed) "The last look, $whenText, couldn't reach GitHub." else "Last look $whenText."
        val median = median(state.delays) ?: return look
        val count = state.delays.size
        val pings = if (count == 1) "1 ping" else "$count pings"
        return "$look $pings so far, a median of ${minutes(median)} after the desktop's commit."
    }

    private fun minutes(total: Long): String = when {
        total < 1 -> "less than a minute"
        total < 60 -> "$total min"
        total % 60 == 0L -> "${total / 60} h"
        else -> "${total / 60} h " + String.format(Locale.ROOT, "%02d", total % 60)
    }
}
