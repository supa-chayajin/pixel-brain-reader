package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.gamification.Attribute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import java.time.LocalDate

/** Typed keys carried from a widget button into its [ActionCallback]. */
object WidgetKeys {
    val HABIT_ID = ActionParameters.Key<String>("habit_id")
    val HABIT_TARGET_DONE = ActionParameters.Key<Boolean>("habit_target_done")
    val TASK_ID = ActionParameters.Key<String>("task_id")
    val TASK_TARGET_DONE = ActionParameters.Key<Boolean>("task_target_done")
    val CHORE_ID = ActionParameters.Key<String>("chore_id")
    val CHORE_EFFORT = ActionParameters.Key<Int>("chore_effort")
}

/**
 * Runs a widget mutation with uniform guards:
 *  - rethrow [CancellationException] (cooperative cancellation) but log-and-swallow every other
 *    exception, so a failing DB/vault write never escapes the Glance action broadcast (which runs in
 *    the app process and would otherwise fail silently or crash it);
 *  - on success, instantly re-render the tapped (live-read) widget and enqueue a full snapshot
 *    rebuild so the aggregate widgets (Companion rings, Health) catch up.
 */
private suspend fun runWidgetAction(context: Context, refreshLive: suspend () -> Unit, mutate: suspend () -> Unit) {
    try {
        mutate()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("WidgetCallback", "Widget action failed", e)
        return
    }
    refreshAfter(context, refreshLive)
}

/**
 * [runWidgetAction] for a [DayToggles] toggle (v14, WO2: the toggles the watch shares): an automatic
 * habit changed nothing, so nothing is drawn again.
 */
private suspend fun runWidgetToggle(context: Context, refreshLive: suspend () -> Unit, toggle: suspend () -> DayToggles.Outcome) {
    val outcome = try {
        toggle()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("WidgetCallback", "Widget action failed", e)
        return
    }
    if (outcome != DayToggles.Outcome.DONE) return
    refreshAfter(context, refreshLive)
}

private suspend fun refreshAfter(context: Context, refreshLive: suspend () -> Unit) {
    runCatching { refreshLive() }
    runCatching { WidgetLiveData.entryPoint(context).widgetUpdateManager().scheduleSnapshotUpdate() }
}

/**
 * Toggles a habit's completion for today. Awards HABIT_DONE XP only on a real not-done → done flip
 * (the live state is read first, so a stale baked parameter or a double tap can't double-grant).
 * Automatic (Health Connect) habits are read-only: the widget row sends no toggle for them, and a
 * stale or replayed intent stops in [DayToggles.toggleHabit], shared with the watch since v14 (WO2).
 */
class HabitToggleCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return // a read-only device: the widget shows, it doesn't log
        val habitId = parameters[WidgetKeys.HABIT_ID] ?: return
        val targetDone = parameters[WidgetKeys.HABIT_TARGET_DONE] ?: true
        val ep = WidgetLiveData.entryPoint(context)
        val today = LocalDate.now()
        runWidgetToggle(context, refreshLive = { HabitsWidget().updateAll(context) }) {
            ep.dayToggles().toggleHabit(today, habitId, targetDone)
        }
    }
}

/**
 * Toggles a daily-dashboard task's done state and awards TASK_DONE XP on first completion
 * ([DayToggles.toggleTask], shared with the watch since v14, WO2).
 */
class TaskToggleCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return // a read-only device: the widget shows, it doesn't log
        val taskId = parameters[WidgetKeys.TASK_ID] ?: return
        val targetDone = parameters[WidgetKeys.TASK_TARGET_DONE] ?: true
        val ep = WidgetLiveData.entryPoint(context)
        val today = LocalDate.now()
        runWidgetToggle(context, refreshLive = { TodayWidget().updateAll(context) }) {
            ep.dayToggles().toggleTask(today, taskId, targetDone)
        }
    }
}

/** Marks a chore done today (stamps lastDoneDate) and awards its effort as XP — once per day. */
class ChoreDoneCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return // a read-only device: the widget shows, it doesn't log
        val choreId = parameters[WidgetKeys.CHORE_ID] ?: return
        val effort = parameters[WidgetKeys.CHORE_EFFORT] ?: 0
        val ep = WidgetLiveData.entryPoint(context)
        val today = LocalDate.now()
        runWidgetAction(context, refreshLive = { ChoresWidget().updateAll(context) }) {
            // Only award XP if the chore wasn't already marked done today (guards repeat taps).
            val alreadyDoneToday = ep.choreRepository().getAllChoresStream().firstOrNull().orEmpty()
                .find { it.id == choreId }?.lastDoneDate == today.toString()
            ep.choreRepository().updateLastDoneDate(choreId, today.toString())
            if (effort > 0 && !alreadyDoneToday) {
                runCatching { ep.grantXpUseCase().executeCustom(Attribute.END, effort.toDouble(), "Chore (widget)") }
            }
        }
    }
}
