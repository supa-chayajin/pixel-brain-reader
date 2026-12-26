package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeParseException

/** The blocks of Daily [WatchState] says the mode shows, in the phone's order (15.0); the default ones from an older phone. */
internal fun WatchState.shownBlocks(): List<String> = daily?.blocks?.takeIf { it.isNotEmpty() } ?: WatchBlockKeys.DEFAULT

/** A time as the bridge writes it ("14:00"), or null for none or one that can't be read. */
internal fun dayTime(text: String?): LocalTime? = try {
    text?.let(LocalTime::parse)
} catch (e: DateTimeParseException) {
    null
}

/**
 * What comes next today (15.0, the owner's answer of 2026-12-26), by the watch's clock: a timeline entry
 * still to come or an open task, whichever is first. An open task whose time has passed stays until it's
 * ticked, giving way to what starts within the hour ([SOON]); a task without a time comes after
 * everything that has one. Only from the blocks the mode shows. Pure.
 */
data class UpNext(
    val text: String,
    /** "16:30"; null for a task without a time. */
    val time: String?,
    /** The task a tick is for; null for a timeline entry. */
    val taskId: String?,
    /** Its time has passed: a task still to do. */
    val late: Boolean
) {
    private class Candidate(val at: LocalTime?, val time: String?, val taskId: String?, val text: String)

    companion object {
        /** How close a thing starts for it to go before a task that's late. */
        val SOON: Duration = Duration.ofMinutes(60)

        fun of(state: WatchState, now: LocalTime): UpNext? = pick(candidates(state), now)

        /** The later times today at which [of] answers something else. */
        fun changesAfter(state: WatchState, now: LocalTime): List<LocalTime> {
            val all = candidates(state)
            var last = pick(all, now)
            return all.mapNotNull { it.at }
                .flatMap { at -> listOfNotNull(at, at.minus(SOON).takeIf { it.isBefore(at) }) }
                .filter { it.isAfter(now) }
                .distinct()
                .sorted()
                .filter { moment ->
                    val next = pick(all, moment)
                    (next != last).also { last = next }
                }
        }

        /** The timeline before the tasks: at the same time, the entry goes first. */
        private fun candidates(state: WatchState): List<Candidate> {
            val blocks = state.shownBlocks()
            val moments = if (WatchBlockKeys.TIMELINE !in blocks) emptyList() else state.daily?.timeline.orEmpty().mapNotNull { moment ->
                dayTime(moment.time)?.let { Candidate(it, moment.time, null, moment.text) }
            }
            val tasks = if (WatchBlockKeys.TASKS !in blocks) emptyList() else state.tasks.items.filter { !it.done }.map { task ->
                val at = dayTime(task.time)
                Candidate(at, task.time.takeIf { at != null }, task.id, task.label)
            }
            return moments + tasks
        }

        private fun pick(all: List<Candidate>, now: LocalTime): UpNext? {
            val ahead = all.filter { it.at != null && it.at.isAfter(now) }.minByOrNull { it.at ?: LocalTime.MAX }
            val late = all.filter { it.taskId != null && it.at != null && !it.at.isAfter(now) }.maxByOrNull { it.at ?: LocalTime.MIN }
            val soon = ahead?.at?.let { Duration.between(now, it) <= SOON } == true
            val next = (if (soon) ahead else late ?: ahead) ?: all.firstOrNull { it.at == null } ?: return null
            return UpNext(next.text, next.time, next.taskId, late = next === late)
        }
    }
}
