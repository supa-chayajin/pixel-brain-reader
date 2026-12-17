package cloud.wafflecommons.pixelbrainreader.data.notifications

import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoiceSends
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.data.wear.KeptPrompt
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchPromptList
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Settings › Reminders' five (14.1, WO7; the owner's Q57), pure: the words the phone's notification
 * and the watch's own share, and each reminder as the prompt the watch posts. A reminder stays asked
 * until the phone's midnight at most; the phone's copy, cleared or opened, takes the watch's away.
 */
object ReminderPrompts {

    const val VAULT_TITLE = "🔒 Time to write"
    const val VAULT_TEXT = "Take a moment to journal in your private vault."
    const val WEEKLY_TEXT = "Your habits, mood, sleep and notes of the week. Plan the next one at its end."
    const val MONTHLY_TEXT = "Drafts from your log, projects and objectives, to check before you use them."

    fun weeklyTitle(week: Int): String = "Week $week's review is ready"

    fun monthlyTitle(month: YearMonth): String =
        month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.ENGLISH) + "'s reports are ready"

    fun meetingTitle(topic: String): String = "$topic in 10 min"

    /** What the vault holds about the meeting: counts only. */
    fun meetingText(notes: Int, decisions: Int): String {
        val parts = buildList {
            if (notes > 0) add(if (notes == 1) "1 note" else "$notes notes")
            if (decisions > 0) add(if (decisions == 1) "1 decision" else "$decisions decisions")
        }
        return if (parts.isEmpty()) "Nothing in your notes about it yet" else parts.joinToString(" · ")
    }

    fun oneOnOneTitle(topic: String): String = "$topic in 30 min"

    /** The calendar's title only, never a name or a point from a People note. */
    fun oneOnOneText(linked: Boolean): String =
        if (linked) "Your notes on them open in its prep" else "Link it to a person in its prep to see your notes"

    /** A habit the chores reminder offers to tick on the wrist. */
    data class HabitChoice(val id: String, val title: String)

    fun vault(now: Long, zone: ZoneId): KeptPrompt =
        one(WatchPromptKinds.VAULT, day(now, zone), WatchPromptStep(title = VAULT_TITLE, text = VAULT_TEXT), now, zone)

    /** The due chores and the habits left, each habit ticked from the wrist (Q57) as the Habits widget ticks it. */
    fun chores(title: String, lines: List<String>, habits: List<HabitChoice>, now: Long, zone: ZoneId): KeptPrompt {
        val step = WatchPromptStep(
            title = title,
            lines = lines,
            choices = habits.mapIndexed { i, habit -> WatchChoice(key = "h$i", label = habit.title, sends = WatchChoiceSends.HABIT, ref = habit.id) }
        )
        return one(WatchPromptKinds.CHORES, "${day(now, zone)}:${minuteOf(now, zone)}", step, now, zone)
    }

    fun weekly(week: Int, now: Long, zone: ZoneId): KeptPrompt =
        one(WatchPromptKinds.REVIEWS, "week:$week", WatchPromptStep(title = weeklyTitle(week), text = WEEKLY_TEXT), now, zone)

    fun monthly(month: YearMonth, now: Long, zone: ZoneId): KeptPrompt =
        one(WatchPromptKinds.REVIEWS, "month:$month", WatchPromptStep(title = monthlyTitle(month), text = MONTHLY_TEXT), now, zone)

    fun meetingPrep(entryId: String, topic: String, notes: Int, decisions: Int, now: Long, zone: ZoneId): KeptPrompt =
        one(WatchPromptKinds.MEETING_PREP, entryId, WatchPromptStep(title = meetingTitle(topic), text = meetingText(notes, decisions)), now, zone)

    fun oneOnOne(entryId: String, topic: String, linked: Boolean, now: Long, zone: ZoneId): KeptPrompt =
        one(WatchPromptKinds.ONE_ON_ONE, entryId, WatchPromptStep(title = oneOnOneTitle(topic), text = oneOnOneText(linked)), now, zone)

    private fun one(kind: String, occurrence: String, step: WatchPromptStep, now: Long, zone: ZoneId) = KeptPrompt(
        WatchPrompt(
            id = "$kind:$occurrence",
            kind = kind,
            steps = listOf(step),
            postedAt = now,
            endsAt = WatchPromptList.midnightAfter(now, zone)
        )
    )

    private fun day(now: Long, zone: ZoneId): String = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()

    private fun minuteOf(now: Long, zone: ZoneId): String {
        val time = Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
        return String.format(Locale.ROOT, "%02d%02d", time.hour, time.minute)
    }
}
