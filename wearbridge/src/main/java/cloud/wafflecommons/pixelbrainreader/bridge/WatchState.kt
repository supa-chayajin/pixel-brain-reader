package cloud.wafflecommons.pixelbrainreader.bridge

import kotlinx.serialization.Serializable

/**
 * What the watch shows (v14, WO2; RFC-010 §3): its tiles, complications and app read this one
 * snapshot, which the phone sends when it changes (never on a timer) and when the watch says hello.
 *
 * Built by the phone's pure builder, which applies the privacy rules (RFC-010 §4, amended by the owner
 * on 2026-12-26): never the private journal or People; of the notes' content, only what Daily shows
 * ([daily]: the day's timeline, gratitude and mantra, and the lines due), between the two devices
 * alone; [work] in Work mode only; [vitals] and today's mood never under screen-share safe. Every field of the state itself has a default, so a part a newer phone
 * adds or drops never makes an older watch drop the whole state. Inside the parts, a field without a
 * default (an id, a label) is never dropped, renamed or made nullable, and a default never changes:
 * a value equal to its default isn't written, so the default is part of the protocol.
 */
@Serializable
data class WatchState(
    /** When the phone sent it, epoch milliseconds: with the phone away the watch shows the last state and its time (W10). */
    val publishedAt: Long = 0L,
    /**
     * The phone app's version code (0 from a phone before it): a newer watch holds back the action
     * kinds an older phone can't read, which it would answer unreadable.
     */
    val phoneVersionCode: Long = 0L,
    /** The phone's day (yyyy-MM-dd): the day [tasks], [habits] and the mood belong to. */
    val day: String = "",
    /** A read-only phone (settled decision #18): the watch shows, and offers no action the phone would refuse. */
    val readOnly: Boolean = false,
    val mode: WatchModes = WatchModes(),
    val tasks: WatchTasks = WatchTasks(),
    val habits: WatchHabits = WatchHabits(),
    val mood: WatchMood = WatchMood(),
    val sessions: WatchSessions = WatchSessions(),
    /** The Work glances: present in Work mode only, and never under screen-share safe. */
    val work: WatchWork? = null,
    /** Sleep, steps and the recovery verdict as the phone computed them: absent under screen-share safe. */
    val vitals: WatchVitals? = null,
    /**
     * The notifications the watch posts itself (14.1, WO7): never under the Work glance's rule broken
     * (a meeting's and a 1:1's), never a note's text, People or the private journal. A 14.0 watch
     * ignores them, and the phone's own copies then reach its wrist as before.
     */
    val prompts: List<WatchPrompt> = emptyList(),
    /** The rest of Daily (15.0, the owner's answers of 2026-12-26); null from an older phone. */
    val daily: WatchDaily? = null
)

/**
 * The mode now ([current], a [WatchModeKeys] key) and every mode under the owner's names and icons,
 * in the order a tap cycles them, so the watch can show the next one before the phone answers.
 */
@Serializable
data class WatchModes(
    val current: String = "",
    val styles: List<WatchModeStyle> = emptyList(),
    /** Screen-share safe is on: the watch hides work and health too. */
    val screenShareSafe: Boolean = false,
    /**
     * When the mode changes next on its own (epoch millis: a schedule boundary, a manual choice's end,
     * a leave's midnight); null when nothing is due. Past it, with no newer state (the phone away, or
     * asleep), the watch no longer knows the mode: it hides the Work glances until the phone says.
     */
    val until: Long? = null
)

/** One mode's [label] and [icon] key, as the owner set them in Modes settings (the phone's `ModeIcons` keys). */
@Serializable
data class WatchModeStyle(val key: String, val label: String, val icon: String = "")

/** Today's tasks: the counts, and the first [WatchLimits.TASKS] of them, open ones first. */
@Serializable
data class WatchTasks(
    val open: Int = 0,
    val done: Int = 0,
    val items: List<WatchTask> = emptyList()
)

/** One task: its id (for [WatchAction.ToggleTask]), its label on one line, its time ("HH:mm") when it has one. */
@Serializable
data class WatchTask(
    val id: String,
    val label: String,
    val time: String? = null,
    val done: Boolean = false
)

/** Today's habits as Daily schedules them: done out of total, and the first [WatchLimits.HABITS] of them. */
@Serializable
data class WatchHabits(
    val done: Int = 0,
    val total: Int = 0,
    val items: List<WatchHabit> = emptyList()
)

/**
 * One habit; an [automatic] one (Health Connect) is read-only: the phone refuses its toggle. 14.1
 * (RFC §3's number): a measurable habit says its [target] (null for one ticked done or not), its
 * [unit], today's [value] so far and the [step] one press of − or + changes, the Habits screen's own
 * rule; the watch sets the number with [WatchAction.SetHabitValue].
 */
@Serializable
data class WatchHabit(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val automatic: Boolean = false,
    val target: Double? = null,
    val unit: String = "",
    val value: Double = 0.0,
    val step: Double = 1.0
)

/**
 * What a check-in on the wrist needs (W7, WO3): the device's [faces] for scores 1 to 5 and the
 * owner's score [words], the [WatchLimits.TAGS] most used [tags], and the Mood Meter's vocabulary
 * ([meter]: each quadrant's words, sent by the phone so an edit there reaches the watch). [today]:
 * today's check-ins, absent under screen-share safe. [tagBook] (14.1, the owner's Q66): every tag, by
 * category; a 14.0 phone sends none, and the watch then offers [tags].
 */
@Serializable
data class WatchMood(
    val faces: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val meter: List<WatchQuadrant> = emptyList(),
    val today: WatchMoodToday? = null,
    val tagBook: List<WatchTagGroup> = emptyList()
)

/**
 * One category of the tag book (14.1, the owner's Q66), as the phone's check-in sheet groups the tags:
 * [key] the phone's persisted category key (`activities`, `people`, `places`), [label] its name on the
 * phone's screens, [tags] the most used first, a tie A to Z. Only a tag that travels back unchanged is
 * listed (one line, at most [WatchActions.MAX_KEY] characters), at most [WatchLimits.TAG_BOOK] in all,
 * the least used left out first.
 */
@Serializable
data class WatchTagGroup(val key: String, val label: String, val tags: List<String> = emptyList())

/** One quadrant of the Mood Meter: its key (`charged`, `calm`, `tense`, `drained`), its English label and its words. */
@Serializable
data class WatchQuadrant(
    val key: String,
    val label: String,
    val words: List<WatchWord> = emptyList()
)

/** One feelings word: the key a check-in stores, and its English label. */
@Serializable
data class WatchWord(val key: String, val label: String)

/** Today's check-ins: how many, and the last one. */
@Serializable
data class WatchMoodToday(
    val count: Int = 0,
    val last: WatchCheckIn? = null
)

/** A check-in: its time ("HH:mm"), its score and face, and its quadrant's key when it has one. */
@Serializable
data class WatchCheckIn(
    val time: String,
    val score: Int,
    val face: String = "",
    val quadrant: String? = null
)

/**
 * The sessions (W3): the running [focus] and [game] ones (both can run), what a start offers, and
 * whether this mode offers Focus at all ([focusOffered], 13.7's Shows in; a running session still stops).
 * [nextGameKey] (14.1, Q50): an opaque key of [nextGame]'s page, never its path, which a start sends
 * back ([WatchAction.StartGame.page]) so the game the watch showed is the one that starts.
 */
@Serializable
data class WatchSessions(
    val focus: WatchFocus? = null,
    val game: WatchGame? = null,
    /** The lengths a focus session is offered in, minutes. */
    val focusMinutes: List<Int> = emptyList(),
    val focusOffered: Boolean = true,
    /** The game a start begins (the game played last, as the phone's Game tile picks it); null without one. */
    val nextGame: String? = null,
    val nextGameKey: String? = null
)

/** A running focus session: started at [startedAt] for [minutes]; the watch counts down to [endsAt]. */
@Serializable
data class WatchFocus(val startedAt: Long, val minutes: Int) {
    val endsAt: Long get() = startedAt + minutes * MINUTE_MS

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}

/**
 * A running game session: its game's [title], since [startedAt]; [askedAt] and [answerBy] while
 * "Still playing?" waits for an answer (Keep playing, or Stop).
 */
@Serializable
data class WatchGame(
    val startedAt: Long,
    val title: String,
    val askedAt: Long? = null,
    val answerBy: Long? = null
)

/** The Work glances (W4): today's [meetings] still to come, the next first, and the top project's [next] action. */
@Serializable
data class WatchWork(
    val meetings: List<WatchMeeting> = emptyList(),
    val next: WatchNextAction? = null
)

/** A meeting: its start (epoch milliseconds, so the watch can move to the next one by its own clock) and its title. */
@Serializable
data class WatchMeeting(val startsAt: Long, val title: String)

/** The top project's next action: the project's name and the action's line. */
@Serializable
data class WatchNextAction(val project: String, val text: String)

/**
 * The vitals as the phone computed them (W4): each null when not measured. 14.1 (Q49): the verdict as
 * a [WatchRecoveryKeys] key too ([recoveryLevel], so the watch says it in its own short words; null
 * while the phone has no verdict), and [measuredAt], when this phone last wrote today's health.
 */
@Serializable
data class WatchVitals(
    val sleepMinutes: Int? = null,
    val steps: Int? = null,
    /** Last night's recovery in a few words, as Daily's Mood & health says it. */
    val recovery: String? = null,
    val recoveryLevel: String? = null,
    val measuredAt: Long? = null,
    /** Last night's heart rate variability (RMSSD), milliseconds (15.0). */
    val hrvMs: Int? = null,
    /** The resting heart rate, beats a minute (15.0). */
    val restingHeartRate: Int? = null
)

/**
 * What Daily shows beside the tasks, the mood and the health (15.0): the blocks the phone's mode shows,
 * in the owner's order ([blocks], [WatchBlockKeys]; a key this version doesn't know is skipped), and
 * the ones the watch only reads. Nothing of a block the mode hides is sent.
 */
@Serializable
data class WatchDaily(
    val blocks: List<String> = emptyList(),
    val weather: WatchWeather? = null,
    /** The day's events and moments by time, its game sessions among them; the latest [WatchLimits.TIMELINE]. */
    val timeline: List<WatchMoment> = emptyList(),
    /** How many entries before [timeline]'s first were left out. */
    val earlier: Int = 0,
    val due: WatchDue? = null,
    val gratitude: List<String> = emptyList(),
    val mantra: String? = null
)

/** The day's forecast as the phone last read it: its picture, its high ("12°") and its sky ("Rainy", "" when unknown). Never the place. */
@Serializable
data class WatchWeather(val emoji: String, val temperature: String, val sky: String = "")

/** A line of the timeline: its time ("HH:mm") and its words, without their markdown. */
@Serializable
data class WatchMoment(val time: String, val text: String)

/** What's due today or overdue: the first [WatchLimits.DUE] lines of the notes, how many [more] there are, and the chores as one line. */
@Serializable
data class WatchDue(
    val items: List<WatchDueItem> = emptyList(),
    val more: Int = 0,
    val chores: WatchDueChores? = null
) {
    /** Everything due, each chore counted. */
    val count: Int get() = items.size + more + (chores?.count ?: 0)
}

/** A milestone or an action due: its words, what it belongs to, how many days late (0 = today). */
@Serializable
data class WatchDueItem(val text: String, val context: String = "", val daysLate: Int = 0)

/** The chores due: how many, their rooms (the most urgent first), the oldest one's days late. */
@Serializable
data class WatchDueChores(val count: Int, val rooms: String = "", val daysLate: Int = 0)

/**
 * A notification the watch posts itself (14.1, WO7; the owner's Q53–Q59): the evening check-in,
 * "Still playing?", Focus done and Settings › Reminders' five ([WatchPromptKinds]). The phone writes
 * every word, so a new reminder needs no watch release, and keeps its own copy off the wrist while a
 * watch posts these (Q58); clearing one clears the other.
 *
 * [steps]: the step the phone is at, then the ones the watch walks by itself after an answer (the
 * check-in's energy after its face), so a check-in runs at once, the phone near or not. [endsAt]:
 * when it stops being asked (the phone's midnight, "Still playing?"'s deadline); null = until it is
 * answered or cleared.
 */
@Serializable
data class WatchPrompt(
    /** One per occurrence (`checkin:2026-12-17`, `still_playing:<start>:<asked>`, …): the watch's notification tag. */
    val id: String,
    val kind: String,
    val steps: List<WatchPromptStep> = emptyList(),
    val postedAt: Long = 0L,
    val endsAt: Long? = null
)

/** One step of a prompt: what an answer names it by ([key], "" for a prompt of one step), its words and its [choices]. */
@Serializable
data class WatchPromptStep(
    val key: String = "",
    val title: String,
    val text: String = "",
    /** A few lines under the text: a reminder's chores and habits. */
    val lines: List<String> = emptyList(),
    val choices: List<WatchChoice> = emptyList()
)

/**
 * One of a step's buttons. A choice that already has a 14.0 kind sends that kind ([sends], a
 * [WatchChoiceSends] key, with what it needs in [ref]: the session's start for Keep playing and Stop,
 * the habit's id for a habit); "" = an answer to the prompt ([WatchAction.Prompt], naming [key]).
 */
@Serializable
data class WatchChoice(
    val key: String,
    val label: String,
    val sends: String = "",
    val ref: String = ""
)
