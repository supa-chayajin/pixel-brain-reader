package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.sync.LastSync
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the Mood, Today and Sync tiles say (15.1's QT). Pure. On the locked phone and while the screen is
 * shared a tile gives times and counts only (the owner's answer of 2026-12-30): the Mood tile is told by
 * `hidden`; Today and Sync never say more, since the shade keeps their last words.
 */
object TileWords {

    /** The day's last check-in: its word and its time; [hidden], its time alone. */
    fun mood(name: String, today: List<MoodEntry>, words: MoodScoreWords, hidden: Boolean): TileLook {
        val last = today.maxByOrNull { it.time } ?: return TileLook(name, "None yet today")
        return if (hidden) TileLook(name, "Last at ${last.time}") else TileLook(words.of(last.score), last.time)
    }

    /** What is left to tick: "2 habits, 1 task left"; [any] false when the day asked for nothing. */
    fun today(name: String, habits: Int, tasks: Int, any: Boolean): TileLook {
        val left = listOfNotNull(counted(habits, "habit"), counted(tasks, "task"))
        return TileLook(
            name,
            when {
                left.isNotEmpty() -> left.joinToString(", ") + " left"
                any -> "All done"
                else -> "Nothing to tick"
            }
        )
    }

    private fun counted(count: Int, what: String): String? = when {
        count <= 0 -> null
        count == 1 -> "1 $what"
        else -> "$count ${what}s"
    }

    /** What a sync asks of the owner: the tile says it, and a tap opens its page instead of syncing. */
    enum class SyncNeed(val line: String) { CONFLICT("Conflict to settle"), HELD("Held, to review") }

    fun sync(name: String, syncing: Boolean, need: SyncNeed?, last: LastSync?, now: LocalDateTime, zone: ZoneId): TileLook = when {
        syncing -> TileLook(name, "Syncing…", TileLook.State.ON)
        need != null -> TileLook(name, need.line)
        last == null -> TileLook(name, "Not synced yet")
        else -> TileLook(name, (if (last.ok) "Synced " else "Failed ") + moment(last.atMillis, now.toLocalDate(), zone))
    }

    /** "14:05" today, "29 Dec" before: the hour of another day says nothing alone. */
    private fun moment(atMillis: Long, today: LocalDate, zone: ZoneId): String {
        val at = Instant.ofEpochMilli(atMillis).atZone(zone)
        return if (at.toLocalDate() == today) at.format(CLOCK) else at.format(DAY)
    }

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
}
