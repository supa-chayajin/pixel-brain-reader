package cloud.wafflecommons.pixelbrainreader.data.games

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The "Started earlier" actions the running notification carries (13.6, GV5). */
enum class EarlierActions {
    /** None: the session was backdated, switched to, or its first [EarlierStart.WINDOW_MS] are over. */
    NONE,

    /** "Started earlier", beside Stop. */
    OFFER,

    /** The three choices, in place of the actions. */
    CHOICES
}

/**
 * What the running notification adds (13.6): the pinned build's label (GV1) and the "Started
 * earlier" actions (GV5); [tapMillis]: the at-once start the choices count back from.
 */
data class RunningNotice(
    val build: String? = null,
    val earlier: EarlierActions = EarlierActions.NONE,
    val tapMillis: Long? = null
) {
    companion object {
        val NONE = RunningNotice()
    }
}

/**
 * "Started earlier" on the session's notification (13.6, GV5, pure). A session started at once
 * keeps the moment of its tap; for [WINDOW_MS] after it the notification offers to move the start
 * back by one of [CHOICES] minutes, counted from the tap (a second choice replaces the first, it
 * never drifts), never before the end of the play recorded before the tap.
 */
object EarlierStart {

    const val WINDOW_MS = 15 * 60_000L
    val CHOICES: List<Int> = listOf(10, 20, 30)

    /** The farthest back a choice moves the start: the largest of [CHOICES]. */
    const val MAX_BACK_MS = 30 * 60_000L

    /** The offer stands: a tap kept, [now] inside its window, and the start at most [MAX_BACK_MS] before it. */
    fun offered(session: RunningGame, tap: Long?, now: Long): Boolean =
        tap != null && now >= tap && now < tap + WINDOW_MS &&
            session.startMillis >= tap - MAX_BACK_MS && session.startMillis <= tap

    /** [EarlierActions.OFFER] while [offered], else [EarlierActions.NONE]. */
    fun actionsAt(session: RunningGame, tap: Long?, now: Long): EarlierActions =
        if (offered(session, tap, now)) EarlierActions.OFFER else EarlierActions.NONE

    /** The next look: [at], or the window's end when that comes first and [now] is still inside it. */
    fun nextLook(at: Long, tap: Long?, now: Long): Long =
        if (tap != null && now < tap + WINDOW_MS) minOf(at, tap + WINDOW_MS) else at

    /** [minutes] before the tap, never before [floor]. */
    fun newStart(tap: Long, minutes: Int, floor: Long?): Long = maxOf(tap - minutes * 60_000L, floor ?: Long.MIN_VALUE)

    /**
     * The latest moment the dated [records] that began before [tap] played until, each clamped to
     * the tap; null when there is none. An undated record ([GameSessionRecord.since]) or one whose
     * date or start doesn't read is left out.
     */
    fun floor(records: List<GameSessionRecord>, tap: Long, zone: ZoneId): Long? =
        records.mapNotNull { record ->
            if (record.since != null) return@mapNotNull null
            val day = runCatching { LocalDate.parse(record.date) }.getOrNull() ?: return@mapNotNull null
            val time = record.start?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
            val start = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
            if (start >= tap) null else minOf(start + record.minutes * 60_000L, tap)
        }.maxOrNull()
}
