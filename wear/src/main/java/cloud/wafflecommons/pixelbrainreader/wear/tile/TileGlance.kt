package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Outbox
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Settled
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What every tile draws from (14.1, WO3b): the phone's last [state], the taps still [pending] for it,
 * what the link last saw of the phone ([reachable]: null = not known yet), at one moment on the
 * watch's clock. Pure.
 */
data class TileGlance(
    val state: WatchState?,
    val pending: List<WatchAction>,
    val reachable: Boolean?,
    val now: Instant,
    val zone: ZoneId,
    /** The answers the watch remembers (14.1, WO8: the last refusal is said once). */
    val settled: List<Settled> = emptyList()
) {
    /** The state with what waits applied (the owner's Q48: a tap shows done at once); null before any state. */
    val view: PendingView? by lazy { state?.let { PendingView.of(it, pending) } }

    /** The view when its state is of the watch's day; a state of another day shows no counts, never yesterday's. */
    val today: PendingView? get() = view?.takeIf { it.state.day == now.atZone(zone).toLocalDate().toString() }

    /** The taps kept for a newer phone app (WO2b): the state's phone can't read them, so they wait for its update. */
    private val held: List<WatchAction> by lazy { pending.filterNot { BridgeVersions.phoneReads(it, state?.phoneVersionCode ?: 0L) } }

    /** The oldest tap that can go: one waiting for an update never makes the phone look away. */
    private val oldestSendable: Long? by lazy { pending.filterNot { it in held }.minOfOrNull { it.at } }

    private val phoneAway: Boolean by lazy {
        reachable == false || oldestSendable?.let { now.toEpochMilli() - it > AWAY_AFTER_MS } == true
    }

    /** The last refusal, said once: the newest answer the watch keeps, with no tap since, for [REFUSAL_SHOWN_MS]. */
    private val refusal: Settled? by lazy {
        settled.maxByOrNull { it.at }?.takeIf { last ->
            !last.applied && pending.none { it.at >= last.at } && now.toEpochMilli() - last.at < REFUSAL_SHOWN_MS
        }
    }

    /**
     * The last line every tile and page draws, else null. "Phone away · 14:20 · 2 waiting" (Q48) while
     * the phone is away: when the link last found it out of reach, or once the oldest tap that can go
     * waited over [AWAY_AFTER_MS] for its answer (the time is when the phone made its last state). Else
     * (WO8) "Update the phone app · 1 waiting" while a tap waits for a newer phone app, else "Not done
     * on the phone: the task" for a tap the phone refused, until the next tap or [REFUSAL_SHOWN_MS].
     */
    val away: String? by lazy {
        val refused = refusal
        when {
            phoneAway -> {
                val since = state?.publishedAt?.takeIf { it > 0L }?.let { " · " + time(it, zone) }.orEmpty()
                "Phone away$since" + if (pending.isEmpty()) "" else " · ${pending.size}$WAITING"
            }
            held.isNotEmpty() -> "$UPDATE_PHONE · ${held.size}$WAITING"
            refused != null -> REFUSED + refusedWhat(refused.kind)
            else -> null
        }
    }

    /** The same glance at a later [moment] (a tile's next timeline entry). */
    fun at(moment: Instant): TileGlance = copy(now = moment)

    /**
     * When the last line changes by time alone: the oldest tap's wait running out while the phone seems
     * near, or a refusal said long enough.
     */
    fun awayChange(): Instant? {
        if (phoneAway) return null
        val awayAt = oldestSendable?.let { Instant.ofEpochMilli(it + AWAY_AFTER_MS + 1) }
        val refusalEnds = refusal?.takeIf { held.isEmpty() }?.let { Instant.ofEpochMilli(it.at + REFUSAL_SHOWN_MS) }
        return listOfNotNull(awayAt, refusalEnds).filter { it.isAfter(now) }.minOrNull()
    }

    companion object {

        /** The phone counts as away once a tap waited this long without its answer, whatever the link last saw. */
        const val AWAY_AFTER_MS = 60_000L

        private const val WAITING = " waiting"

        /**
         * The away line for a narrow slot (the bottom of the round screen, without an edge button): the
         * waiting count on a line of its own, so a wrap never leaves "· 2 waiting" alone.
         */
        fun stacked(away: String): String {
            if (away.startsWith(REFUSED)) return REFUSED.trimEnd() + "\n" + away.removePrefix(REFUSED)
            val cut = away.lastIndexOf(" · ")
            return if (away.endsWith(WAITING) && cut > 0) away.substring(0, cut) + "\n" + away.substring(cut + 3) else away
        }

        /** WO8's lines: a tap waiting for a newer phone app, a tap the phone refused (said for an hour at most). */
        const val UPDATE_PHONE = "Update the phone app"
        const val REFUSED = "Not done on the phone: "
        const val REFUSAL_SHOWN_MS = 60 * 60_000L

        /** What a refused tap was, by its kind ([Outbox.kindOf]). */
        fun refusedWhat(kind: String): String = when (kind) {
            "task" -> "the task"
            "habit", "habit_value" -> "the habit"
            "mood", "mood_details" -> "the check-in"
            "mode" -> "the mode"
            "focus_start", "focus_stop" -> "Focus"
            "game_start", "game_stop", "keep_playing" -> "the game"
            "prompt" -> "the reminder"
            else -> "a tap"
        }

        /** The tiles' notices. */
        const val WAITING_FOR_PHONE = "Waiting for the phone"
        const val READ_ONLY = "Read-only phone"

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        /** A moment on the watch's clock as the tiles show it, "14:20". */
        fun time(millis: Long, zone: ZoneId): String = TIME.format(Instant.ofEpochMilli(millis).atZone(zone))
    }
}
