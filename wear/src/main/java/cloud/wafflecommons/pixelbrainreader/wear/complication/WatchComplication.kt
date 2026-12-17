package cloud.wafflecommons.pixelbrainreader.wear.complication

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWork
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodVocabulary
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What a complication shows at a moment (v14, WO4): its short [text] (a count, a face, a time), its
 * short [title] when it has one, its [longText] for a wide slot, what TalkBack reads, and the ring's
 * [progress] when it draws one. A [timer] (14.1) stands for the short text: a time the face moves on
 * by itself.
 */
data class Shown(
    val text: String,
    val title: String?,
    val longText: String,
    val description: String,
    val progress: Progress? = null,
    val timer: Timer? = null
)

/**
 * A time the watch face counts on by itself (14.1, WO3c), down to the minute: down to [reference]
 * when [countDown] (Focus's end), else up from it (a game's start).
 */
data class Timer(val reference: Instant, val countDown: Boolean)

/**
 * A ring's [value] toward its [max] (from 0; [max] is never 0). [value] may pass [max] (a long night):
 * a ranged value is held at its end, a goal shows it as it is.
 */
data class Progress(val value: Int, val max: Int)

/** From [start] on, until the next stretch, a complication shows [shown]; null: nothing (NoData). */
data class Stretch(val start: Instant, val shown: Shown?)

/**
 * The watch's complications (v14, WO4; RFC-010 §3; the session's timer since 14.1, WO3c), each a pure
 * rule over the phone's last state and the watch's own clock and zone: what it shows at a moment
 * ([at]), and the moments after now when that changes with no new state ([changesAfter]: the watch's
 * midnight, a meeting's start, the end of the mode the phone knew). The data sources send it as a
 * timeline, so the face moves on with the phone away and without waking the watch.
 *
 * Only what the state carries: the phone leaves out today's check-in, the Work glances and the vitals
 * under screen-share safe. A state from another day than the watch's shows nothing (tasks, habits,
 * the mood, the sleep): never yesterday's numbers.
 */
enum class WatchComplication {

    /**
     * Today's last check-in: its face, its time as the title. Before the day's first check-in, a "+"
     * (the tap opens the Mood screen), except on a read-only phone, which would refuse the check-in.
     */
    MOOD {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val day = state.ofDay(moment, zone) ?: return null
            // Absent under screen-share safe: the phone sent nothing of today's check-ins.
            val today = day.mood.today ?: return null
            val last = today.last?.takeIf { it.score in 1..5 }
                ?: return if (day.readOnly) null else FIRST_CHECK_IN
            val vocabulary = MoodVocabulary.of(day)
            val face = last.face.ifBlank { vocabulary.face(last.score) }
            val quadrant = last.quadrant?.takeIf { it.isNotBlank() }?.let(vocabulary::quadrantLabel)
            val word = vocabulary.scoreWord(last.score) ?: "${last.score} out of 5"
            return Shown(
                text = face,
                title = last.time,
                longText = "$face ${last.time}" + (quadrant?.let { " · $it" } ?: ""),
                description = "Last check-in at ${last.time}: $word" + (quadrant?.let { ", $it" } ?: "")
            )
        }
    },

    /** Today's tasks: done of all as the ring, "3/7"; TalkBack says how many are left. */
    TASKS {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val tasks = state.ofDay(moment, zone)?.tasks ?: return null
            val open = tasks.open.coerceAtLeast(0)
            val done = tasks.done.coerceAtLeast(0)
            val total = open + done
            val description = when {
                total == 0 -> "No tasks today"
                open == 0 -> if (total == 1) "Today's task is done" else "All $total tasks done"
                else -> "${count(open, "task")} left, $done of $total done"
            }
            return Shown(
                text = "$done/$total",
                title = "Tasks",
                longText = description,
                description = description,
                progress = Progress(done, total.coerceAtLeast(1))
            )
        }
    },

    /** Today's habits as Daily schedules them: done of all as the ring, "2/5". */
    HABITS {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val habits = state.ofDay(moment, zone)?.habits ?: return null
            val total = habits.total.coerceAtLeast(0)
            val done = habits.done.coerceIn(0, total)
            val description = if (total == 0) "No habits today" else "$done of ${count(total, "habit")} done"
            return Shown(
                text = "$done/$total",
                title = "Habits",
                longText = description,
                description = description,
                progress = Progress(done, total.coerceAtLeast(1))
            )
        }
    },

    /**
     * Last night's sleep, "7h12", its ring toward 8 hours; nothing when it wasn't measured. The time
     * alone, no "Sleep" word (14.1, the owner's Q81): the moon says it, and TalkBack reads the description.
     */
    VITALS {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val minutes = state.ofDay(moment, zone)?.vitals?.sleepMinutes?.takeIf { it > 0 } ?: return null
            val text = sleepText(minutes)
            return Shown(
                text = text,
                title = null,
                longText = text,
                description = "Slept ${spokenDuration(minutes)} last night",
                progress = Progress(minutes, SLEEP_GOAL_MINUTES)
            )
        }
    },

    /**
     * The next meeting, by the watch's own clock: its start in the watch's zone, its title. Work mode
     * only, and only while the phone still vouches for the mode ([cloud.wafflecommons.pixelbrainreader.bridge.WatchModes.until]).
     */
    MEETING {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val work = state?.work ?: return null
            val until = state.mode.until
            val now = moment.toEpochMilli()
            if (until != null && now >= until) return null
            val next = work.meetings.filter { it.startsAt > now }.minByOrNull { it.startsAt } ?: return null
            val time = TIME.format(Instant.ofEpochMilli(next.startsAt).atZone(zone))
            val title = next.title.takeIf { it.isNotBlank() }
            return Shown(
                text = time,
                title = title?.let { BridgeText.line(it, SHORT_TITLE) },
                longText = if (title == null) time else "$time ${BridgeText.line(title, LONG_TITLE)}",
                description = "Next meeting at $time" + (title?.let { ": $it" } ?: "")
            )
        }

        override fun changesAfter(state: WatchState?, now: Instant, zone: ZoneId): List<Instant> {
            val starts = state?.work?.meetings.orEmpty().map { Instant.ofEpochMilli(it.startsAt) }
            val until = state?.mode?.until?.let(Instant::ofEpochMilli)
            return starts + listOfNotNull(until)
        }
    },

    /**
     * The running session (14.1, WO3c; Orbit shows none, Q72, so it serves other faces, Q80): Focus
     * counting down to its end, else the game counting up from its start, "0:42", which the face moves
     * on by itself ([Shown.timer]); Focus first when both run, as it ends by itself. Not tied to the
     * day: a session crosses midnight. Focus shows until its end, a game until the phone's "Still
     * playing?" goes unanswered ([cloud.wafflecommons.pixelbrainreader.bridge.WatchGame.answerBy]).
     * Nothing running: a Start shortcut (Q51), whose tap opens the app's Session page; none on a
     * read-only phone, which refuses a start, or when the mode offers nothing to start.
     */
    SESSION {
        override fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown? {
            val sessions = state?.sessions ?: return null
            val now = moment.toEpochMilli()
            sessions.focus?.takeIf { now < it.endsAt }?.let { focus ->
                val end = TIME.format(Instant.ofEpochMilli(focus.endsAt).atZone(zone))
                return Shown(
                    text = "",
                    title = "Focus",
                    longText = "Focus until $end",
                    description = "Focus, ends at $end",
                    timer = Timer(Instant.ofEpochMilli(focus.endsAt), countDown = true)
                )
            }
            sessions.game?.takeIf { game -> game.answerBy?.let { now < it } ?: true }?.let { game ->
                val since = TIME.format(Instant.ofEpochMilli(game.startedAt).atZone(zone))
                val title = game.title.takeIf { it.isNotBlank() }
                return Shown(
                    text = "",
                    title = title?.let { BridgeText.line(it, SHORT_TITLE) } ?: "Game",
                    longText = (title?.let { BridgeText.line(it, LONG_TITLE) } ?: "Game") + " since $since",
                    description = "Playing ${title ?: "a game"} since $since",
                    timer = Timer(Instant.ofEpochMilli(game.startedAt), countDown = false)
                )
            }
            if (state.readOnly || (!sessions.focusOffered && sessions.nextGame.isNullOrBlank())) return null
            return START
        }

        override fun changesAfter(state: WatchState?, now: Instant, zone: ZoneId): List<Instant> =
            listOfNotNull(state?.sessions?.focus?.endsAt, state?.sessions?.game?.answerBy).map(Instant::ofEpochMilli)

        /** Focus with 42 minutes left, as a plain text: a timer would count from the picker's own clock. */
        override fun preview(): Shown = Shown(text = "0:42", title = "Focus", longText = "Focus until 11:24", description = "Focus, ends at 11:24")
    };

    /** What it shows at [moment] from the phone's last [state] (null before any); null: nothing. */
    abstract fun at(state: WatchState?, moment: Instant, zone: ZoneId): Shown?

    /** The moments after [now] when [at] may change with no new state: by default, the watch's next midnights. */
    open fun changesAfter(state: WatchState?, now: Instant, zone: ZoneId): List<Instant> {
        val today = now.atZone(zone).toLocalDate()
        // Two: a state from the phone's next day (the phone ahead) shows from the first, goes stale at the second.
        return listOf(today.plusDays(1), today.plusDays(2)).map { it.atStartOfDay(zone).toInstant() }
    }

    /** What it shows from [now] on: a stretch now, then one at each change, the same thing twice in a row kept once. */
    fun timeline(state: WatchState?, now: Instant, zone: ZoneId): List<Stretch> {
        val stretches = mutableListOf(Stretch(now, at(state, now, zone)))
        changesAfter(state, now, zone).filter { it.isAfter(now) }.distinct().sorted().forEach { change ->
            val shown = at(state, change, zone)
            if (shown != stretches.last().shown) stretches += Stretch(change, shown)
        }
        return stretches
    }

    /** A sample for the watch face picker, from a made-up day: never the owner's data. */
    open fun preview(): Shown? = at(PREVIEW_STATE, PREVIEW_MOMENT, ZoneOffset.UTC)

    companion object {
        /** Sleep's ring: 8 hours. */
        const val SLEEP_GOAL_MINUTES = 480

        /** The meeting's title as a short text's title: the watch face's edge holds about this much. */
        const val SHORT_TITLE = 20

        /** The meeting's title in a long text, after its time. */
        const val LONG_TITLE = 40

        /** Before the day's first check-in: an invitation, never a mood. */
        val FIRST_CHECK_IN = Shown(text = "+", title = "Mood", longText = "No check-in yet today", description = "No check-in yet today")

        /** Nothing running (14.1, Q51): the session's icon and "Start"; the tap opens the app's Session page. */
        val START = Shown(text = "Start", title = null, longText = "Start a session", description = "Start a session")

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        private val PREVIEW_MOMENT: Instant = Instant.parse("2026-12-12T10:42:00Z")

        private val PREVIEW_STATE = WatchState(
            day = "2026-12-12",
            tasks = WatchTasks(open = 4, done = 3),
            habits = WatchHabits(done = 4, total = 5),
            mood = WatchMood(today = WatchMoodToday(count = 2, last = WatchCheckIn(time = "10:20", score = 4))),
            work = WatchWork(meetings = listOf(WatchMeeting(Instant.parse("2026-12-12T14:00:00Z").toEpochMilli(), "Weekly sync"))),
            vitals = WatchVitals(sleepMinutes = 432)
        )

        /**
         * The complications whose timeline differs between [before] and [after] at the same moment:
         * the only ones asked to update when a new state arrives.
         */
        fun changed(before: WatchState?, after: WatchState?, now: Instant, zone: ZoneId): List<WatchComplication> =
            entries.filter { it.timeline(before, now, zone) != it.timeline(after, now, zone) }

        /** "7h12": hours, then the minutes on two digits. */
        fun sleepText(minutes: Int): String = "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"

        /** "7 hours 12 minutes", as TalkBack reads it. */
        fun spokenDuration(minutes: Int): String {
            val hours = minutes / 60
            val rest = minutes % 60
            return listOfNotNull(
                count(hours, "hour").takeIf { hours > 0 },
                count(rest, "minute").takeIf { rest > 0 || hours == 0 }
            ).joinToString(" ")
        }

        private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

        /** The state, when it is the watch's day at [moment]; null for another day's (the phone away overnight). */
        private fun WatchState?.ofDay(moment: Instant, zone: ZoneId): WatchState? =
            this?.takeIf { it.day == moment.atZone(zone).toLocalDate().toString() }
    }
}

/** A timeline as the data source sends it: a [default] and the entries for the stretches it doesn't cover. */
data class TimelineLayout(val default: Shown?, val entries: List<TimelineSlot>)

/** One timeline entry: from [start] to [end], [shown], or nothing (NoData). */
data class TimelineSlot(val start: Instant, val end: Instant, val shown: Shown?)

object Timelines {

    /** Far enough to mean "until the phone says more": the last stretch lasts until then. */
    val UNTIL_UPDATED: Instant = Instant.parse("9999-12-31T23:59:59Z")

    /**
     * Lays [stretches] out as the complications library takes them: the default must be of the
     * entries' type (a NoData default can't hold entries), so it is the first thing shown, and each
     * other stretch is an entry, a blank one NoData. Nothing ever shown: a NoData default alone.
     */
    fun layout(stretches: List<Stretch>): TimelineLayout {
        val default = stretches.firstNotNullOfOrNull { it.shown } ?: return TimelineLayout(null, emptyList())
        val entries = stretches.mapIndexedNotNull { index, stretch ->
            if (stretch.shown == default) return@mapIndexedNotNull null
            TimelineSlot(stretch.start, stretches.getOrNull(index + 1)?.start ?: UNTIL_UPDATED, stretch.shown)
        }
        return TimelineLayout(default, entries)
    }
}
