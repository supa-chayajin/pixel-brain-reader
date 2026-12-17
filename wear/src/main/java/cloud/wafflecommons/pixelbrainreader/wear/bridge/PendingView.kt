package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState

/**
 * The phone's last state with the taps still waiting for it applied (14.1, WO3b; the owner's Q48: a tap
 * shows done at once, marked until the phone answers), which the tiles draw. [waiting] says which
 * parts a waiting tap changed, so each can carry the mark, and how many taps wait in all. Pure.
 */
data class PendingView(val state: WatchState, val waiting: Waiting) {

    /** What waits for the phone, by part. */
    data class Waiting(
        val tasks: Boolean = false,
        val habits: Boolean = false,
        val mode: Boolean = false,
        val focus: Boolean = false,
        val game: Boolean = false,
        /** Every action still in the outbox, the kinds no tile shows included (a check-in, its details). */
        val count: Int = 0
    )

    companion object {

        /**
         * [state] with [pending] applied in the order they were taken, each as the phone would apply it
         * (a tick, the next mode, a session started at its tap or stopped, a habit's number); a tap the
         * state no longer allows (a task gone, a session already running) changes nothing but its count.
         */
        fun of(state: WatchState, pending: List<WatchAction>): PendingView {
            var view = state
            var waiting = Waiting(count = pending.size)
            for (action in pending) {
                when (action) {
                    is WatchAction.ToggleTask -> {
                        view = withTask(view, action.taskId, action.done)
                        waiting = waiting.copy(tasks = true)
                    }
                    is WatchAction.ToggleHabit -> {
                        view = withHabit(view, action.habitId) { it.copy(done = action.done) }
                        waiting = waiting.copy(habits = true)
                    }
                    is WatchAction.SetHabitValue -> {
                        view = withHabit(view, action.habitId) { habit ->
                            // The phone's rule (HabitValues.statusOf): done once the number reaches the target.
                            habit.copy(value = action.value, done = habit.target?.let { action.value >= it } ?: habit.done)
                        }
                        waiting = waiting.copy(habits = true)
                    }
                    is WatchAction.CycleMode -> {
                        val from = action.from ?: view.mode.current
                        // The mode the tap left until its next change, which only the phone knows.
                        WatchModeKeys.next(from)?.let { view = view.copy(mode = view.mode.copy(current = it, until = null)) }
                        waiting = waiting.copy(mode = true)
                    }
                    is WatchAction.StartFocus -> {
                        if (view.sessions.focus?.isOver(action.at) != false) {
                            view = view.copy(sessions = view.sessions.copy(focus = WatchFocus(action.at, action.minutes)))
                        }
                        waiting = waiting.copy(focus = true)
                    }
                    is WatchAction.StopFocus -> {
                        view = view.copy(sessions = view.sessions.copy(focus = null))
                        waiting = waiting.copy(focus = true)
                    }
                    is WatchAction.StartGame -> {
                        if (view.sessions.game?.isOver(action.at) != false) {
                            val game = WatchGame(startedAt = action.at, title = view.sessions.nextGame.orEmpty())
                            view = view.copy(sessions = view.sessions.copy(game = game))
                        }
                        waiting = waiting.copy(game = true)
                    }
                    is WatchAction.StopGame -> {
                        view = view.copy(sessions = view.sessions.copy(game = null))
                        waiting = waiting.copy(game = true)
                    }
                    is WatchAction.KeepPlaying -> {
                        view = view.copy(sessions = view.sessions.copy(game = view.sessions.game?.copy(askedAt = null, answerBy = null)))
                        waiting = waiting.copy(game = true)
                    }
                    is WatchAction.LogMood, is WatchAction.MoodDetails, is WatchAction.Prompt -> Unit
                }
            }
            return PendingView(view, waiting)
        }

        private fun withTask(state: WatchState, id: String, done: Boolean): WatchState {
            val task = state.tasks.items.firstOrNull { it.id == id } ?: return state
            if (task.done == done) return state
            val step = if (done) 1 else -1
            val tasks = state.tasks.copy(
                done = (state.tasks.done + step).coerceAtLeast(0),
                open = (state.tasks.open - step).coerceAtLeast(0),
                items = state.tasks.items.map { if (it.id == id) it.copy(done = done) else it }
            )
            return state.copy(tasks = tasks)
        }

        private fun withHabit(state: WatchState, id: String, change: (WatchHabit) -> WatchHabit): WatchState {
            val habit = state.habits.items.firstOrNull { it.id == id } ?: return state
            val changed = change(habit)
            if (changed == habit) return state
            val step = when {
                changed.done && !habit.done -> 1
                !changed.done && habit.done -> -1
                else -> 0
            }
            val habits = state.habits.copy(
                done = (state.habits.done + step).coerceIn(0, state.habits.total.coerceAtLeast(0)),
                items = state.habits.items.map { if (it.id == id) changed else it }
            )
            return state.copy(habits = habits)
        }
    }
}

/**
 * A Focus over by time at [at] (14.1 review): the looks show Start once its end has passed, before the
 * phone's next state says so, so a Start tapped then must act.
 */
internal fun WatchFocus.isOver(at: Long): Boolean = at >= endsAt

/** A game over by time at [at]: a "Still playing?" left unanswered ends it when the answer was due (the phone's rule). */
internal fun WatchGame.isOver(at: Long): Boolean = answerBy?.let { at >= it } == true
