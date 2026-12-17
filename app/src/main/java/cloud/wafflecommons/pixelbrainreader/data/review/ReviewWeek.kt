package cloud.wafflecommons.pixelbrainreader.data.review

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.IsoFields

/**
 * An ISO week, Monday to Sunday: the security watch's period (13.6, WM1), and the weekly review's until
 * 14.1 (Q88). The notes the review wrote in [FOLDER] stay as plain notes, and still count as the app's
 * own ([isReview]: Focus and Wrapped leave them out).
 */
data class ReviewWeek(val weekBasedYear: Int, val week: Int) {
    val monday: LocalDate
        get() = LocalDate.of(weekBasedYear, 1, 4)
            .with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week.toLong())
            .with(DayOfWeek.MONDAY)
    val sunday: LocalDate get() = monday.plusDays(6)
    val days: List<LocalDate> get() = (0L..6L).map { monday.plusDays(it) }
    val key: String get() = "$weekBasedYear-W${week.toString().padStart(2, '0')}"
    val path: String get() = "$FOLDER/$key.md"

    fun previous(): ReviewWeek = of(monday.minusDays(7))
    fun next(): ReviewWeek = of(monday.plusDays(7))

    companion object {
        const val FOLDER = "10_Journal/Weekly"

        /** A week is due once its Sunday reaches the nightly burn (23:50); the margin covers an early start. */
        val DUE_AFTER: LocalTime = LocalTime.of(23, 0)

        private val PATH = Regex("""^10_Journal/Weekly/(\d{4})-W(\d{2})\.md$""")

        fun of(date: LocalDate) = ReviewWeek(date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))

        /** The most recent week whose review is due at [now]: the current one only from its Sunday night. */
        fun lastDue(now: LocalDateTime): ReviewWeek {
            val current = of(now.toLocalDate())
            return if (now.isBefore(current.sunday.atTime(DUE_AFTER))) current.previous() else current
        }

        /** The week of a review's path; null for any other path, and for a week the year doesn't have. */
        fun fromPath(path: String): ReviewWeek? {
            val match = PATH.matchEntire(path) ?: return null
            return try {
                ReviewWeek(match.groupValues[1].toInt(), match.groupValues[2].toInt()).also { it.monday }
            } catch (e: Exception) {
                null
            }
        }

        fun isReview(path: String): Boolean = fromPath(path) != null
    }
}
