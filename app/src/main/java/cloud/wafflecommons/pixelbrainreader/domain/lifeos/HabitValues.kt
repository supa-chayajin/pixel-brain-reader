package cloud.wafflecommons.pixelbrainreader.domain.lifeos

import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import java.util.Locale

/**
 * A measurable habit's number: the Habits screen's two rules, shared with the watch (14.1, WO2b) so
 * both write a day the same way. Pure.
 */
object HabitValues {

    /** What a day's [value] writes: COMPLETED at or past [target], PARTIAL above 0, SKIPPED at 0. */
    fun statusOf(value: Double, target: Double): HabitStatus = when {
        value >= target -> HabitStatus.COMPLETED
        value > 0 -> HabitStatus.PARTIAL
        else -> HabitStatus.SKIPPED
    }

    /** What one press of − or + changes: 250 for ml, mg and g (a glass of water), 1 otherwise. */
    fun stepOf(unit: String): Double = if (unit.trim().lowercase(Locale.ROOT) in LARGE_UNITS) LARGE_STEP else 1.0

    private const val LARGE_STEP = 250.0
    private val LARGE_UNITS = setOf("ml", "mg", "g")
}
