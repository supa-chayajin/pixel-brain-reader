package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxTimes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * A title's play as a platform that counts in minutes gives it (Xbox, and Steam since 15.1): [minutes] is its
 * whole play time, null when unknown (never 0 for unknown), [lastPlayed] an ISO instant, [newcomerSince]
 * Xbox's ([XboxTitleState.newcomerSince]).
 */
data class PlayCount(val titleId: String, val minutes: Long?, val lastPlayed: String?, val newcomerSince: String? = null)

/**
 * Sessions from two syncs of a platform that counts in minutes (pure, 13.3's XB-D; shared with Steam since
 * 15.1): a title's whole play time now, minus what the previous sync saw, is a session. The first sync only
 * records the baseline. Unknown minutes are never 0: a title whose minutes become known is a baseline too,
 * never one giant session. A title listed for the first time counts whole only when it can only be new: the
 * previous list was complete, it was played after the previous sync, and its minutes fit in the time between
 * the two syncs. 13.4: such a newcomer seen once without its minutes ([PlayCount.newcomerSince]) gets the
 * same rule one sync late, from that time; and play between two syncs more than
 * [SessionDiff.UNDATED_GAP_SECONDS] apart is kept undated (G1). A count that went down is ignored.
 */
object MinutesDiff {

    /** These platforms count whole minutes: one is the least a session can be. */
    const val MIN_MINUTES = 1L

    /**
     * [console]'s sessions between the sync of [previousSync], which saw [before] ([complete]: every title it
     * had), and the one of [currentSync], which sees [now]. [lastPlayedIsStart] says which end of the latest
     * session a title's last played time marks; the session's start is that time, or that time minus the
     * minutes added since the last sync.
     */
    fun sessions(
        console: GameConsole,
        previousSync: String,
        currentSync: String,
        before: List<PlayCount>,
        now: List<PlayCount>,
        zone: ZoneId,
        complete: Boolean = true,
        lastPlayedIsStart: Boolean = false
    ): List<GameSessionRecord> {
        val previous = XboxTimes.instant(previousSync) ?: return emptyList()
        val current = XboxTimes.instant(currentSync) ?: return emptyList()
        val gapSeconds = Duration.between(previous, current).seconds
        val seen = before.associateBy { it.titleId }
        return now.mapNotNull { title ->
            val minutes = title.minutes ?: return@mapNotNull null
            val old = seen[title.titleId]
            val oldMinutes = old?.minutes
            val lastPlayed = XboxTimes.instant(title.lastPlayed)
            val newcomerSince = old?.newcomerSince?.let(XboxTimes::instant)
            // Where the play since may have begun: the previous sync, or a newcomer's first sighting.
            var since = previous
            val added = when {
                oldMinutes != null -> minutes - oldMinutes
                // A newcomer whose minutes weren't read the first time: the newcomer rule, from then.
                old != null && newcomerSince != null -> {
                    since = newcomerSince
                    val fits = minutes <= (Duration.between(newcomerSince, current).seconds + 60) / 60
                    if ((lastPlayed ?: Instant.EPOCH) > newcomerSince && fits) minutes else 0L
                }
                // Known now, unknown before: a baseline.
                old != null -> 0L
                // Newcomers: only when nothing older could have been cut off the last list,
                !complete -> 0L
                // it was played since the last sync,
                (lastPlayed ?: Instant.EPOCH) <= previous -> 0L
                // and its minutes fit between the two syncs (with a minute's slack), else older play is in them.
                minutes > (gapSeconds + 60) / 60 -> 0L
                else -> minutes
            }
            if (added < MIN_MINUTES) return@mapNotNull null
            val last = lastPlayed ?: current
            // Keyed on the PREVIOUS sync: a run whose snapshot failed to save is replayed from the
            // same baseline, and its session replaces this one instead of adding a second.
            val id = "${console.source}:${title.titleId}:$previousSync"
            val length = added.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            // G1: no console says which day play spread over more than 30 hours was.
            if (Duration.between(since, current).seconds > SessionDiff.UNDATED_GAP_SECONDS) {
                val day = runCatching { last.atZone(zone).toLocalDate() }.getOrNull() ?: return@mapNotNull null
                return@mapNotNull GameSessionRecord(
                    id = id, date = day.toString(), start = null, minutes = length,
                    source = console.source, titleId = title.titleId, since = since.toString()
                )
            }
            // A count no clock can hold (garbage from the service) gives no session rather than an error.
            val start = runCatching {
                (if (lastPlayedIsStart) last else last.minusSeconds(Math.multiplyExact(added, 60L))).atZone(zone).toLocalDateTime()
            }.getOrNull() ?: return@mapNotNull null
            GameSessionRecord(
                id = id,
                date = start.toLocalDate().toString(),
                start = start.toLocalTime().format(HH_MM),
                minutes = length,
                source = console.source,
                titleId = title.titleId
            )
        }
    }
}
