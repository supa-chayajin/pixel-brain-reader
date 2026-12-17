package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAck
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction

/** An action the phone answered: [applied] when it was applied (now or before), false when it never can be. */
/**
 * An answer the watch remembers: whether the phone [applied] the action [id], when, and the action's
 * [kind] as the wire names it (14.1, WO8: a refusal says what it refused; an older outbox file's
 * answers have none).
 */
data class Settled(val id: String, val applied: Boolean, val at: Long, val kind: String = "")

/**
 * The watch's outbox (v14, WO3; the minimum WO8 builds on): the actions waiting for the phone's
 * answer, in the order they were taken ([pending]), and the answers the watch remembers ([settled]),
 * so an action naming an earlier one knows whether it can go.
 */
data class OutboxState(
    val pending: List<WatchAction> = emptyList(),
    val settled: List<Settled> = emptyList()
)

/**
 * The outbox's rules, pure for the tests. Each action stays until the phone answers it: applied,
 * duplicate, read-only, rejected and unreadable settle it; failed, or no answer, keeps it for the
 * next flush. An action may name an earlier one (a check-in's details their check-in, a stop or a
 * keep its start, a prompt's answer the answer before): it waits until the phone applied that one,
 * and goes when that one was refused, since nothing can complete it.
 */
object Outbox {

    /** The answers remembered: as many as the phone's ledger keeps, for as long. */
    const val MAX_SETTLED = 500
    const val SETTLED_FOR_MS = 14L * 24 * 60 * 60 * 1000

    /** The earlier action [action] names (it can only be applied after that one); null when it names none. */
    fun namedBy(action: WatchAction): String? = when (action) {
        is WatchAction.MoodDetails -> action.checkIn
        is WatchAction.StopFocus -> action.startId
        is WatchAction.StopGame -> action.startId
        is WatchAction.KeepPlaying -> action.startId
        is WatchAction.Prompt -> action.after
        else -> null
    }

    /**
     * [state] with [action] at the end: once (an id already queued or answered changes nothing);
     * never when the action it names was refused; a check-in's new details replace the ones still
     * queued for it, since each carries everything picked so far.
     */
    fun enqueue(state: OutboxState, action: WatchAction, now: Long): OutboxState {
        val pruned = prune(state, now)
        if (pruned.pending.any { it.id == action.id } || pruned.settled.any { it.id == action.id }) return pruned
        val named = namedBy(action)
        if (named != null && pruned.settled.any { it.id == named && !it.applied }) return pruned
        val kept = if (action is WatchAction.MoodDetails) {
            pruned.pending.filterNot { it is WatchAction.MoodDetails && it.checkIn == action.checkIn }
        } else {
            pruned.pending
        }
        return pruned.copy(pending = kept + action)
    }

    /**
     * [state] once the phone answered [ack]: failed keeps the action for the next flush; any other
     * answer settles it, and a refusal (rejected, read-only, unreadable) also drops every queued
     * action that names it, and the ones naming those. An answer to an action no longer queued
     * changes nothing.
     */
    fun settle(state: OutboxState, ack: WatchAck, now: Long): OutboxState {
        if (ack.status.retry) return state
        val answered = state.pending.firstOrNull { it.id == ack.id } ?: return state
        val applied = ack.status == AckStatus.APPLIED || ack.status == AckStatus.DUPLICATE
        var pending = state.pending.filterNot { it.id == ack.id }
        val settled = state.settled.toMutableList()
        settled += Settled(ack.id, applied, now, kindOf(answered))
        if (!applied) {
            // Whatever names a refused action can never apply: it goes, and so does what names it.
            val refused = mutableSetOf(ack.id)
            while (true) {
                val orphans = pending.filter { namedBy(it) in refused }
                if (orphans.isEmpty()) break
                orphans.forEach { refused += it.id; settled += Settled(it.id, applied = false, at = now, kind = kindOf(it)) }
                pending = pending - orphans.toSet()
            }
        }
        return prune(OutboxState(pending, settled), now)
    }

    /**
     * The actions to send now, in their order: every queued action but the ones naming an action still
     * queued (not applied yet), which wait for it, and the ones a phone of [phoneVersion] can't read
     * (14.1, [BridgeVersions]: kept, unsent, never dropped, until a newer phone's state says it can; a
     * 14.0 phone or no state yet is 0). A refused one took the actions naming it along ([settle]); an
     * action naming one the watch no longer remembers goes, and the phone, which keeps the same
     * ledger, decides.
     */
    fun sendable(state: OutboxState, phoneVersion: Long = 0L): List<WatchAction> {
        val queued = state.pending.mapTo(HashSet()) { it.id }
        return state.pending.filter { action ->
            BridgeVersions.phoneReads(action, phoneVersion) && (namedBy(action)?.let { it !in queued } ?: true)
        }
    }

    /** [action]'s kind as the wire names it (WO8: what a refusal refused). */
    fun kindOf(action: WatchAction): String = when (action) {
        is WatchAction.LogMood -> "mood"
        is WatchAction.MoodDetails -> "mood_details"
        is WatchAction.ToggleTask -> "task"
        is WatchAction.ToggleHabit -> "habit"
        is WatchAction.SetHabitValue -> "habit_value"
        is WatchAction.CycleMode -> "mode"
        is WatchAction.StartFocus -> "focus_start"
        is WatchAction.StopFocus -> "focus_stop"
        is WatchAction.StartGame -> "game_start"
        is WatchAction.StopGame -> "game_stop"
        is WatchAction.KeepPlaying -> "keep_playing"
        is WatchAction.Prompt -> "prompt"
    }

    /** True when the phone applied the action [id] (now or before). */
    fun isApplied(state: OutboxState, id: String): Boolean = state.settled.any { it.id == id && it.applied }

    /** The answers within [SETTLED_FOR_MS] of [now], the newest [MAX_SETTLED]. */
    private fun prune(state: OutboxState, now: Long): OutboxState {
        val recent = state.settled.filter { now - it.at < SETTLED_FOR_MS }.takeLast(MAX_SETTLED)
        return if (recent.size == state.settled.size) state else state.copy(settled = recent)
    }
}
