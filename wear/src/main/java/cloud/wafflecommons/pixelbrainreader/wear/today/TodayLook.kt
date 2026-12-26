package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchRecoveryKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.mood.LastMood
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import cloud.wafflecommons.pixelbrainreader.wear.tile.VitalsTileLook
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The app's Today page (14.1, WO5; 15.0, the owner's answers of 2026-12-26): the whole of Daily, in the
 * order of the phone and only what its mode shows ([WatchBlockKeys]), from the state with what waits
 * applied (Q48: a tap shows done at once, its row marked until the phone answers). A block with nothing
 * in it is left out. The day's tasks and habits are ticked here, everything else is read. A measurable
 * habit opens its number on a 14.1 phone; a 14.0 phone, which can't read a number, ticks it as a plain
 * habit (its target filled, as the widget does). A habit the phone counts itself (automatic) shows,
 * never ticked here. On a read-only phone everything shows and nothing can be tapped. Pure, for the tests.
 */
data class TodayLook(
    /** "Saturday 26 December", by the watch's clock. */
    val date: String,
    /** The day's blocks, top to bottom; empty before today's state. */
    val blocks: List<Block>,
    /** "Waiting for the phone" before today's state, "Read-only phone" on a read-only one. */
    val notice: String?,
    val away: String?
) {
    /** The habits the page shows, wherever their block is (the number page is opened from one). */
    val habits: List<Habit> get() = blocks.filterIsInstance<Habits>().flatMap { it.items }

    /** One of Daily's blocks as the page draws it. */
    sealed interface Block

    /** The day's forecast: its high ("10°") and its sky ("Rainy", blank when unknown). */
    data class Weather(val emoji: String, val temperature: String, val sky: String) : Block

    /** The last check-in, last night and today's figures, and the recovery verdict ("Recovery: as usual"). */
    data class Vitals(val mood: Mood?, val figures: List<Figure>, val recovery: String?) : Block

    /**
     * Today's last check-in: "Good", "14:20 · 2 today"; without one, "No check-in yet". [tappable] opens
     * the Mood page (a read-only phone would refuse a check-in).
     */
    data class Mood(val face: String?, val title: String, val detail: String, val marked: Boolean, val tappable: Boolean)

    /** One figure with its label: "7h12", "sleep"; [spoken] what TalkBack reads. */
    data class Figure(val value: String, val label: String, val spoken: String)

    /** Today's tasks, open ones first; [count] "3/7", [more] the ones the phone didn't list (20 at most). */
    data class Tasks(val items: List<Task>, val count: String?, val more: Int) : Block

    /** Today's habits; [count] "2/5", [more] the ones the phone didn't list. */
    data class Habits(val items: List<Habit>, val count: String?, val more: Int) : Block

    /** The day's timeline by time; [earlier] entries before it stay on the phone. */
    data class Timeline(val entries: List<Entry>, val earlier: Int) : Block

    /** A timeline entry, quieter once [past]. */
    data class Entry(val time: String, val text: String, val past: Boolean)

    /** What's due today or overdue, the chores as one line at the end; [more] stay on the phone. */
    data class Due(val items: List<DueRow>, val more: Int) : Block

    /** "Renew the passport", "Papers", "2 days late" ([late] sets it in the error colour) or "today". */
    data class DueRow(val title: String, val context: String, val whenDue: String, val late: Boolean)

    data class Gratitude(val lines: List<String>) : Block

    data class Mantra(val text: String) : Block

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
        const val NO_CHECK_IN = "No check-in yet"

        fun of(glance: TileGlance): TodayLook {
            val now = glance.now.atZone(glance.zone)
            val date = DATE.format(now)
            val view = glance.today ?: return TodayLook(date, emptyList(), TileGlance.WAITING_FOR_PHONE, glance.away)
            val state = view.state
            val blocks = state.shownBlocks().distinct().mapNotNull { key ->
                when (key) {
                    WatchBlockKeys.WEATHER -> state.daily?.weather?.let { Weather(it.emoji, it.temperature, it.sky) }
                    WatchBlockKeys.VITALS -> vitals(glance, state)
                    WatchBlockKeys.TASKS -> tasks(glance, state)
                    WatchBlockKeys.HABITS -> habits(glance, state)
                    WatchBlockKeys.TIMELINE -> timeline(state, now.toLocalTime())
                    WatchBlockKeys.DUE -> due(state)
                    WatchBlockKeys.GRATITUDE -> state.daily?.gratitude?.takeIf { it.isNotEmpty() }?.let(::Gratitude)
                    WatchBlockKeys.MANTRA -> state.daily?.mantra?.takeIf { it.isNotBlank() }?.let(::Mantra)
                    // A block of a newer phone's that this version can't draw.
                    else -> null
                }
            }
            return TodayLook(date, blocks, if (state.readOnly) TileGlance.READ_ONLY else null, glance.away)
        }

        /** When the page changes by itself after [glance]'s moment: an entry of the timeline goes by, the steps' hour is up. */
        fun changesAfter(glance: TileGlance): List<Instant> {
            val state = glance.today?.state ?: return emptyList()
            val day = glance.now.atZone(glance.zone).toLocalDate()
            val moments = state.daily?.timeline.orEmpty().mapNotNull { dayTime(it.time)?.atDate(day)?.atZone(glance.zone)?.toInstant() }
            return (moments + VitalsTileLook.changesAfter(glance)).filter { it.isAfter(glance.now) }
        }

        /** Nothing of it under screen-share safe: the phone sends no vitals then, and a check-in made here hides too. */
        private fun vitals(glance: TileGlance, state: WatchState): Vitals? {
            if (state.mode.screenShareSafe) return null
            val look = VitalsTileLook.of(glance)
            val measured = state.vitals
            val figures = listOfNotNull(
                look.sleep?.let { Figure(it, "sleep", "Slept $it last night") },
                look.steps?.let { Figure(it, listOfNotNull("steps", look.stepsAt).joinToString(" "), "$it steps" + (look.stepsAt?.let { at -> ", read $at" } ?: "")) },
                measured?.hrvMs?.takeIf { it > 0 }?.let { Figure("$it ms", "HRV", "Heart rate variability $it milliseconds") },
                measured?.restingHeartRate?.takeIf { it > 0 }?.let { Figure("$it", "resting HR", "Resting heart rate $it") }
            )
            val last = LastMood.of(state, glance.now.atZone(glance.zone).toLocalDate(), glance.pending, glance.zone)
            val mood = when {
                last != null -> Mood(last.face, last.said, "${last.time} · ${last.count} today", last.waiting, tappable = !state.readOnly)
                state.readOnly -> null
                else -> Mood(null, NO_CHECK_IN, ADD_ONE, marked = false, tappable = true)
            }
            val recovery = measured?.recoveryLevel?.let { recovery(it) }
            if (mood == null && figures.isEmpty() && recovery == null) return null
            return Vitals(mood, figures, recovery)
        }

        /** The verdict in a sentence of its own; the Vitals tile's words are shorter. */
        private fun recovery(level: String): String? = when (level) {
            WatchRecoveryKeys.USUAL -> "Recovery: as usual"
            else -> VitalsTileLook.recoveryWords(level)?.let { "Recovery: ${it.lowercase(Locale.ROOT)}" }
        }

        private fun tasks(glance: TileGlance, state: WatchState): Tasks? {
            val waiting = glance.pending.filterIsInstance<WatchAction.ToggleTask>().mapTo(HashSet()) { it.taskId }
            // The phone's order, open ones first: a task ticked here moves down at once.
            val items = state.tasks.items.sortedBy { it.done }.map {
                Task(it.id, BridgeText.line(it.label, LABEL), it.time?.takeIf { time -> time.isNotBlank() }, it.done, it.id in waiting, !state.readOnly)
            }
            val total = state.tasks.open + state.tasks.done
            if (items.isEmpty() && total <= 0) return null
            return Tasks(items, if (total > 0) "${state.tasks.done}/$total" else null, (total - items.size).coerceAtLeast(0))
        }

        private fun habits(glance: TileGlance, state: WatchState): Habits? {
            val waiting = glance.pending.mapNotNullTo(HashSet()) {
                when (it) {
                    is WatchAction.ToggleHabit -> it.habitId
                    is WatchAction.SetHabitValue -> it.habitId
                    else -> null
                }
            }
            val numbers = state.phoneVersionCode >= BridgeVersions.V14_1
            val items = state.habits.items.map {
                Habit(
                    id = it.id,
                    title = BridgeText.line(it.title, LABEL),
                    done = it.done,
                    automatic = it.automatic,
                    number = if (numbers) HabitNumber.of(it) else null,
                    marked = it.id in waiting,
                    tappable = !state.readOnly && !it.automatic
                )
            }
            val total = state.habits.total
            if (items.isEmpty() && total <= 0) return null
            return Habits(items, if (total > 0) "${state.habits.done}/$total" else null, (total - items.size).coerceAtLeast(0))
        }

        private fun timeline(state: WatchState, now: LocalTime): Timeline? {
            val daily = state.daily ?: return null
            if (daily.timeline.isEmpty()) return null
            return Timeline(daily.timeline.map { Entry(it.time, it.text, past = dayTime(it.time)?.isAfter(now) == false) }, daily.earlier)
        }

        private fun due(state: WatchState): Due? {
            val due = state.daily?.due ?: return null
            val chores = due.chores?.let {
                DueRow(if (it.count == 1) "1 chore due" else "${it.count} chores due", it.rooms, whenDue(it.daysLate), it.daysLate > 0)
            }
            val rows = due.items.map { DueRow(it.text, it.context, whenDue(it.daysLate), it.daysLate > 0) } + listOfNotNull(chores)
            return if (rows.isEmpty()) null else Due(rows, due.more)
        }

        /** As Daily's block says it. */
        private fun whenDue(daysLate: Int): String = when {
            daysLate <= 0 -> "today"
            daysLate == 1 -> "1 day late"
            else -> "$daysLate days late"
        }

        private const val LABEL = 60
        private const val ADD_ONE = "Tap to add one"
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.US)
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
}
