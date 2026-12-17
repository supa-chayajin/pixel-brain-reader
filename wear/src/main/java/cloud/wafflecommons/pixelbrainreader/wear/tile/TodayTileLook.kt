package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText

/**
 * What the Today tile shows (14.1, WO3b; the owner's Q32 and Q86): today's two counts with their rings,
 * the next open task (a tap ticks it), the mode on the edge button (a tap moves to the next one), and
 * the phone-away line. A count or the mode a waiting tap changed carries the mark. On a read-only
 * phone everything shows and nothing can be tapped. Pure, for the tests.
 */
data class TodayTileLook(
    /** Null before today's state: the tile then says [notice] alone. */
    val tasks: Count?,
    val habits: Count?,
    val next: Next?,
    val mode: Mode?,
    val away: String?,
    /** "Waiting for the phone", or "Read-only phone" where the edge button would be. */
    val notice: String?
) {
    /** "3/7": [done] of [total], its ring at done ÷ total, [marked] while a tap on it waits. */
    data class Count(val done: Int, val total: Int, val label: String, val marked: Boolean) {
        val text: String get() = "$done/$total"
        val progress: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
        val description: String get() = "$done of $total $label done" + if (marked) ", waiting for the phone" else ""
    }

    /** The task card: [caption] ("Next", "Next · 14:00"), its [label], and its tick ([tap] null: nothing to tick). */
    data class Next(val caption: String, val label: String, val tap: Tap?)

    /** The edge button: the mode's [label] and [icon] key, [marked] while a change waits. */
    data class Mode(val label: String, val icon: String, val marked: Boolean, val tap: Tap?) {
        val description: String get() = "Mode: $label" + (if (marked) ", waiting for the phone" else "") + if (tap != null) ". Tap for the next mode" else ""
    }

    companion object {
        const val TITLE = "Today"
        const val TASKS = "tasks"
        const val HABITS = "habits"

        /** The look of [glance]: today's state with what waits applied. */
        fun of(glance: TileGlance): TodayTileLook {
            val view = glance.today
                ?: return TodayTileLook(null, null, null, null, glance.away, TileGlance.WAITING_FOR_PHONE)
            val state = view.state
            val readOnly = state.readOnly
            val tasks = Count(state.tasks.done, state.tasks.done + state.tasks.open, TASKS, view.waiting.tasks)
            val habits = Count(state.habits.done, state.habits.total, HABITS, view.waiting.habits)
            val open = state.tasks.items.firstOrNull { !it.done }
            val next = when {
                open != null -> Next(
                    caption = "Next" + (open.time?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    label = BridgeText.line(open.label, LABEL),
                    tap = if (readOnly) null else Tap.TickTask(open.id)
                )
                state.tasks.open > 0 -> Next("Tasks", "${state.tasks.open} open", tap = null)
                tasks.total > 0 -> Next("Tasks", "All done", tap = null)
                else -> Next("Tasks", "None today", tap = null)
            }
            val style = state.mode.styles.firstOrNull { it.key == state.mode.current }
            val mode = if (readOnly || style == null) {
                null
            } else {
                Mode(BridgeText.line(style.label, MODE_LABEL), style.icon, view.waiting.mode, Tap.CycleMode(style.key))
            }
            return TodayTileLook(tasks, habits, next, mode, glance.away, notice = if (readOnly) TileGlance.READ_ONLY else null)
        }

        /** A task's label on the card: one line, cut by the renderer beyond this. */
        private const val LABEL = 40

        private const val MODE_LABEL = 16
    }
}
