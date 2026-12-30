package cloud.wafflecommons.pixelbrainreader.data.games.xbox

import cloud.wafflecommons.pixelbrainreader.data.games.GameConsole
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.games.MinutesDiff
import cloud.wafflecommons.pixelbrainreader.data.games.PlayCount
import cloud.wafflecommons.pixelbrainreader.data.games.XboxSnapshot
import cloud.wafflecommons.pixelbrainreader.data.games.XboxTitleState
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Xbox's times (pure). The services write UTC times with 0 to 7 fractional digits
 * (`…12.4411936Z`, `…20.61Z`), most with a `Z`, some without; achievements use placeholders for
 * "no date": 0001-01-01 while locked, 1753-01-01 for a 360 achievement unlocked offline,
 * 2002-11-15 in a 360 title's full list.
 */
object XboxTimes {

    /** Before this year a date is one of Xbox's placeholders, never a real unlock. */
    private const val FIRST_REAL_YEAR = 2005

    /** Xbox's UTC times (0–7 fractional digits, with or without `Z`); null when unreadable. */
    fun instant(raw: String?): Instant? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val cut = text.indexOfFirst { it == 'T' || it == 't' }
        val time = if (cut < 0) "" else text.substring(cut + 1)
        // A time without a zone is UTC: the services drop the Z now and then.
        val zoned = time.endsWith('Z') || time.endsWith('z') || time.contains('+') || time.contains('-')
        val iso = if (cut >= 0 && !zoned) text + "Z" else text
        return runCatching { Instant.parse(iso) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
    }

    /** A real unlock time; null for Xbox's placeholders (any year before 2005). */
    fun realUnlock(raw: String?): Instant? =
        instant(raw)?.takeIf { it.atOffset(ZoneOffset.UTC).year >= FIRST_REAL_YEAR }
}

/** Sessions from two Xbox syncs (pure, XB-D): titlehub's cumulative `MinutesPlayed`, by [MinutesDiff]'s rule. */
object XboxSessionDiff {

    /** [lastPlayedIsStart] says which end of the latest session titlehub's `lastTimePlayed` marks. */
    fun sessions(
        previous: XboxSnapshot?,
        current: XboxSnapshot,
        zone: ZoneId,
        lastPlayedIsStart: Boolean
    ): List<GameSessionRecord> {
        if (previous == null) return emptyList()
        return MinutesDiff.sessions(
            console = GameConsole.XBOX,
            previousSync = previous.syncedAt,
            currentSync = current.syncedAt,
            before = previous.titles.map(::countOf),
            now = current.titles.map(::countOf),
            zone = zone,
            complete = previous.complete,
            lastPlayedIsStart = lastPlayedIsStart
        )
    }

    private fun countOf(title: XboxTitleState) = PlayCount(title.titleId, title.minutesPlayed, title.lastPlayed, title.newcomerSince)
}
