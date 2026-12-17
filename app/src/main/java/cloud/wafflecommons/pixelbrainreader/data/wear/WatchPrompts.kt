package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchLimits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

/**
 * One prompt as the phone keeps it (14.1, WO7): what travels to the watch ([prompt]) and what stays
 * on the phone ([extras]: Focus done's notes, the check-in's day and id), which an answer needs.
 */
@Serializable
data class KeptPrompt(val prompt: WatchPrompt, val extras: Map<String, String> = emptyMap())

/**
 * The prompts this phone keeps for the watch, pure (14.1, WO7): each poster puts its prompt as it
 * posts, moves it on, or takes it away; an answer reads it. One of a kind the phone posts once at a
 * time (one notification id: the vault reminder, chores, the check-in, Focus done, "Still playing?")
 * replaces the one before; a meeting's and a 1:1's sit side by side, one per meeting, as on the phone.
 */
object WatchPromptList {

    /** Far more than a day's prompts at once; the oldest goes first. */
    const val MAX_KEPT = 16

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val serializer = ListSerializer(KeptPrompt.serializer())

    /** The kinds the phone posts under one notification id: a new one replaces the old. */
    private val ONE_AT_A_TIME = setOf(
        WatchPromptKinds.CHECK_IN, WatchPromptKinds.STILL_PLAYING, WatchPromptKinds.FOCUS_DONE,
        WatchPromptKinds.VAULT, WatchPromptKinds.CHORES
    )

    /** What [raw] holds; anything unreadable reads as none (the watch then shows the phone's copies' absence, never a stale one). */
    fun decode(raw: String?): List<KeptPrompt> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            json.decodeFromString(serializer, raw)
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
    }

    fun encode(list: List<KeptPrompt>): String = json.encodeToString(serializer, list)

    /**
     * How long an ended prompt is still kept: an answer tapped before its end counts even when it
     * reaches the phone later (Q55), a phone away for a night included.
     */
    const val ANSWER_GRACE_MS = 24 * 60 * 60 * 1000L

    /**
     * [list] with [kept] at its end: same id or (for a kind posted once at a time) same kind replaced,
     * the ones ended more than [ANSWER_GRACE_MS] ago gone.
     */
    fun put(list: List<KeptPrompt>, kept: KeptPrompt, now: Long): List<KeptPrompt> {
        val kind = kept.prompt.kind
        val others = live(list, now - ANSWER_GRACE_MS)
            .filterNot { it.prompt.id == kept.prompt.id || (kind in ONE_AT_A_TIME && it.prompt.kind == kind) }
        return (others + kept).takeLast(MAX_KEPT)
    }

    fun remove(list: List<KeptPrompt>, id: String): List<KeptPrompt> = list.filterNot { it.prompt.id == id }

    fun removeKind(list: List<KeptPrompt>, kind: String): List<KeptPrompt> = list.filterNot { it.prompt.kind == kind }

    /** The ones still asked at [now]: no end, or an end after it. */
    fun live(list: List<KeptPrompt>, now: Long): List<KeptPrompt> = list.filter { (it.prompt.endsAt ?: Long.MAX_VALUE) > now }

    /** The phone's next midnight after [now], in [zone]: when a day's prompt stops being asked (Q55). */
    fun midnightAfter(now: Long, zone: ZoneId): Long =
        java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** A day's key in a prompt's id (`checkin:2026-12-17`). */
    fun dayKey(day: LocalDate): String = day.toString()
}

/**
 * What a watch said in its last hello (14.1, WO7), per watch: its app's version and whether it may
 * post notifications. Kept on the phone ([WatchBridgeStore]), never sent anywhere.
 */
data class WatchHelloRecord(val node: String, val versionCode: Long, val notifications: Boolean, val at: Long)

/** The hellos as the phone keeps them, pure: one `node|version|0 or 1|millis` line per watch. */
object WatchHelloRecords {

    /** A paired watch or two, and the ones before them. */
    const val MAX_WATCHES = 4

    fun parse(raw: String?): List<WatchHelloRecord> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size != 4 || parts[0].isEmpty()) return@mapNotNull null
            val version = parts[1].toLongOrNull() ?: return@mapNotNull null
            val at = parts[3].toLongOrNull() ?: return@mapNotNull null
            WatchHelloRecord(parts[0], version, parts[2] == "1", at)
        }
    }

    fun encode(records: List<WatchHelloRecord>): String =
        records.joinToString("\n") { "${it.node}|${it.versionCode}|${if (it.notifications) 1 else 0}|${it.at}" }

    /** [raw] with [record] replacing its watch's line, the most recent [MAX_WATCHES] kept; a node id that would split a line is not kept. */
    fun put(raw: String?, record: WatchHelloRecord): String {
        if (record.node.any { it == '|' || it == '\n' || it == '\r' }) return raw.orEmpty()
        val others = parse(raw).filterNot { it.node == record.node }
        return encode((others + record).takeLast(MAX_WATCHES))
    }
}

/**
 * The rules of the watch's own notifications (14.1, WO7), pure.
 *
 * Q58: the phone keeps its copy off the wrist while a watch runs the 14.1 app with its notifications
 * allowed, as its last hello said ([watchPosts]); a hello older than [HELLO_KEPT_MS] no longer counts
 * (an app removed, a watch unpaired: the phone's copies bridge again). Q57: a meeting's prep and a
 * 1:1 show on the watch only where its Work glance would ([shows]). The state carries the live ones,
 * newest first, at most [WatchLimits.PROMPTS] and [WatchLimits.PROMPT_BYTES], each cut to its caps.
 */
object WatchPromptRules {

    /** A watch says hello at each app start and each time the phone comes back within reach: a month without is a watch gone. */
    const val HELLO_KEPT_MS = 30L * 24 * 3_600_000L

    fun watchPosts(hellos: List<WatchHelloRecord>, now: Long): Boolean = hellos.any {
        it.notifications && it.versionCode >= BridgeVersions.V14_1 && now - it.at <= HELLO_KEPT_MS
    }

    /** Whether the watch shows a prompt of [kind] under [visibility]: a meeting's and a 1:1's under the Work glance's rule. */
    fun shows(kind: String, visibility: Visibility): Boolean = when (kind) {
        WatchPromptKinds.MEETING_PREP, WatchPromptKinds.ONE_ON_ONE -> !visibility.workContextHidden
        else -> true
    }

    /** What the state carries: the live prompts the watch may show, newest first, cut to their caps and to the budget. */
    fun forState(kept: List<KeptPrompt>, visibility: Visibility, now: Long): List<WatchPrompt> {
        val chosen = mutableListOf<WatchPrompt>()
        var bytes = 0
        val empty = BridgeCodec.encode(WatchState()).size
        for (prompt in WatchPromptList.live(kept, now).map { it.prompt }.filter { shows(it.kind, visibility) }.asReversed()) {
            if (chosen.size == WatchLimits.PROMPTS) break
            val clean = clean(prompt) ?: continue
            val size = BridgeCodec.encode(WatchState(prompts = listOf(clean))).size - empty
            if (bytes + size > WatchLimits.PROMPT_BYTES) continue
            bytes += size
            chosen += clean
        }
        return chosen
    }

    /** [prompt] within its caps; null when nothing of it can be shown (no id, no step). */
    fun clean(prompt: WatchPrompt): WatchPrompt? {
        if (prompt.id.isBlank() || prompt.id.length > WatchActions.MAX_REF || prompt.steps.isEmpty()) return null
        val steps = prompt.steps.take(WatchLimits.PROMPT_STEPS).map { step ->
            WatchPromptStep(
                key = step.key.take(WatchLimits.CHOICE_KEY),
                title = BridgeText.line(step.title),
                text = BridgeText.line(step.text, WatchLimits.PROMPT_TEXT),
                lines = step.lines.map { BridgeText.line(it) }.filter { it.isNotEmpty() }.take(WatchLimits.PROMPT_LINES),
                choices = step.choices
                    .filter { it.key.isNotEmpty() && it.key.length <= WatchLimits.CHOICE_KEY && it.ref.length <= WatchActions.MAX_KEY }
                    .map { WatchChoice(it.key, BridgeText.line(it.label, WatchLimits.CHOICE_LABEL), it.sends, it.ref) }
                    .take(WatchLimits.PROMPT_CHOICES)
            )
        }
        return prompt.copy(kind = prompt.kind.take(WatchActions.MAX_KEY), steps = steps)
    }
}
