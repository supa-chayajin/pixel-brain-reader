package cloud.wafflecommons.pixelbrainreader.bridge

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One thing done on the watch (v14, WO2). RFC-010 §4: the phone is the hub, and runs each action
 * through the repositories its widgets and tiles use; the watch never touches git or the vault.
 *
 * Every action carries its own [id] and the moment it was tapped ([at]): the watch can queue its
 * actions while the phone is away and send them in order (W10, WO8), and the phone applies each one
 * once, however often it arrives, and answers it with a [WatchAck].
 *
 * An action may name an earlier one: [MoodDetails] its [LogMood], a stop or a keep its start
 * ([StopFocus.startId], [StopGame.startId], [KeepPlaying.startId]), a prompt's answer the answer to
 * the step before ([Prompt.after]). The watch sends such an action
 * only once the one it names was answered, so naming one the phone's ledger doesn't hold is answered
 * rejected: that one was lost on one side and will never come. The watch drops an action whose named
 * one was answered rejected, read-only or unreadable, which nothing can complete.
 */
@Serializable
sealed interface WatchAction {
    /** Made on the watch, unique per tap (a random UUID; [WatchActions.isValidId]): the phone remembers the ids it applied. */
    val id: String

    /** When it was tapped, epoch milliseconds, read in the phone's zone: a habit ticked at 23:59 counts for that day. */
    val at: Long

    /**
     * A check-in: the face's [score] (1 to 5), then the Mood Meter's part as the phone stores it, each
     * step skippable: the [energy] key (`low`, `medium`, `high`), the [quadrant] key picked when the
     * face and the energy sit between quadrants, the [feelings] words' keys; and the [tags] picked.
     */
    @Serializable
    @SerialName("mood")
    data class LogMood(
        override val id: String,
        override val at: Long,
        val score: Int,
        val energy: String? = null,
        val quadrant: String? = null,
        val feelings: List<String> = emptyList(),
        val tags: List<String> = emptyList()
    ) : WatchAction

    /**
     * The rest of a check-in the watch logged with [LogMood] (the owner's Q33: a face tapped on the
     * Mood tile is saved at once, then the Mood screen asks the rest, each step skippable): [checkIn]
     * is that [LogMood]'s [id], and [score] the face it logged (a check-in whose face was changed on
     * the phone since is left alone). A part left null keeps what the check-in holds; one given
     * replaces it ([feelings] and [tags] whole); an [energy] or a [quadrant] of `""` clears that part
     * (a pick taken back). The screen may send it more than once, each time with all it has.
     *
     * Only an applied [LogMood] can be completed: the watch drops the details of one answered
     * rejected, read-only or unreadable.
     */
    @Serializable
    @SerialName("mood_details")
    data class MoodDetails(
        override val id: String,
        override val at: Long,
        val checkIn: String,
        val energy: String? = null,
        val quadrant: String? = null,
        val feelings: List<String>? = null,
        val tags: List<String>? = null,
        val score: Int? = null
    ) : WatchAction

    /** One of today's tasks ([WatchTask.id]) ticked ([done]) or unticked. */
    @Serializable
    @SerialName("task")
    data class ToggleTask(
        override val id: String,
        override val at: Long,
        val taskId: String,
        val done: Boolean
    ) : WatchAction

    /** One of today's habits ([WatchHabit.id]) ticked ([done]) or unticked; an automatic one is refused. */
    @Serializable
    @SerialName("habit")
    data class ToggleHabit(
        override val id: String,
        override val at: Long,
        val habitId: String,
        val done: Boolean
    ) : WatchAction

    /**
     * A measurable habit's number for the tap's day (14.1, RFC §3): the [value] itself, never a step,
     * so a resend writes the same. Done at its target, as on the Habits screen; a habit without a
     * target, an automatic one or an unknown one is refused. A 14.1 phone's kind ([BridgeVersions]).
     */
    @Serializable
    @SerialName("habit_value")
    data class SetHabitValue(
        override val id: String,
        override val at: Long,
        val habitId: String,
        val value: Double
    ) : WatchAction

    /**
     * The next mode, as the phone's Quick Settings tile cycles them (W11). [from] is the mode the
     * watch showed ([WatchModeKeys]): the next one is taken from it, so an action sent twice lands on
     * the same mode; without it (or with a key the phone doesn't know), from the phone's mode.
     */
    @Serializable
    @SerialName("mode")
    data class CycleMode(
        override val id: String,
        override val at: Long,
        val from: String? = null
    ) : WatchAction

    /**
     * A focus session of [minutes] (the phone offers [WatchSessions.focusMinutes]) from [at], only
     * while none runs: one sent late still ends [minutes] after the tap, and one that would already
     * be over is refused. A stop or a keep names it by this action's [id] ([StopFocus.startId]).
     */
    @Serializable
    @SerialName("focus_start")
    data class StartFocus(
        override val id: String,
        override val at: Long,
        val minutes: Int
    ) : WatchAction

    /**
     * The running focus session ends now, quietly, as the phone's Stop does. The session is named by
     * [startId], the [StartFocus] the watch sent for a session it started itself, else by [startedAt],
     * the start the watch showed ([WatchFocus.startedAt]); a session started since is left running.
     * With neither, whatever runs stops.
     */
    @Serializable
    @SerialName("focus_stop")
    data class StopFocus(
        override val id: String,
        override val at: Long,
        val startedAt: Long? = null,
        val startId: String? = null
    ) : WatchAction

    /**
     * A session on the game played last ([WatchSessions.nextGame]), only while no game session runs,
     * from the tap ([at], never later than the phone's clock), so a session sent late keeps its real
     * start. A stop or a keep names it by this action's [id] ([StopGame.startId]). [page] (14.1,
     * Q50): the [WatchSessions.nextGameKey] the watch showed, so that game starts; refused when no page
     * answers to it any more. A 14.0 phone ignores it and starts its own pick.
     */
    @Serializable
    @SerialName("game_start")
    data class StartGame(override val id: String, override val at: Long, val page: String? = null) : WatchAction

    /**
     * The running game session ends at [at] and is kept. The session is named by [startId], the
     * [StartGame] the watch sent for a session it started itself, else by [startedAt], the start the
     * watch showed ([WatchGame.startedAt]); a session started since is left running, and a stop
     * tapped before the session began is refused. With neither, whatever runs stops.
     */
    @Serializable
    @SerialName("game_stop")
    data class StopGame(
        override val id: String,
        override val at: Long,
        val startedAt: Long? = null,
        val startId: String? = null
    ) : WatchAction

    /**
     * "Keep playing", the answer to "Still playing?", for the session named as [StopGame] names it
     * ([startId], else [startedAt]).
     */
    @Serializable
    @SerialName("keep_playing")
    data class KeepPlaying(
        override val id: String,
        override val at: Long,
        val startedAt: Long? = null,
        val startId: String? = null
    ) : WatchAction

    /**
     * An answer to a prompt's [step] (14.1, WO7): [choice], one of that step's choice keys, or null when
     * the prompt was cleared on the watch. [after]: the answer to the step before (the check-in's face
     * before its energy), which the phone must have applied first; a step the phone already moved past
     * is answered rejected, and the next state shows where it stands.
     */
    @Serializable
    @SerialName("prompt")
    data class Prompt(
        override val id: String,
        override val at: Long,
        val prompt: String,
        val step: String = "",
        val choice: String? = null,
        val after: String? = null
    ) : WatchAction
}

/** What the phone did with an action. Only [FAILED] is worth sending again ([retry]). */
@Serializable
enum class AckStatus {
    /** Applied now. */
    @SerialName("applied")
    APPLIED,

    /** Applied already, when it first arrived: nothing done twice. */
    @SerialName("duplicate")
    DUPLICATE,

    /** A read-only phone (settled decision #18): nothing changed, and nothing will. */
    @SerialName("read_only")
    READ_ONLY,

    /**
     * Understood, but it can never apply: an automatic habit, a task or a habit the phone doesn't
     * have (or a task of a day that is over), Focus hidden in this mode, a session already running
     * or no longer the one shown, a value out of range.
     */
    @SerialName("rejected")
    REJECTED,

    /** It couldn't be done now (a file that couldn't be written): the watch may send it again. */
    @SerialName("failed")
    FAILED,

    /** The phone couldn't read the message (a newer type, another version): dropped. */
    @SerialName("unreadable")
    UNREADABLE;

    /** True when the watch should send the action again later; every other status settles it. */
    val retry: Boolean get() = this == FAILED
}

/**
 * The phone's answer to the action [id]. A status a newer phone sends and this version doesn't know
 * reads as [AckStatus.FAILED] (the codec coerces it), so the watch tries again rather than dropping it.
 */
@Serializable
data class WatchAck(
    val id: String,
    // Always written: a default that never travels would bind every later version to it.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val status: AckStatus = AckStatus.FAILED
)

/**
 * The watch says hello: the phone answers with the state at once, which it builds afresh. The phone
 * never sends an unchanged state again, so the watch says hello when its app starts, when the phone
 * comes back and when it holds no state; never at every tile request.
 */
@Serializable
data class WatchHello(
    /** The watch app's version code, for the phone to know what the watch understands (0 when unknown). */
    val versionCode: Long = 0L,
    /**
     * 14.1 (WO7): the watch app may post notifications. The phone keeps its own copies of the prompts
     * off the wrist only while a watch says so (Q58); the watch says hello again when it changes.
     */
    val notifications: Boolean = false
)

/** The checks every action passes before the phone applies it; the watch can run them before queuing. */
object WatchActions {
    /** An action's id: a UUID is 36 characters. */
    const val MAX_ID = 64

    /** A task's or a habit's id. */
    const val MAX_REF = 200

    /** A key, a word or a tag. */
    const val MAX_KEY = 64

    /** The words or the tags of one check-in. */
    const val MAX_LIST = 12

    /** The faces' scores. */
    val SCORES: IntRange = 1..5

    /** A focus session's length, minutes: what the phone's focus session accepts. */
    val FOCUS_RANGE: IntRange = 1..600

    /** A habit's number, at most: far past any glass of water counted in ml or step counted by hand. */
    const val MAX_HABIT_VALUE = 1_000_000.0

    /** An action's id: 1 to [MAX_ID] ASCII letters, digits, `-` or `_` (a UUID fits; the phone's ledger relies on it). */
    fun isValidId(id: String): Boolean =
        id.isNotEmpty() && id.length <= MAX_ID && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    /** True when [action] can be applied: an id, a moment, and every value in range. */
    fun isWellFormed(action: WatchAction): Boolean {
        if (!isValidId(action.id) || action.at <= 0L) return false
        return when (action) {
            is WatchAction.LogMood -> action.score in SCORES && isKey(action.energy) && isKey(action.quadrant) &&
                isList(action.feelings) && isList(action.tags)
            is WatchAction.MoodDetails -> isValidId(action.checkIn) && isKey(action.energy) && isKey(action.quadrant) &&
                (action.feelings == null || isList(action.feelings)) && (action.tags == null || isList(action.tags)) &&
                (action.score == null || action.score in SCORES)
            is WatchAction.ToggleTask -> isRef(action.taskId)
            is WatchAction.ToggleHabit -> isRef(action.habitId)
            is WatchAction.SetHabitValue -> isRef(action.habitId) && action.value.isFinite() &&
                action.value >= 0.0 && action.value <= MAX_HABIT_VALUE
            is WatchAction.CycleMode -> isKey(action.from)
            is WatchAction.StartFocus -> action.minutes in FOCUS_RANGE
            is WatchAction.StopFocus -> isMoment(action.startedAt) && isOptionalId(action.startId)
            is WatchAction.StopGame -> isMoment(action.startedAt) && isOptionalId(action.startId)
            is WatchAction.KeepPlaying -> isMoment(action.startedAt) && isOptionalId(action.startId)
            is WatchAction.StartGame -> action.page == null || (action.page.isNotEmpty() && action.page.length <= MAX_KEY)
            is WatchAction.Prompt -> isRef(action.prompt) && action.step.length <= WatchLimits.CHOICE_KEY &&
                (action.choice == null || (action.choice.isNotEmpty() && action.choice.length <= WatchLimits.CHOICE_KEY)) &&
                isOptionalId(action.after)
        }
    }

    private fun isRef(ref: String): Boolean = ref.isNotBlank() && ref.length <= MAX_REF

    private fun isMoment(millis: Long?): Boolean = millis == null || millis > 0L

    private fun isOptionalId(id: String?): Boolean = id == null || isValidId(id)

    private fun isKey(key: String?): Boolean = key == null || key.length <= MAX_KEY

    private fun isList(items: List<String>): Boolean = items.size <= MAX_LIST && items.all { it.length <= MAX_KEY }
}
