package cloud.wafflecommons.pixelbrainreader.wear.mood

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.wear.WearGraph
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Queued
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * The Mood screen's check-in (v14, WO3; the owner's Q33): the face is logged at once, once (the draft
 * lives in the saved state, so a recreation never logs it again), then each page's picks; Save and
 * leaving send the rest as the check-in's details, everything picked so far, never the same twice.
 * The actions go through the watch's outbox, in the app's scope, so a screen closing never drops one;
 * a face the outbox couldn't keep brings the faces back with a line saying so.
 */
class MoodViewModel(private val graph: WearGraph, private val saved: SavedStateHandle) : ViewModel() {

    private val state = MutableStateFlow(MoodDraftCodec.decode(saved[KEY]) ?: MoodDraft())
    private var advance: Job? = null

    val draft: StateFlow<MoodDraft> = state.asStateFlow()

    val vocabulary: StateFlow<MoodVocabulary> = graph.states.states
        .map { MoodVocabulary.of(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodVocabulary.of(graph.states.states.value))

    init {
        graph.scope.launch { graph.states.load() }
    }

    /**
     * The face [score] picked (on the face page, or tapped on the Mood tile): the check-in is queued
     * now, whatever happens next. Nothing once a check-in exists, nor on a read-only phone.
     */
    fun pickFace(score: Int) {
        if (state.value.checkIn != null || score !in 1..5 || vocabulary.value.readOnly) return
        val id = UUID.randomUUID().toString()
        val at = System.currentTimeMillis()
        update { MoodFlow.logged(it, id, score, at) }
        queue(WatchAction.LogMood(id = id, at = at, score = score)) {
            // Not kept: the rest of a check-in that isn't there is never asked; the faces come back with a line.
            if (state.value.checkIn == id) {
                advance?.cancel()
                update { MoodDraft(notKept = true) }
            }
        }
    }

    /** The energy [key] picked or taken back; a pick moves on after a moment unless [autoAdvance] is off (TalkBack). */
    fun pickEnergy(key: String, autoAdvance: Boolean) {
        // A second tap takes the pick back: the move the first one started must not happen.
        advance?.cancel()
        val before = state.value
        update { MoodFlow.pickEnergy(it, key, vocabulary.value) }
        if (state.value.energy != null && state.value.energy != before.energy) advanceLater(MoodStep.ENERGY, autoAdvance)
    }

    /** The closer quadrant [key] picked or taken back. */
    fun pickCloser(key: String, autoAdvance: Boolean) {
        advance?.cancel()
        val before = state.value
        update { MoodFlow.pickCloser(it, key, vocabulary.value) }
        if (state.value.pick != null && state.value.pick != before.pick) advanceLater(MoodStep.CLOSER, autoAdvance)
    }

    fun toggleWord(key: String) = update { MoodFlow.toggleWord(it, key) }

    fun toggleTag(tag: String) = update { MoodFlow.toggleTag(it, tag) }

    /** Skip or Next: the next page. */
    fun next() {
        advance?.cancel()
        update { draft -> MoodFlow.next(draft, vocabulary.value)?.let { draft.copy(step = it) } ?: draft }
    }

    /** A swipe back: the page before. */
    fun back() {
        advance?.cancel()
        update { draft -> MoodFlow.previous(draft, vocabulary.value)?.let { draft.copy(step = it) } ?: draft }
    }

    /** Save, on any page: the details go; the screen then closes. */
    fun save() {
        advance?.cancel()
        sendDetails()
    }

    /** The screen leaves (closed, swiped away, the watch face back): what was picked is kept. */
    fun leave() = sendDetails()

    /**
     * The check-in ends in the app (14.1, WO5: Save, or a swipe back from its first page): what was
     * picked goes, and the faces come back, so the app's pager shows again on the Mood page.
     */
    fun finish() {
        advance?.cancel()
        sendDetails()
        update { MoodDraft() }
    }

    /**
     * The screen comes back: a check-in held too long ([MoodFlow.expired]) is finished, what was
     * picked sent, and the screen starts over on the faces; a line about a face not kept goes.
     */
    fun onScreenStart() {
        val draft = state.value
        if (MoodFlow.expired(draft, Instant.now(), ZoneId.systemDefault())) {
            advance?.cancel()
            sendDetails()
            update { MoodDraft() }
        } else if (draft.notKept) {
            update { it.copy(notKept = false) }
        }
    }

    private fun sendDetails() {
        val draft = state.value
        val details = MoodFlow.details(draft, UUID.randomUUID().toString(), System.currentTimeMillis()) ?: return
        val signature = MoodFlow.signature(details)
        if (signature == draft.sent) return
        update { it.copy(sent = signature) }
        queue(details) {
            // Not kept: the next Save or leave tries again.
            if (state.value.sent == signature) update { it.copy(sent = draft.sent) }
        }
    }

    /**
     * Queues [action] in the app's scope (a screen closing never drops it); [onNotKept] runs on the
     * screen, while it is there, when the outbox couldn't take it.
     */
    private fun queue(action: WatchAction, onNotKept: () -> Unit) {
        val queued = graph.scope.async { graph.link.enqueue(action) }
        viewModelScope.launch {
            val result = try {
                queued.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Thrown after the outbox kept it (sending it failed): the outbox tries again.
                Log.w(TAG, "Sending an action failed: ${e.javaClass.simpleName}")
                return@launch
            }
            if (result != Queued.KEPT) {
                Log.w(TAG, "An action wasn't queued: $result")
                onNotKept()
            }
        }
    }

    private fun advanceLater(from: MoodStep, autoAdvance: Boolean) {
        advance?.cancel()
        if (!autoAdvance) return
        advance = viewModelScope.launch {
            delay(MoodFlow.AUTO_ADVANCE_MS)
            if (MoodFlow.shown(state.value, vocabulary.value) == from) next()
        }
    }

    private fun update(change: (MoodDraft) -> MoodDraft) {
        val after = change(state.value)
        if (after == state.value) return
        state.value = after
        saved[KEY] = MoodDraftCodec.encode(after)
    }

    companion object {
        private const val KEY = "mood_draft"
        private const val TAG = "MoodScreen"

        /** The screens' factory: no reflection (R8), the saved state from the screen. */
        fun factory(graph: WearGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { MoodViewModel(graph, createSavedStateHandle()) }
        }
    }
}
