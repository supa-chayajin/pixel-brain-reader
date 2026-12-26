package cloud.wafflecommons.pixelbrainreader.bridge

/**
 * Where the bridge's messages go (v14, WO2; the owner's Q30): Data Layer message paths, versioned so
 * that a breaking change moves to new paths while both apps can still read the old ones. Messages
 * only, and only to nearby nodes (the owner's Q25): never data items, which sync through Google's
 * cloud when Bluetooth is down.
 */
object BridgePaths {
    /** Every path starts with it: each app's listener service filters on it. */
    const val PREFIX = "/pbr/"

    /** The watch to the phone: one [WatchAction]. */
    const val ACTION = "/pbr/v1/action"

    /** The phone to the watch: the [WatchAck] of one action. */
    const val ACK = "/pbr/v1/ack"

    /** The phone to the watch: the [WatchState], when it changed or when the watch says hello. */
    const val STATE = "/pbr/v1/state"

    /** The watch to the phone: a [WatchHello], answered at once with the state. */
    const val HELLO = "/pbr/v1/hello"
}

/**
 * The Data Layer capabilities each app declares (`res/values/wear.xml`, `android_wear_capabilities`):
 * how each side finds the other among the paired nodes.
 */
object BridgeCapabilities {
    const val PHONE = "pbr_phone"
    const val WATCH = "pbr_watch"
}

/** The three modes as the bridge names them; the owner's own names and icons travel in [WatchModes]. */
object WatchModeKeys {
    const val WORK = "work"
    const val PERSONAL = "personal"
    const val OFF = "off"

    /** The order a tap cycles through, as the phone's Quick Settings tile does (W11). */
    val CYCLE: List<String> = listOf(WORK, PERSONAL, OFF)

    /** The mode after [key] in [CYCLE]; null for a key this version doesn't know. */
    fun next(key: String?): String? {
        val index = CYCLE.indexOf(key)
        return if (index < 0) null else CYCLE[(index + 1) % CYCLE.size]
    }
}

/**
 * Which phone reads which action (14.1, WO2b). The phone stamps its version on its state
 * ([WatchState.phoneVersionCode]); the watch keeps an action that version can't read in its outbox,
 * unsent, and sends it once a newer phone's state says it can. A 14.0 phone, and a watch that holds no
 * state yet, read as 0: 14.0's ten kinds only. Every kind is placed here (no `else`), so a new one
 * can't go to a phone that would answer it unreadable and have the watch drop it.
 */
object BridgeVersions {
    /** 14.1.0: `habit_value` and `prompt`. */
    const val V14_1 = 140100L

    /** The lowest phone version that reads [action]. */
    fun minPhone(action: WatchAction): Long = when (action) {
        is WatchAction.LogMood, is WatchAction.MoodDetails, is WatchAction.ToggleTask, is WatchAction.ToggleHabit,
        is WatchAction.CycleMode, is WatchAction.StartFocus, is WatchAction.StopFocus, is WatchAction.StartGame,
        is WatchAction.StopGame, is WatchAction.KeepPlaying -> 0L
        is WatchAction.SetHabitValue, is WatchAction.Prompt -> V14_1
    }

    /** True when a phone whose state says [phoneVersion] reads [action]. */
    fun phoneReads(action: WatchAction, phoneVersion: Long): Boolean = phoneVersion >= minPhone(action)
}

/** What a prompt is (14.1, WO7; persisted, never renamed): its channel and its look on the watch. */
object WatchPromptKinds {
    const val CHECK_IN = "checkin"
    const val STILL_PLAYING = "still_playing"
    const val FOCUS_DONE = "focus_done"
    const val VAULT = "vault_reminder"
    const val CHORES = "chores"
    const val REVIEWS = "reviews"
    const val MEETING_PREP = "meeting_prep"
    const val ONE_ON_ONE = "one_on_one"

    /** The check-in's steps (its [WatchPromptStep.key]s). */
    const val STEP_MOOD = "mood"
    const val STEP_ENERGY = "energy"

    /** The energy step's way out without an energy: on to the phone's line step. */
    const val CHOICE_SKIP = "skip"
}

/** The 14.0 kinds a prompt's choice sends instead of an answer ([WatchChoice.sends]; persisted, never renamed). */
object WatchChoiceSends {
    const val KEEP_PLAYING = "keep_playing"
    const val GAME_STOP = "game_stop"
    const val HABIT = "habit"
}

/** Last night's recovery verdict as the bridge names it (14.1, Q49; persisted, never renamed). */
object WatchRecoveryKeys {
    const val BELOW = "below"
    const val USUAL = "usual"
    const val BETTER = "better"
}

/**
 * Daily's blocks as the bridge names them (15.0; persisted, never renamed): the phone's own block keys,
 * and [HABITS], which Daily has no block for: the watch shows them right after the tasks.
 */
object WatchBlockKeys {
    const val WEATHER = "weather"
    const val VITALS = "vitals"
    const val TASKS = "tasks"
    const val HABITS = "habits"
    const val TIMELINE = "timeline"
    const val GRATITUDE = "gratitude"
    const val MANTRA = "mantra"
    const val DUE = "due"

    /** Every one, in Daily's default order: what a phone before 15.0 is read as showing. */
    val DEFAULT: List<String> = listOf(WEATHER, VITALS, TASKS, HABITS, TIMELINE, GRATITUDE, MANTRA, DUE)
}

/** What the phone's builder keeps the state within: one small Data Layer message, and a watch screen. */
object WatchLimits {
    /** Today's tasks sent, open ones first. */
    const val TASKS = 20

    /** Today's habits sent, in the owner's order. */
    const val HABITS = 20

    /** The most used mood tags, as 13.7's watch card offered them. */
    const val TAGS = 6
    /**
     * The tag book's tags in all (14.1, Q66): three times the owner's tags of December 2026, and the
     * widest state, every tag at its longest, still fits in one message.
     */
    const val TAG_BOOK = 60

    /**
     * Today's meetings still to come, the next one first: a whole day's, since no state is sent when a
     * meeting starts and the watch moves on to the next by its own clock.
     */
    const val MEETINGS = 16

    /** A label, a title or a tag, on one line. */
    const val TEXT = 80
    /** A habit's unit ("ml", "pages"), on one line. */
    const val UNIT = 16

    /** The prompts sent at once (14.1, WO7), newest first, within [PROMPT_BYTES]. */
    const val PROMPTS = 8

    /**
     * What the prompts take in a state, at most: the phone leaves out the oldest past it. Two prompts
     * with every field at its longest fit, and a day's real ones take well under 1 KB each.
     */
    const val PROMPT_BYTES = 16 * 1024

    /** A prompt's text: a notification's body, longer than a label. */
    const val PROMPT_TEXT = 160

    /** The lines under a prompt's text (a reminder's chores and habits), each one [TEXT] long at most. */
    const val PROMPT_LINES = 6

    /** A step's buttons: the five faces, or three energies and Skip. */
    const val PROMPT_CHOICES = 6

    /** A button's label. */
    const val CHOICE_LABEL = 32

    /** A choice's key ("4", "low", "keep") and a step's. */
    const val CHOICE_KEY = 16

    /** A prompt's steps: the one the phone is at, and the energy the watch walks by itself after a face. */
    const val PROMPT_STEPS = 2

    /** The timeline's lines sent (15.0), the latest ones: a long day's, and the message stays small. */
    const val TIMELINE = 24

    /** The notes' lines due sent (15.0), the oldest first; the chores are one line whatever their number. */
    const val DUE = 8

    /** The day's gratitude lines sent (15.0). */
    const val GRATITUDE = 6

    /** A line of the timeline, of the gratitude, or the mantra (15.0): words, longer than a label. */
    const val SENTENCE = 160

    /**
     * A message larger than this is never decoded: far above any real state (under 20 KB; the widest one,
     * three bytes for every character, fits), below the Data Layer's message limit (100 KB).
     */
    const val MAX_MESSAGE_BYTES = 96 * 1024
}

/** Text as the watch shows it, the same on the JVM and on Android (no regex). */
object BridgeText {

    /**
     * [text] on one line (each run of whitespace or control characters one space), at most [max]
     * characters: a longer one is cut and ends with "…", never splitting a character written as two chars.
     */
    fun line(text: String, max: Int = WatchLimits.TEXT): String {
        val one = StringBuilder(text.length)
        var space = false
        for (c in text) {
            if (c.isWhitespace() || c.isISOControl()) {
                space = one.isNotEmpty()
            } else {
                if (space) one.append(' ')
                space = false
                one.append(c)
            }
        }
        if (one.length <= max) return one.toString()
        var end = (max - 1).coerceAtLeast(0)
        if (end > 0 && one[end - 1].isHighSurrogate()) end--
        return one.substring(0, end).trimEnd() + ELLIPSIS
    }

    private const val ELLIPSIS = "…"
}
