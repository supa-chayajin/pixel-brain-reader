package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import java.time.LocalDate
import kotlin.math.abs

/**
 * Sleep and mood on gaming days (13.6, GV3, pure), under Honest insights' rules: Spearman's ρ
 * ([HealthInsights.spearman]) between a gaming day (1) or a day without play (0) and the outcome,
 * shown only from [HealthInsights.MIN_DAYS] paired days and [MIN_EACH_SIDE] days of each kind,
 * always with N, never as a cause. A gaming day has at least [GAMING_MINUTES] minutes of dated
 * play; a day without play has none; days in between, days before the first recorded session and
 * days whose play is unknown (an undated record may cover them) are left out. Sleep is the night
 * after the day's play (the night that ends the next day); mood is the same day's average.
 */
object GamingInsights {

    const val GAMING_MINUTES = 30
    const val MIN_EACH_SIDE = 7

    enum class Outcome(val label: String) {
        SLEEP("Gaming → that night's sleep"),
        MOOD("Gaming → same-day mood")
    }

    /**
     * One outcome's comparison. [gamingMean]/[otherMean]: sleep minutes or mood score on each kind
     * of day; both null, and [rho] null, unless [enoughDays] ([rho] also null when the outcome never
     * varies).
     */
    data class Result(
        val outcome: Outcome,
        val n: Int,
        val gamingDays: Int,
        val otherDays: Int,
        val rho: Double?,
        val gamingMean: Double?,
        val otherMean: Double?
    ) {
        val enoughDays: Boolean
            get() = n >= HealthInsights.MIN_DAYS && gamingDays >= MIN_EACH_SIDE && otherDays >= MIN_EACH_SIDE
    }

    /**
     * The results for [Outcome.SLEEP] then [Outcome.MOOD] over [first]..[last]. [minutesByDay]: every
     * resolved page's minutes per day; [firstRecorded]: the first dated session's day (null: none, so
     * no day counts); [unknown]: the days whose play isn't known.
     */
    fun of(
        days: List<HealthInsights.Day>,
        minutesByDay: Map<LocalDate, Int>,
        firstRecorded: LocalDate?,
        unknown: Set<LocalDate>,
        first: LocalDate,
        last: LocalDate
    ): List<Result> {
        val byDate = days.associateBy { it.date }
        val flags = if (firstRecorded == null) {
            emptyList()
        } else {
            generateSequence(maxOf(first, firstRecorded)) { it.plusDays(1) }
                .takeWhile { !it.isAfter(last) }
                .filter { it !in unknown }
                .mapNotNull { day ->
                    val minutes = minutesByDay[day] ?: 0
                    when {
                        minutes >= GAMING_MINUTES -> day to true
                        minutes <= 0 -> day to false
                        else -> null
                    }
                }
                .toList()
        }
        return listOf(
            result(Outcome.SLEEP, flags) { day -> byDate[day.plusDays(1)]?.sleepMinutes },
            result(Outcome.MOOD, flags) { day -> byDate[day]?.mood }
        )
    }

    /** ρ in plain words: [HealthInsights.words]' thresholds, said of gaming days. */
    fun words(rho: Double): String {
        val size = abs(rho)
        val strength = when {
            size < 0.1 -> return "No clear difference"
            size < 0.3 -> "Weak"
            size < 0.5 -> "Moderate"
            else -> "Strong"
        }
        return "$strength · " + if (rho > 0) "higher on gaming days" else "lower on gaming days"
    }

    private fun result(outcome: Outcome, flags: List<Pair<LocalDate, Boolean>>, value: (LocalDate) -> Double?): Result {
        val points = flags.mapNotNull { (day, gaming) -> value(day)?.let { gaming to it } }
        val gaming = points.filter { it.first }.map { it.second }
        val other = points.filterNot { it.first }.map { it.second }
        val enough = points.size >= HealthInsights.MIN_DAYS && gaming.size >= MIN_EACH_SIDE && other.size >= MIN_EACH_SIDE
        if (!enough) return Result(outcome, points.size, gaming.size, other.size, null, null, null)
        val rho = HealthInsights.spearman(points.map { if (it.first) 1.0 else 0.0 }, points.map { it.second })
        return Result(outcome, points.size, gaming.size, other.size, rho, gaming.average(), other.average())
    }
}
