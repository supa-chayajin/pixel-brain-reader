package cloud.wafflecommons.pixelbrainreader.data.daily

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one-tap toggles the widgets and the watch share (v14, WO2): a task of a day's board ticked or
 * unticked, a habit ticked or unticked on a day, through the repositories every screen uses. Each
 * reads the live state before it writes, so a stale button, a double tap or an action sent twice
 * never grants XP twice; an automatic (Health Connect) habit is never toggled.
 *
 * The caller checks the read-only gate first (a widget shows its refusal, the bridge answers it); a
 * write that fails throws, and the XP that follows a write never does.
 */
@Singleton
class DayToggles @Inject constructor(
    private val habitRepository: HabitRepository,
    private val dashboardRepository: DailyDashboardRepository,
    private val grantXp: GrantXpUseCase
) {
    enum class Outcome {
        /** Written (or already so). */
        DONE,

        /** An automatic habit: nothing written. */
        AUTOMATIC,

        /** Asked for a known habit or task only, and there is none by that id: nothing written. */
        UNKNOWN
    }

    /**
     * Ticks ([done]) or unticks the habit [habitId] on [date]: COMPLETED at its target (at least 1),
     * or SKIPPED at 0, as un-ticking always wrote. HABIT_DONE XP only when it wasn't completed that
     * day before this write. [knownOnly] (the watch): a habit missing from the configs, or archived,
     * is [Outcome.UNKNOWN], and configs that can't be read throw; otherwise (the widget) such a habit
     * is toggled as a plain one, as the widget always did.
     */
    suspend fun toggleHabit(date: LocalDate, habitId: String, done: Boolean, knownOnly: Boolean = false): Outcome {
        val config = if (knownOnly) {
            habitRepository.getHabitConfigs().find { it.id == habitId && !it.archived } ?: return Outcome.UNKNOWN
        } else {
            try {
                habitRepository.getHabitConfigs().find { it.id == habitId }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        if (config?.autoSource?.isNotBlank() == true) return Outcome.AUTOMATIC
        val completedValue = (config?.targetValue ?: 1.0).coerceAtLeast(1.0)
        val day = date.toString()
        val alreadyCompleted = habitRepository.getLogsForYear(date.year)[habitId].orEmpty()
            .any { it.date == day && it.status == HabitStatus.COMPLETED }
        habitRepository.logHabit(
            date,
            HabitLogEntry(
                habitId = habitId,
                date = day,
                value = if (done) completedValue else 0.0,
                status = if (done) HabitStatus.COMPLETED else HabitStatus.SKIPPED
            )
        )
        // The value written: a measurable habit ticked at its target earns the full XP, as on the Habits screen.
        if (done && !alreadyCompleted) grant(habitId, XpActionType.HABIT_DONE, completedValue)
        return Outcome.DONE
    }

    /**
     * Ticks ([done]) or unticks the task [taskId] (found by its id, whatever its day). TASK_DONE XP
     * only when [date]'s board didn't show it done before this write. [knownOnly] (the watch): a task
     * that isn't on [date]'s board is [Outcome.UNKNOWN].
     */
    suspend fun toggleTask(date: LocalDate, taskId: String, done: Boolean, knownOnly: Boolean = false): Outcome {
        val task = dashboardRepository.getLiveTasks(date).firstOrNull().orEmpty().find { it.id == taskId }
        if (knownOnly && task == null) return Outcome.UNKNOWN
        val alreadyDone = task?.isDone == true
        dashboardRepository.toggleTask(taskId, done)
        if (done && !alreadyDone) grant(taskId, XpActionType.TASK_DONE)
        return Outcome.DONE
    }

    /** XP never undoes a write that went through: a failure is only logged. */
    private suspend fun grant(sourceId: String, type: XpActionType, value: Double = 1.0) {
        try {
            grantXp.execute(sourceId, type, value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "XP not granted for a toggle: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "DayToggles"
    }
}
