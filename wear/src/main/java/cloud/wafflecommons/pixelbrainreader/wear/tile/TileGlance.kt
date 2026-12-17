package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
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
    val zone: ZoneId
) {
    /** The state with what waits applied (the owner's Q48: a tap shows done at once); null before any state. */
    val view: PendingView? by lazy { state?.let { PendingView.of(it, pending) } }

    /** The view when its state is of the watch's day; a state of another day shows no counts, never yesterday's. */
    val today: PendingView? get() = view?.takeIf { it.state.day == now.atZone(zone).toLocalDate().toString() }

    /**
     * "Phone away · 14:20 · 2 waiting" (Q48) while the phone is away, else null: when the link last
     * found it out of reach, or once the oldest tap waited over [AWAY_AFTER_MS] for its answer. The
     * time is when the phone made its last state.
     */
    val away: String? by lazy {
        val oldest = pending.minOfOrNull { it.at }
        val gone = reachable == false || (oldest != null && now.toEpochMilli() - oldest > AWAY_AFTER_MS)
        if (!gone) {
            null
        } else {
            val since = state?.publishedAt?.takeIf { it > 0L }?.let { " · " + time(it, zone) }.orEmpty()
            "Phone away$since" + if (pending.isEmpty()) "" else " · ${pending.size}$WAITING"
        }
    }

    /** The same glance at a later [moment] (a tile's next timeline entry). */
    fun at(moment: Instant): TileGlance = copy(now = moment)

    /** When the away line appears by time alone: the oldest tap's wait running out, while the phone seems near. */
    fun awayChange(): Instant? {
        if (away != null) return null
        val oldest = pending.minOfOrNull { it.at } ?: return null
        return Instant.ofEpochMilli(oldest + AWAY_AFTER_MS + 1).takeIf { it.isAfter(now) }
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
            val cut = away.lastIndexOf(" · ")
            return if (away.endsWith(WAITING) && cut > 0) away.substring(0, cut) + "\n" + away.substring(cut + 3) else away
        }

        /** The tiles' notices. */
        const val WAITING_FOR_PHONE = "Waiting for the phone"
        const val READ_ONLY = "Read-only phone"

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        /** A moment on the watch's clock as the tiles show it, "14:20". */
        fun time(millis: Long, zone: ZoneId): String = TIME.format(Instant.ofEpochMilli(millis).atZone(zone))
    }
}
