package cloud.wafflecommons.pixelbrainreader.wear.notify

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoiceSends
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * One of the watch's own notifications (14.1, WO7; W9): a prompt's step as the watch shows it, every
 * word written by the phone. [tag] is the prompt's id (one notification each); [after] is the answer an
 * answer to this step names (the check-in's face, answered here and maybe still waiting); [hasNext]
 * says the watch walks on to another step once this one is answered.
 */
data class Notice(
    val tag: String,
    val kind: String,
    val step: String,
    val title: String,
    val text: String,
    val lines: List<String>,
    val choices: List<WatchChoice>,
    val postedAt: Long,
    val endsAt: Long?,
    val after: String?,
    val hasNext: Boolean
) {
    /** What the posted notification carries to tell whether it changed: an update is posted only then. */
    val signature: Int get() = hashCode()
}

/** The watch's channels: the check-in, "Still playing?" (it vibrates, Q56), Focus done and the reminders. */
enum class NoticeChannel(val id: String) {
    CHECK_IN("checkin"),
    STILL_PLAYING("still_playing"),
    FOCUS_DONE("focus_done"),
    REMINDERS("reminders");

    companion object {
        /** A kind this version doesn't know is a reminder: the phone writes its words. */
        fun of(kind: String): NoticeChannel = when (kind) {
            WatchPromptKinds.CHECK_IN -> CHECK_IN
            WatchPromptKinds.STILL_PLAYING -> STILL_PLAYING
            WatchPromptKinds.FOCUS_DONE -> FOCUS_DONE
            else -> REMINDERS
        }
    }
}

/**
 * What the watch did with the phone's prompts, kept until each leaves the phone's state: [handled], the
 * ones cleared or answered here, shown no more; [answered], a step answered here with the answer's id
 * (the check-in's face), so the next step shows at once, the phone near or not.
 */
data class NoticeMemory(
    val handled: Set<String> = emptySet(),
    val answered: Map<String, Answered> = emptyMap()
) {
    data class Answered(val step: String, val action: String)

    fun handle(tag: String): NoticeMemory = copy(handled = handled + tag, answered = answered - tag)

    /**
     * Whether [notice]'s step was already acted on here: its prompt cleared or answered, or this very
     * step answered. Android may deliver a tap or a clear twice (a swipe sent its clear twice on the
     * emulator), and a second answer to one step would name the wrong one.
     */
    fun took(notice: Notice): Boolean = notice.tag in handled || answered[notice.tag]?.step == notice.step

    fun answer(tag: String, step: String, action: String): NoticeMemory = copy(answered = answered + (tag to Answered(step, action)))

    /** Only the prompts the phone still lists ([ids]): what it dropped is forgotten. */
    fun prunedTo(ids: Set<String>): NoticeMemory = NoticeMemory(handled.filterTo(LinkedHashSet()) { it in ids }, answered.filterKeys { it in ids })

    companion object {
        private const val VERSION = 1

        /** `{"v":1,"handled":[…],"answered":{"<tag>":{"step":…,"action":…}}}`, the outbox file's way (no compiler plugin on the watch). */
        fun encode(memory: NoticeMemory): String = buildJsonObject {
            put("v", VERSION)
            put("handled", buildJsonArray { memory.handled.forEach { add(JsonPrimitive(it)) } })
            put("answered", buildJsonObject {
                memory.answered.forEach { (tag, answered) ->
                    put(tag, buildJsonObject {
                        put("step", answered.step)
                        put("action", answered.action)
                    })
                }
            })
        }.toString()

        /** What [raw] holds; anything unreadable reads as nothing done here (a prompt shows again, never lost). */
        fun decode(raw: String?): NoticeMemory {
            if (raw.isNullOrEmpty()) return NoticeMemory()
            val root = try {
                Json.parseToJsonElement(raw) as? JsonObject
            } catch (e: SerializationException) {
                null
            } ?: return NoticeMemory()
            if ((root["v"] as? JsonPrimitive)?.intOrNull != VERSION) return NoticeMemory()
            val handled = (root["handled"] as? JsonArray).orEmpty()
                .mapNotNullTo(LinkedHashSet()) { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            val answered = (root["answered"] as? JsonObject).orEmpty().mapNotNull { (tag, value) ->
                val entry = value as? JsonObject ?: return@mapNotNull null
                val step = (entry["step"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                val action = (entry["action"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                tag to Answered(step, action)
            }.toMap()
            return NoticeMemory(handled, answered)
        }
    }
}

/**
 * The phone's prompts as the watch posts them (14.1, WO7), pure: only a 14.1 phone's (an older one sends
 * none and its notifications bridge), each until its end, none cleared or answered here. The check-in
 * walks on once its face is answered here, before the phone has it (Q54); a habit the chores reminder
 * offers goes once done, with the taps still waiting applied (the habit ticked from the wrist).
 */
object WatchNotices {

    fun of(state: WatchState?, pending: List<WatchAction>, memory: NoticeMemory, now: Long): List<Notice> {
        if (state == null || state.readOnly || state.phoneVersionCode < BridgeVersions.V14_1) return emptyList()
        val habits = PendingView.of(state, pending).state.habits.items
        return state.prompts.mapNotNull { prompt ->
            if (prompt.id in memory.handled) return@mapNotNull null
            if (prompt.endsAt?.let { it <= now } == true) return@mapNotNull null
            val first = prompt.steps.firstOrNull() ?: return@mapNotNull null
            // Answered here and not yet moved on by the phone: the next step; moved on, the phone's own.
            val local = memory.answered[prompt.id]?.takeIf { it.step == first.key }
            val index = if (local != null) 1 else 0
            val step = prompt.steps.getOrNull(index) ?: return@mapNotNull null
            val choices = step.choices.filterNot { choice ->
                choice.sends == WatchChoiceSends.HABIT && habits.any { it.id == choice.ref && it.done }
            }
            Notice(
                tag = prompt.id,
                kind = prompt.kind,
                step = step.key,
                title = step.title,
                text = step.text,
                lines = step.lines,
                choices = choices,
                postedAt = prompt.postedAt,
                endsAt = prompt.endsAt,
                after = local?.action,
                hasNext = index + 1 < prompt.steps.size
            )
        }
    }
}

/**
 * A notification's tap as the phone takes it (14.1, WO7), pure: a choice that has a 14.0 kind sends that
 * kind (Keep playing, Stop, a habit ticked), any other the `prompt` kind; a clear, the `prompt` kind
 * without a choice. And what the watch remembers of it.
 */
object NoticeActions {

    /** What tapping [choice] on [notice] sends, as [id] at [at]; null for a choice that can't go (no session, a kind this version doesn't know). */
    fun choice(notice: Notice, choice: WatchChoice, id: String, at: Long): WatchAction? = when (choice.sends) {
        "" -> WatchAction.Prompt(id, at, prompt = notice.tag, step = notice.step, choice = choice.key, after = notice.after)
        WatchChoiceSends.KEEP_PLAYING -> choice.ref.toLongOrNull()?.takeIf { it > 0L }?.let { WatchAction.KeepPlaying(id, at, startedAt = it) }
        WatchChoiceSends.GAME_STOP -> choice.ref.toLongOrNull()?.takeIf { it > 0L }?.let { WatchAction.StopGame(id, at, startedAt = it) }
        WatchChoiceSends.HABIT -> choice.ref.takeIf { it.isNotEmpty() }?.let { WatchAction.ToggleHabit(id, at, habitId = it, done = true) }
        else -> null
    }

    /** A clear this close to the notice's end is its own timeout (Android sends it as a swipe), never the owner's. */
    const val TIMEOUT_MARGIN_MS = 5_000L

    /** Whether a clear at [now] is [notice]'s end rather than a swipe: nothing goes to the phone then. */
    fun endedBy(notice: Notice, now: Long): Boolean = notice.endsAt?.let { now >= it - TIMEOUT_MARGIN_MS } == true

    /** What clearing [notice] sends: the phone clears its copy too. */
    fun cleared(notice: Notice, id: String, at: Long): WatchAction =
        WatchAction.Prompt(id, at, prompt = notice.tag, step = notice.step, choice = null, after = notice.after)

    /**
     * [memory] once [choice] went as [action]: a habit's leaves the reminder up (its choice goes once
     * done), a step with another after it walks on, anything else ends the prompt here.
     */
    fun remember(memory: NoticeMemory, notice: Notice, choice: WatchChoice, action: String): NoticeMemory = when {
        choice.sends == WatchChoiceSends.HABIT -> memory
        choice.sends.isEmpty() && notice.hasNext -> memory.answer(notice.tag, notice.step, action)
        else -> memory.handle(notice.tag)
    }
}
