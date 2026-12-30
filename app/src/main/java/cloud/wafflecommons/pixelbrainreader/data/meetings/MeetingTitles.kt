package cloud.wafflecommons.pixelbrainreader.data.meetings

import cloud.wafflecommons.pixelbrainreader.data.days.DayDocument
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity

/**
 * A meeting's title while the screen is shared (15.1's MT, the owner's answer of 2026-12-29): under
 * screen-share safe its time stays and its title goes, on Daily, on the watch's day, on the prep its line
 * opens and in the reminder before it. The modes change nothing here: Perso and Off show it as before. The
 * board and its note keep the whole line: this is only what a screen says. Pure.
 */
object MeetingTitles {

    /** What stands in the title's place. */
    const val HIDDEN = "Meeting"

    /** The calendar gave [entry]: by its event's id, or by the import's shape on a day burned before the ids. */
    private fun isMeeting(entry: TimelineEntryEntity): Boolean =
        entry.googleEventId != null || DayDocument.isPreMarkerCalendarRow(entry)

    /** The line "Write the meeting note" leaves on the day: the meeting's title is in its link. */
    private fun isMeetingNote(entry: TimelineEntryEntity): Boolean = entry.content.startsWith("${MeetingPrep.NOTE_LINE} ")

    /** Whether [entry]'s line would show a meeting's title on a [shared] screen. */
    fun hides(entry: TimelineEntryEntity, shared: Boolean): Boolean = shared && (isMeeting(entry) || isMeetingNote(entry))

    /** [entry]'s line as a screen says it, [shared] or not. */
    fun shown(entry: TimelineEntryEntity, shared: Boolean): String = when {
        !hides(entry, shared) -> entry.content
        isMeeting(entry) -> HIDDEN
        else -> MeetingPrep.NOTE_LINE
    }
}
