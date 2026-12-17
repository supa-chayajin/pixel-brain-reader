package cloud.wafflecommons.pixelbrainreader.wear.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.wear.WearGraph
import cloud.wafflecommons.pixelbrainreader.wear.bridge.PendingView
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Queued
import cloud.wafflecommons.pixelbrainreader.wear.tile.Tap
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileTaps
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileUpdates
import cloud.wafflecommons.pixelbrainreader.wear.today.TodayTaps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * The app's Today and Session pages (14.1, WO5): what they draw from (the phone's last state, what
 * waits in the outbox, the phone's reach, as the tiles), and their taps. A tap is built against the
 * state with what waits applied, read afresh, one tap at a time, so two quick taps act as two (a second
 * mode tap moves on from the mode the first one left); it is kept in the outbox until the phone
 * answers, then sent. The tap's moment is taken as it is made.
 */
class HomeViewModel(private val graph: WearGraph) : ViewModel() {

    val inputs: StateFlow<TileUpdates.Inputs> = combine(graph.states.states, graph.outboxStates(), graph.link.reachable) { state, box, reachable ->
        TileUpdates.Inputs(state, box.pending, reachable, box.settled)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TileUpdates.Inputs(graph.states.states.value, emptyList(), graph.link.reachable.value))

    private val notKept = MutableStateFlow(false)

    /** The last tap couldn't be kept on the watch (its storage full): the page says so until a tap is kept. */
    val tapNotKept: StateFlow<Boolean> = notKept.asStateFlow()

    private val taps = Mutex()

    init {
        graph.scope.launch { graph.states.load() }
    }

    fun tickTask(taskId: String) = act { view, _, id, at -> TodayTaps.task(view, taskId, id, at) }

    fun tickHabit(habitId: String) = act { view, _, id, at -> TodayTaps.habit(view, habitId, id, at) }

    fun setHabitValue(habitId: String, value: Double) = act { view, _, id, at -> TodayTaps.habitValue(view, habitId, value, id, at) }

    fun cycleMode(from: String) = act { view, _, id, at -> TodayTaps.mode(view, from, id, at) }

    /** One of the Session page's taps, which are the Session tile's. */
    fun tap(tap: Tap) = act { view, pending, id, at -> TileTaps.action(tap, view, pending, id, at) }

    /**
     * Builds the action [build] gives for the view as it stands (null: nothing to do any more) and
     * queues it, in the graph's scope: a page closing right after a tap never drops it.
     */
    private fun act(build: (PendingView, List<WatchAction>, String, Long) -> WatchAction?) {
        val at = System.currentTimeMillis()
        graph.scope.launch {
            val queued = taps.withLock {
                val inputs = graph.tileInputs()
                val view = inputs.state?.let { PendingView.of(it, inputs.pending) } ?: return@withLock null
                val action = build(view, inputs.pending, UUID.randomUUID().toString(), at) ?: return@withLock null
                graph.link.queue(action)
            } ?: return@launch
            notKept.value = queued != Queued.KEPT
            if (queued != Queued.KEPT) {
                Log.w(TAG, "A tap wasn't queued: $queued")
                return@launch
            }
            try {
                // The running session's notification reads what waits: a Stop ends it at once.
                graph.sessions.refresh()
                graph.link.flush(fresh = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Kept already: the outbox tries again.
                Log.w(TAG, "Sending a tap failed: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        private const val TAG = "WatchPages"
        private const val STOP_TIMEOUT_MS = 5_000L

        /** The pages' factory: no reflection (R8). */
        fun factory(graph: WearGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(graph) }
        }
    }
}
