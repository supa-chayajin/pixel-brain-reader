package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.mood.LastMood
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodVocabulary
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the Mood tile shows (v14, WO3; the owner's Q32): the five faces (the classic five until the
 * phone sends its own), today's last check-in, and whether the faces can be tapped (never on a
 * read-only phone, which would refuse the check-in). Since 14.1 (WO8) a check-in logged on the watch
 * and still on its way is today's last, [waiting] marked, and the glance's last line (the phone away, an
 * update, a refusal) takes the pill's place. Pure, for the tests.
 */
data class MoodTileLook(
    val faces: List<Face>,
    /**
     * The bottom pill's lines: today's last check-in ("Last 😐 14:20", then its quadrant), the
     * glance's last line, the read-only notice, or none. Two short lines at most: the bottom of a round
     * screen is too narrow for "Last 😐 14:20 · Charged" on one, and nothing of it is ever cut.
     */
    val bottom: List<String>,
    val bottomDescription: String?,
    val tappable: Boolean,
    /** The pill holds today's last check-in, in the accent's container; a notice is quieter. */
    val highlighted: Boolean = tappable,
    /** Today's last check-in is the watch's own, still waiting for the phone (Q48's mark). */
    val waiting: Boolean = false
) {
    /** One face: its [score] (1 to 5), the [face] shown and what TalkBack reads. */
    data class Face(val score: Int, val face: String, val description: String)

    companion object {
        const val TITLE = "Mood"

        /** The read-only notice, on its two lines. */
        val READ_ONLY: List<String> = listOf("Read-only", "phone")

        /** The look for [glance]: its state and the taps still waiting, at its moment and zone. */
        fun of(glance: TileGlance): MoodTileLook =
            of(glance.state, glance.now.atZone(glance.zone).toLocalDate(), glance.pending, glance.away, glance.zone)

        /**
         * The look for the phone's last [state] on the watch's [today] (a check-in from another day isn't
         * "last" any more), with the taps still [pending] and the glance's last [line].
         */
        fun of(
            state: WatchState?,
            today: LocalDate,
            pending: List<WatchAction> = emptyList(),
            line: String? = null,
            zone: ZoneId = ZoneId.systemDefault()
        ): MoodTileLook {
            val vocabulary = MoodVocabulary.of(state)
            val faces = (1..5).map { score ->
                val word = vocabulary.scoreWord(score)
                Face(score, vocabulary.face(score), if (word != null) "$word, $score out of 5" else "$score out of 5")
            }
            if (vocabulary.readOnly) return MoodTileLook(faces, READ_ONLY, "The phone is read-only: check in there", tappable = false)
            if (line != null) return MoodTileLook(faces, TileGlance.stacked(line).split("\n"), line, tappable = true, highlighted = false)
            val last = LastMood.of(state, today, pending, zone)
                ?: return MoodTileLook(faces, bottom = emptyList(), bottomDescription = null, tappable = true)
            return MoodTileLook(
                faces = faces,
                bottom = listOfNotNull("Last ${last.face} ${last.time}", last.quadrant),
                bottomDescription = "Last check-in at ${last.time}: ${last.said}" + (last.quadrant?.let { ", $it" } ?: "") +
                    if (last.waiting) ", waiting for the phone" else "",
                tappable = true,
                waiting = last.waiting
            )
        }
    }
}
