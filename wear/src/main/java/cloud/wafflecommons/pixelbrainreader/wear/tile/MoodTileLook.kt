package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodVocabulary
import java.time.Instant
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
            waitingCheckIn(pending, today, zone)?.let { mine ->
                val details = pending.filterIsInstance<WatchAction.MoodDetails>().lastOrNull { it.checkIn == mine.id }
                // A part the details leave null is the check-in's; "" clears it.
                val energy = (details?.energy ?: mine.energy)?.takeIf { it.isNotEmpty() }
                val picked = (details?.quadrant ?: mine.quadrant)?.takeIf { it.isNotEmpty() }
                val quadrant = MoodMeterRules.quadrantOf(mine.score, energy, picked)?.let(vocabulary::quadrantLabel)
                return lastLook(faces, vocabulary.face(mine.score), TileGlance.time(mine.at, zone), vocabulary.scoreWord(mine.score), mine.score, quadrant, waiting = true)
            }
            val last = state?.mood?.today?.last?.takeIf { state.day == today.toString() && it.score in 1..5 }
                ?: return MoodTileLook(faces, bottom = emptyList(), bottomDescription = null, tappable = true)
            val quadrant = last.quadrant?.takeIf { it.isNotBlank() }?.let(vocabulary::quadrantLabel)
            return lastLook(faces, last.face.ifBlank { vocabulary.face(last.score) }, last.time, vocabulary.scoreWord(last.score), last.score, quadrant, waiting = false)
        }

        /** The newest check-in logged on the watch on [today] and still waiting for the phone. */
        private fun waitingCheckIn(pending: List<WatchAction>, today: LocalDate, zone: ZoneId): WatchAction.LogMood? =
            pending.filterIsInstance<WatchAction.LogMood>()
                .filter { it.score in 1..5 && Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
                .maxByOrNull { it.at }

        private fun lastLook(
            faces: List<Face>,
            face: String,
            time: String,
            scoreWord: String?,
            score: Int,
            quadrant: String?,
            waiting: Boolean
        ): MoodTileLook {
            val word = scoreWord ?: "$score out of 5"
            return MoodTileLook(
                faces = faces,
                bottom = listOfNotNull("Last $face $time", quadrant),
                bottomDescription = "Last check-in at $time: $word" + (quadrant?.let { ", $it" } ?: "") +
                    if (waiting) ", waiting for the phone" else "",
                tappable = true,
                waiting = waiting
            )
        }
    }
}
