package cloud.wafflecommons.pixelbrainreader.wear.session

/**
 * The Session page's timers (14.1, WO5): Focus counting down to its end, a game counting up from its
 * start, to the second, as "24:13" under an hour and "1:02:13" from an hour. A count-down shows any
 * part of a second as a whole one, so it reads 0:00 at the end exactly, never before. Pure.
 */
object SessionClock {

    /** The time left until [endsAt], at [now]; never below zero. */
    fun countDown(endsAt: Long, now: Long): String {
        val left = (endsAt - now).coerceAtLeast(0L)
        return format((left + SECOND_MS - 1) / SECOND_MS)
    }

    /** The time since [startedAt], at [now]; never below zero. */
    fun countUp(startedAt: Long, now: Long): String = format((now - startedAt).coerceAtLeast(0L) / SECOND_MS)

    /** What TalkBack reads for [seconds]: "24 minutes 13 seconds", "1 hour 2 minutes". */
    fun spoken(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val parts = buildList {
            if (hours > 0) add(plural(hours, "hour"))
            if (minutes > 0 || hours > 0) add(plural(minutes, "minute"))
            if (hours == 0L) add(plural(seconds % 60, "second"))
        }
        return parts.joinToString(" ")
    }

    /** [countDown]'s seconds, for [spoken]. */
    fun secondsLeft(endsAt: Long, now: Long): Long = ((endsAt - now).coerceAtLeast(0L) + SECOND_MS - 1) / SECOND_MS

    /** [countUp]'s seconds, for [spoken]. */
    fun secondsSince(startedAt: Long, now: Long): Long = (now - startedAt).coerceAtLeast(0L) / SECOND_MS

    private fun format(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val secs = seconds % 60
        return if (hours > 0) "$hours:${two(minutes)}:${two(secs)}" else "$minutes:${two(secs)}"
    }

    private fun two(value: Long): String = if (value < 10) "0$value" else value.toString()

    private fun plural(value: Long, unit: String): String = "$value $unit" + if (value == 1L) "" else "s"

    private const val SECOND_MS = 1_000L
}
