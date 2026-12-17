package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The app's Today page (14.1, WO5; RFC-010 §3, W11): the mode button, today's open tasks then the done
 * ones, and the habits, from the state with what waits applied (Q48: a tap shows done at once, its row
 * marked until the phone answers). A measurable habit opens its number on a 14.1 phone; a 14.0 phone,
 * which can't read a number, ticks it as a plain habit (its target filled, as the widget does). A
 * habit the phone counts itself (automatic) shows, never ticked here. On a read-only phone everything
 * shows and nothing can be tapped. Pure, for the tests.
 */
data class TodayLook(
    /** The current mode; null on a read-only phone, or before today's state. */
    val mode: Mode?,
    val tasks: List<Task>,
    val habits: List<Habit>,
    /** "3/7": today's tasks done of all (the phone lists 20 at most), null without any. */
    val taskCount: String?,
    /** "2/5": today's habits done of all, null without any. */
    val habitCount: String?,
    /** "Waiting for the phone" before today's state, "Read-only phone" on a read-only one. */
    val notice: String?,
    val away: String?
) {
    /** The mode button: [label] and [icon], [next] the mode a tap moves to, [marked] while a change waits. */
    data class Mode(val key: String, val label: String, val icon: String, val next: String?, val marked: Boolean)

    data class Task(val id: String, val label: String, val time: String?, val done: Boolean, val marked: Boolean, val tappable: Boolean)

    data class Habit(
        val id: String,
        val title: String,
        val done: Boolean,
        val automatic: Boolean,
        /** A measurable habit's number, on a phone that reads it: the row opens the number page. */
        val number: HabitNumber?,
        val marked: Boolean,
        val tappable: Boolean
    )

    companion object {
        const val TITLE = "Today"

        fun of(glance: TileGlance): TodayLook {
            val view = glance.today ?: return TodayLook(null, emptyList(), emptyList(), null, null, TileGlance.WAITING_FOR_PHONE, glance.away)
            val state = view.state
            val readOnly = state.readOnly
            val waitingTasks = glance.pending.filterIsInstance<WatchAction.ToggleTask>().mapTo(HashSet()) { it.taskId }
            val waitingHabits = glance.pending.mapNotNullTo(HashSet()) {
                when (it) {
                    is WatchAction.ToggleHabit -> it.habitId
                    is WatchAction.SetHabitValue -> it.habitId
                    else -> null
                }
            }
            // The phone's order, open ones first: a task ticked here moves down at once.
            val tasks = state.tasks.items.sortedBy { it.done }.map {
                Task(it.id, BridgeText.line(it.label, LABEL), it.time?.takeIf { time -> time.isNotBlank() }, it.done, it.id in waitingTasks, !readOnly)
            }
            val numbers = state.phoneVersionCode >= BridgeVersions.V14_1
            val habits = state.habits.items.map {
                Habit(
                    id = it.id,
                    title = BridgeText.line(it.title, LABEL),
                    done = it.done,
                    automatic = it.automatic,
                    number = if (numbers) HabitNumber.of(it) else null,
                    marked = it.id in waitingHabits,
                    tappable = !readOnly && !it.automatic
                )
            }
            val styles = state.mode.styles
            val style = styles.firstOrNull { it.key == state.mode.current }
            val next = WatchModeKeys.next(state.mode.current)?.let { key -> styles.firstOrNull { it.key == key } }
            val mode = if (readOnly || style == null) {
                null
            } else {
                Mode(style.key, BridgeText.line(style.label, MODE_LABEL), style.icon, next?.let { BridgeText.line(it.label, MODE_LABEL) }, view.waiting.mode)
            }
            val taskTotal = state.tasks.open + state.tasks.done
            val taskCount = if (taskTotal > 0) "${state.tasks.done}/$taskTotal" else null
            val habitCount = if (state.habits.total > 0) "${state.habits.done}/${state.habits.total}" else null
            return TodayLook(mode, tasks, habits, taskCount, habitCount, if (readOnly) TileGlance.READ_ONLY else null, glance.away)
        }

        private const val LABEL = 60
        private const val MODE_LABEL = 16
    }
}

/**
 * A measurable habit's number on the watch (14.1, WO5): today's [value] toward its [target], stepped
 * by the phone's [step] (`HabitValues.stepOf`: 250 for ml, mg and g, else 1). The stepper runs from 0
 * to [top]: twice the target, and always a few steps past the value. Pure.
 */
data class HabitNumber(val value: Double, val target: Double, val unit: String, val step: Double) {

    /** The stepper's top, a whole number of steps, within the bridge's bound. */
    val top: Double
        get() {
            val wanted = max(target * 2, value + step * EXTRA_STEPS)
            return (ceil(wanted / step) * step).coerceAtMost(WatchActions.MAX_HABIT_VALUE)
        }

    /** The stepper's steps between 0 and [top] (both ends left out, as the stepper counts them). */
    val steps: Int get() = ((top / step).toInt() - 1).coerceAtLeast(0)

    /** "1,500 / 2,000 ml" for [shown]. */
    fun text(shown: Double = value): String = "${format(shown)} / ${format(target)}" + if (unit.isNotBlank()) " $unit" else ""

    /** What TalkBack reads for [shown]: "1,500 of 2,000 ml". */
    fun spoken(shown: Double = value): String = "${format(shown)} of ${format(target)}" + if (unit.isNotBlank()) " $unit" else ""

    /** Whether [shown] is a change worth sending. */
    fun changed(shown: Double): Boolean = abs(shown - value) >= step / 2

    /** The stepper's [shown] value on its nearest step, between 0 and [top]: the number sent, never a float's tail. */
    fun snap(shown: Double): Double = (Math.round(shown / step) * step).coerceIn(0.0, top)

    companion object {
        /** A habit's number, or null for one without a target. */
        fun of(habit: WatchHabit): HabitNumber? {
            val target = habit.target?.takeIf { it.isFinite() && it > 0.0 } ?: return null
            val step = habit.step.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
            return HabitNumber(habit.value.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0, target, habit.unit, step)
        }

        private const val EXTRA_STEPS = 4

        fun format(value: Double): String {
            val format = NumberFormat.getNumberInstance(Locale.US)
            format.maximumFractionDigits = if (value % 1.0 == 0.0) 0 else 2
            return format.format(value)
        }
    }
}

/**
 * What a tap on the Today page sends, when it still applies to what the page showed (14.1, WO5): null
 * on a read-only phone or once the thing tapped is gone, so a tap answered late never acts on
 * something else. Pure.
 */
object TodayTaps {

    /** A task ticked or unticked: the opposite of what the page showed. */
    fun task(view: PendingView, taskId: String, id: String, at: Long): WatchAction? {
        if (view.state.readOnly) return null
        val task = view.state.tasks.items.firstOrNull { it.id == taskId } ?: return null
        return WatchAction.ToggleTask(id, at, taskId = task.id, done = !task.done)
    }

    /**
     * A habit ticked or unticked; never an automatic one, nor a measurable one on a phone that reads a
     * number (that one opens its number page).
     */
    fun habit(view: PendingView, habitId: String, id: String, at: Long): WatchAction? {
        val state = view.state
        if (state.readOnly) return null
        val habit = state.habits.items.firstOrNull { it.id == habitId } ?: return null
        if (habit.automatic) return null
        if (state.phoneVersionCode >= BridgeVersions.V14_1 && HabitNumber.of(habit) != null) return null
        return WatchAction.ToggleHabit(id, at, habitId = habit.id, done = !habit.done)
    }

    /** A measurable habit's number, on a phone that reads it; nothing when [value] is what the phone has. */
    fun habitValue(view: PendingView, habitId: String, value: Double, id: String, at: Long): WatchAction? {
        val state = view.state
        if (state.readOnly || state.phoneVersionCode < BridgeVersions.V14_1) return null
        val habit = state.habits.items.firstOrNull { it.id == habitId } ?: return null
        if (habit.automatic) return null
        val number = HabitNumber.of(habit) ?: return null
        if (!value.isFinite() || value < 0.0 || value > WatchActions.MAX_HABIT_VALUE || !number.changed(value)) return null
        return WatchAction.SetHabitValue(id, at, habitId = habit.id, value = value)
    }

    /** The next mode, from the mode the page showed. */
    fun mode(view: PendingView, from: String, id: String, at: Long): WatchAction? {
        if (view.state.readOnly || view.state.mode.current != from || WatchModeKeys.next(from) == null) return null
        return WatchAction.CycleMode(id, at, from = from)
    }
}
