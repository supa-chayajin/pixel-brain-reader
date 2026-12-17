package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoiceSends
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusSpec
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The sessions' questions as the watch posts them (14.1, WO7; the owner's Q56 and W9), pure, in the
 * phone's own words: Focus done, with "Log it" when the phone offers it (its notes stay on the phone,
 * in [KeptPrompt.extras]), and "Still playing?" with Keep playing and Stop, which send 14.0's kinds.
 */
object SessionPrompts {

    const val CHOICE_LOG = "log"
    const val EXTRA_MINUTES = "minutes"
    const val EXTRA_NOTES = "notes"

    private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun focusDoneText(minutes: Int): String = "$minutes minutes of focus: XP earned."

    fun stillPlayingTitle(title: String): String = "Still playing $title?"

    /** "Playing since 20:15. No answer by 23:15: the session ends at 22:15." */
    fun stillPlayingText(startMillis: Long, endsAt: Long, answerBy: Long, zone: ZoneId): String =
        "Playing since ${hhmm(startMillis, zone)}. No answer by ${hhmm(answerBy, zone)}: the session ends at ${hhmm(endsAt, zone)}."

    /** Focus done for the session started at [startMillis]: until the phone's midnight, as a reminder. */
    fun focusDone(startMillis: Long, minutes: Int, notes: List<String>, canLog: Boolean, now: Long, zone: ZoneId): KeptPrompt {
        val step = WatchPromptStep(
            title = FocusSpec.doneTitle(notes.size),
            text = focusDoneText(minutes),
            choices = if (canLog) listOf(WatchChoice(CHOICE_LOG, "Log it")) else emptyList()
        )
        return KeptPrompt(
            WatchPrompt("${WatchPromptKinds.FOCUS_DONE}:$startMillis", WatchPromptKinds.FOCUS_DONE, listOf(step), now, WatchPromptList.midnightAfter(now, zone)),
            extras = mapOf(EXTRA_MINUTES to minutes.toString(), EXTRA_NOTES to notes.joinToString("\n"))
        )
    }

    /** "Still playing?" asked at [now] about the session started at [startMillis], until [answerBy]. */
    fun stillPlaying(title: String, startMillis: Long, endsAt: Long, answerBy: Long, now: Long, zone: ZoneId): KeptPrompt {
        val start = startMillis.toString()
        val step = WatchPromptStep(
            title = stillPlayingTitle(title),
            text = stillPlayingText(startMillis, endsAt, answerBy, zone),
            choices = listOf(
                WatchChoice("keep", "Keep playing", WatchChoiceSends.KEEP_PLAYING, start),
                WatchChoice("stop", "Stop", WatchChoiceSends.GAME_STOP, start)
            )
        )
        return KeptPrompt(
            WatchPrompt("${WatchPromptKinds.STILL_PLAYING}:$startMillis:$now", WatchPromptKinds.STILL_PLAYING, listOf(step), now, answerBy)
        )
    }

    /** Focus done's notes as the prompt kept them. */
    fun notesOf(kept: KeptPrompt): List<String> = kept.extras[EXTRA_NOTES].orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun hhmm(millis: Long, zone: ZoneId): String = LocalTime.ofInstant(Instant.ofEpochMilli(millis), zone).format(HHMM)
}
