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

    /**
     * A message larger than this is never decoded: far above any real state (well under 20 KB),
     * below the Data Layer's message limit (about 100 KB).
     */
    const val MAX_MESSAGE_BYTES = 64 * 1024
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
