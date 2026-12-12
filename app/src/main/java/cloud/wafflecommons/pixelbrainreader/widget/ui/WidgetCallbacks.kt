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
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickEnergy
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** Typed keys carried from a widget button into its [ActionCallback]. */
object WidgetKeys {
    val HABIT_ID = ActionParameters.Key<String>("habit_id")
    val HABIT_TARGET_DONE = ActionParameters.Key<Boolean>("habit_target_done")
    val TASK_ID = ActionParameters.Key<String>("task_id")
    val TASK_TARGET_DONE = ActionParameters.Key<Boolean>("task_target_done")
    val CHORE_ID = ActionParameters.Key<String>("chore_id")
    val CHORE_EFFORT = ActionParameters.Key<Int>("chore_effort")
    val MOOD_SCORE = ActionParameters.Key<Int>("mood_score")
    /** v14 (MM4): the energy's key (`MoodEnergy`) on the Mood widget's energy row. */
    val MOOD_ENERGY = ActionParameters.Key<String>("mood_energy")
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

internal fun moodLabel(score: Int): String = when (score) {
    1 -> "Awful"; 2 -> "Bad"; 3 -> "Okay"; 4 -> "Good"; else -> "Great"
}

/**
 * When the Mood widget's energy row was last tapped (an energy or Skip), in this process (v14, MM4): set
 * before anything can draw the faces again, so the same double tap's second half, landing on a face, is
 * known ([MoodQuickEnergy.faceIsDoubleTap]). The callbacks all run in the app's process.
 */
private object EnergyRowTaps {
    @Volatile
    var lastAtMillis = 0L
}

/**
 * Logs a one-tap mood entry (score 1..5) for right now, awards MOOD_LOGGED XP, then asks its energy
 * for [MoodQuickEnergy.ASK_MINUTES] (v14, MM4: the widget shows Low / Medium / High and Skip).
 */
class MoodLogCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return // a read-only device: the widget shows, it doesn't log
        val score = parameters[WidgetKeys.MOOD_SCORE] ?: return
        // v14 (MM4): an energy or a Skip just put the faces back: this is its double tap, not a check-in.
        if (MoodQuickEnergy.faceIsDoubleTap(EnergyRowTaps.lastAtMillis, System.currentTimeMillis())) return
        val ep = WidgetLiveData.entryPoint(context)
        val today = LocalDate.now()
        val now = LocalTime.now()
        val time = String.format(Locale.ROOT, "%02d:%02d", now.hour, now.minute) // ROOT: persisted key, must stay ASCII
        runWidgetAction(context, refreshLive = { MoodWidget().updateAll(context) }) {
            // An accidental same-minute, same-score double tap (two taps racing included) is written
            // once and earns once: the repository checks the day's file under its write lock.
            // Genuinely different check-ins a day are still allowed.
            val entry = MoodEntry(time = time, score = score, label = moodLabel(score), activities = emptyList(), note = null)
            val checkIn = ep.moodRepository().addQuickCheckIn(today, entry)
            if (checkIn.written) {
                runCatching { ep.grantXpUseCase().execute("mood_widget", XpActionType.MOOD_LOGGED) }
            }
            // v14 (MM4): the energy next, for that check-in (a repeated tap's: the one already there).
            if (MoodEntryIds.isValid(checkIn.entry.id) && checkIn.entry.energy == null) {
                val asked = MoodQuickEnergy.encode(MoodQuickEnergy.Pending(today, checkIn.entry.id, score, System.currentTimeMillis()))
                ep.userPreferencesRepository().setMoodWidgetEnergy(asked)
                ep.widgetUpdateManager().scheduleMoodEnergyEnd(asked)
            }
        }
    }
}

/**
 * The energy tapped on the Mood widget (v14, MM4): written into the check-in the widget asks about
 * (`MoodRepository.setEnergy`, by its id; only the energy changes), then the faces again
 * ([MoodQuickEnergy.energyTap]: the face's own double tap is ignored; with no question kept, the faces
 * are only drawn again). A write that fails keeps the question up, to try again; a check-in gone ends it.
 */
class MoodEnergyCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (VaultWriteGate.refuses()) return
        val energy = MoodEnergy.fromKey(parameters[WidgetKeys.MOOD_ENERGY]) ?: return
        val ep = WidgetLiveData.entryPoint(context)
        val preferences = ep.userPreferencesRepository()
        val raw = preferences.moodWidgetEnergy.firstOrNull()
        val asked = MoodQuickEnergy.decode(raw)
        val now = System.currentTimeMillis()
        val tap = MoodQuickEnergy.energyTap(asked, now)
        if (tap == MoodQuickEnergy.EnergyTap.IGNORE) return
        EnergyRowTaps.lastAtMillis = now
        runWidgetAction(context, refreshLive = { MoodWidget().updateAll(context) }) {
            if (tap == MoodQuickEnergy.EnergyTap.WRITE && asked != null) {
                val original = MoodEntry(time = "", score = asked.score, label = "", activities = emptyList(), id = asked.entryId)
                if (ep.moodRepository().setEnergy(asked.date, original, energy) is MoodWrite.Failed) return@runWidgetAction
            }
            if (raw != null) preferences.clearMoodWidgetEnergy(raw)
        }
    }
}

/** Skip on the Mood widget's energy question (v14, MM4): the check-in stays without energy; the faces again. */
class MoodEnergySkipCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        EnergyRowTaps.lastAtMillis = System.currentTimeMillis()
        val ep = WidgetLiveData.entryPoint(context)
        val preferences = ep.userPreferencesRepository()
        try {
            preferences.moodWidgetEnergy.firstOrNull()?.let { preferences.clearMoodWidgetEnergy(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WidgetCallback", "The Mood widget's energy question not skipped: ${e.javaClass.simpleName}")
        }
        runCatching { MoodWidget().updateAll(context) }
    }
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
