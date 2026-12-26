package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.mood.LastMood
import cloud.wafflecommons.pixelbrainreader.wear.today.UpNext
import cloud.wafflecommons.pixelbrainreader.wear.today.shownBlocks
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the Today tile shows (14.1, WO3b; 15.0, the owner's look of 2026-12-26, "every figure"): the
 * day's forecast and date as its title, two rows of figures (the tasks, the habits and what's due; the
 * last mood, the sleep and the steps), what comes next (a tap ticks a task), and the phone-away line.
 * Only what the mode shows on Daily, and neither mood nor health under screen-share safe. A figure a
 * waiting tap changed carries the mark. On a read-only phone everything shows and nothing can be
 * tapped. Pure, for the tests.
 */
data class TodayTileLook(
    /** "🌧️ 10°"; null without today's forecast. */
    val weather: String?,
    /** "Sat 26 Dec", by the watch's clock. */
    val date: String,
    /** The figures, a row each; empty before today's state: the tile then says [notice] alone. */
    val rows: List<List<Figure>>,
    val next: Next?,
    val away: String?,
    /** "Waiting for the phone", or "Read-only phone" under the rest. */
    val notice: String?
) {
    /** One box: what it shows over its [label], and what TalkBack reads. */
    sealed interface Figure {
        val label: String
        val description: String
    }

    /** "3/7": [done] of [total], its ring at done ÷ total, [marked] while a tap on it waits. */
    data class Count(val done: Int, val total: Int, override val label: String, val marked: Boolean) : Figure {
        val text: String get() = "$done/$total"
        val progress: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
        override val description: String get() = "$done of $total $label done" + if (marked) ", waiting for the phone" else ""
    }

    /** "7h12", "6,240", "3": a figure in its [tone]. */
    data class Number(val value: String, override val label: String, override val description: String, val tone: Tone = Tone.PLAIN) : Figure

    /** [WARM]: something is due. [QUIET]: not measured, or read over an hour ago. */
    enum class Tone { PLAIN, WARM, QUIET }

    /** Today's last check-in: its [face] over its time, or [FIRST_MOOD] before the day's first; a tap opens the faces. */
    data class Mood(val face: String, override val label: String, override val description: String, val marked: Boolean, val tappable: Boolean) : Figure

    /** The card under the figures: [caption] ("Next · 14:00", "To do · 09:30"), its [label], and its tick ([tap] null: nothing to tick). */
    data class Next(val caption: String, val label: String, val tap: Tap?)

    companion object {
        const val TASKS = "tasks"
        const val HABITS = "habits"
        const val FIRST_MOOD = "+"

        /** The look of [glance]: today's state with what waits applied. */
        fun of(glance: TileGlance): TodayTileLook {
            val now = glance.now.atZone(glance.zone)
            val date = DATE.format(now)
            val view = glance.today ?: return TodayTileLook(null, date, emptyList(), null, glance.away, TileGlance.WAITING_FOR_PHONE)
            val state = view.state
            val blocks = state.shownBlocks()
            val day = listOfNotNull(
                if (WatchBlockKeys.TASKS in blocks) Count(state.tasks.done, state.tasks.done + state.tasks.open, TASKS, view.waiting.tasks) else null,
                if (WatchBlockKeys.HABITS in blocks) Count(state.habits.done, state.habits.total, HABITS, view.waiting.habits) else null,
                if (WatchBlockKeys.DUE in blocks) state.daily?.due?.count?.let(::due) else null
            )
            val self = if (WatchBlockKeys.VITALS in blocks && !state.mode.screenShareSafe) self(glance, state) else emptyList()
            return TodayTileLook(
                weather = state.daily?.weather?.takeIf { WatchBlockKeys.WEATHER in blocks }?.let { "${it.emoji} ${it.temperature}" },
                date = date,
                rows = listOf(day, self).filter { it.isNotEmpty() },
                next = next(state, UpNext.of(state, now.toLocalTime())),
                away = glance.away,
                notice = if (state.readOnly) TileGlance.READ_ONLY else null
            )
        }

        /** When the look changes by itself: what comes next moving on, the steps' hour up. */
        fun changesAfter(glance: TileGlance): List<Instant> {
            val state = glance.today?.state ?: return emptyList()
            val now = glance.now.atZone(glance.zone)
            val nexts = UpNext.changesAfter(state, now.toLocalTime()).map { it.atDate(now.toLocalDate()).atZone(glance.zone).toInstant() }
            return nexts + VitalsTileLook.changesAfter(glance)
        }

        private fun due(count: Int) = Number("$count", "due", "$count due today or overdue", if (count > 0) Tone.WARM else Tone.PLAIN)

        /** The last mood, the sleep and the steps. */
        private fun self(glance: TileGlance, state: WatchState): List<Figure> {
            val last = LastMood.of(state, glance.now.atZone(glance.zone).toLocalDate(), glance.pending, glance.zone)
            val mood = when {
                last != null -> Mood(
                    last.face, last.time, "Last check-in at ${last.time}: ${last.said}" + if (last.waiting) ", waiting for the phone" else "",
                    last.waiting, tappable = !state.readOnly
                )
                state.readOnly -> null
                else -> Mood(FIRST_MOOD, "mood", "No check-in yet today. Tap to add one", marked = false, tappable = true)
            }
            // The phone sent no vitals at all (its health couldn't be read): the mood alone.
            if (state.vitals == null) return listOfNotNull(mood)
            val vitals = VitalsTileLook.of(glance)
            val sleep = vitals.sleep?.let { Number(it, "sleep", "Slept $it last night") }
                ?: Number(VitalsTileLook.NOT_MEASURED, "sleep", "Sleep not measured", Tone.QUIET)
            val steps = vitals.steps?.let {
                Number(it, "steps", "$it steps" + (vitals.stepsAt?.let { at -> ", read $at" } ?: ""), if (vitals.stepsAt == null) Tone.PLAIN else Tone.QUIET)
            } ?: Number(VitalsTileLook.NOT_MEASURED, "steps", "Steps not read", Tone.QUIET)
            return listOfNotNull(mood, sleep, steps)
        }

        private fun next(state: WatchState, up: UpNext?): Next {
            if (up != null) {
                val caption = if (up.late) TO_DO else NEXT
                return Next(
                    caption = up.time?.let { "$caption · $it" } ?: caption,
                    label = BridgeText.line(up.text, LABEL),
                    tap = up.taskId?.takeIf { !state.readOnly }?.let(Tap::TickTask)
                )
            }
            if (WatchBlockKeys.TASKS in state.shownBlocks()) {
                // Open tasks the phone didn't list (a list is 20 at most): counted, never "All done".
                if (state.tasks.open > 0) return Next("Tasks", "${state.tasks.open} open", tap = null)
                if (state.tasks.done > 0) return Next("Tasks", "All done", tap = null)
            }
            return Next(NEXT, "Nothing planned", tap = null)
        }

        /** The card's label: one line, cut by the renderer beyond this. */
        private const val LABEL = 40
        private const val NEXT = "Next"
        private const val TO_DO = "To do"
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
    }
}
