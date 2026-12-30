package cloud.wafflecommons.pixelbrainreader.widget.ui

import cloud.wafflecommons.pixelbrainreader.data.games.AwardProgress
import cloud.wafflecommons.pixelbrainreader.data.games.GameFigures
import cloud.wafflecommons.pixelbrainreader.data.games.GameTimeline
import cloud.wafflecommons.pixelbrainreader.data.games.NowPlaying
import cloud.wafflecommons.pixelbrainreader.ui.games.dateLabel
import cloud.wafflecommons.pixelbrainreader.ui.games.hours
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * What the Now playing widget writes (13.7, NP, the owner's A14; pure): every line from the state,
 * so tests read them. The live clock itself is the widget's: a Chronometer from [Lines.clockStart].
 */
internal object NowPlayingLines {

    /** The widget's round buttons; it maps each one to its callback and its icon. */
    enum class Button(val label: String) { START("Start"), KEEP("Keep playing"), STOP("Stop") }

    /** An awards bar: [progress] in 0..1 and its words ("🏆 23/51 trophies"). */
    data class Awards(val progress: Float, val text: String)

    /**
     * [label]: the small line over the title ("Now playing · since 21:05", "Still playing?", "Last
     * played Tuesday · 2 h 35"); [clockStart]: a running session's start, for the live clock;
     * [build]: "Build: …" while playing; [figures]: today, the week and the hours on one line;
     * [upNext]: the Next group's first title; [buttons]: none on a read-only device.
     */
    data class Lines(
        val label: String,
        val title: String,
        val clockStart: Long?,
        val asking: Boolean,
        val build: String?,
        val figures: String?,
        val awards: Awards?,
        val upNext: String?,
        val buttons: List<Button>
    )

    /** [state]'s lines, null for the empty widget; [today] and [zone] date the last day and the start. */
    fun of(state: NowPlaying, today: LocalDate, zone: ZoneId): Lines? = when (state) {
        is NowPlaying.Empty -> null
        is NowPlaying.Running -> Lines(
            label = if (state.asking) ASKING else "Now playing · since ${clock(state.startMillis, zone)}",
            title = state.title,
            clockStart = state.startMillis,
            asking = state.asking,
            build = state.build?.let { "Build: $it" },
            figures = figures(state.figures, running = true),
            awards = awards(state.figures.awards),
            upNext = state.upNext?.title,
            buttons = when {
                state.readOnly -> emptyList()
                state.asking -> listOf(Button.KEEP, Button.STOP)
                else -> listOf(Button.STOP)
            }
        )
        is NowPlaying.Last -> Lines(
            label = lastPlayed(state.lastDay, state.lastDayMinutes, today),
            title = state.title,
            clockStart = null,
            asking = false,
            build = null,
            figures = figures(state.figures, running = false),
            awards = awards(state.figures.awards),
            upNext = state.upNext?.title,
            buttons = if (state.readOnly) emptyList() else listOf(Button.START)
        )
    }

    /** "Last played Tuesday · 2 h 35": [day] as [dayWords] says it, then that day's play; alone without a day. */
    fun lastPlayed(day: LocalDate?, minutes: Int, today: LocalDate): String {
        if (day == null) return "Last played"
        val words = "Last played ${dayWords(day, today)}"
        return if (minutes > 0) "$words · ${GameTimeline.duration(minutes)}" else words
    }

    /** today, yesterday, a weekday within the past week, else its date as the Games pages say it ([dateLabel]). */
    fun dayWords(day: LocalDate, today: LocalDate): String = when {
        day == today -> "today"
        day == today.minusDays(1) -> "yesterday"
        day.isBefore(today) && day.isAfter(today.minusDays(7)) -> day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        else -> dateLabel(day, today)
    }

    /**
     * Today, the week and the hours on one line. While a session runs, today's figure is the play
     * before it ("1 h 10 earlier today"): the clock shows the rest. Null while playing with nothing
     * to say; "No play time yet" for a game never measured.
     */
    fun figures(figures: GameFigures, running: Boolean): String? {
        val parts = buildList {
            if (figures.todayMinutes > 0) {
                val today = GameTimeline.duration(figures.todayMinutes)
                add(if (running) "$today earlier today" else "$today today")
            }
            if (figures.weekMinutes > 0) add("${GameTimeline.duration(figures.weekMinutes)} this week")
            figures.hours?.let { add("${hours(it)} played") }
        }
        return when {
            parts.isNotEmpty() -> parts.joinToString(" · ")
            running -> null
            else -> "No play time yet"
        }
    }

    /** "🏆 23/51 trophies" or "🎖️ 12/40 achievements" with its share; null without a total. */
    fun awards(awards: AwardProgress?): Awards? {
        if (awards == null || awards.total <= 0) return null
        val earned = awards.earned.coerceIn(0, awards.total)
        val words = when (awards.kind) {
            AwardProgress.Kind.TROPHIES -> "🏆 $earned/${awards.total} " + if (awards.total == 1) "trophy" else "trophies"
            AwardProgress.Kind.ACHIEVEMENTS -> "🎖️ $earned/${awards.total} " + if (awards.total == 1) "achievement" else "achievements"
        }
        return Awards(earned.toFloat() / awards.total, words)
    }

    private fun clock(millis: Long, zone: ZoneId): String = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().format(HH_MM)

    private const val ASKING = "Still playing?"
    private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
}
