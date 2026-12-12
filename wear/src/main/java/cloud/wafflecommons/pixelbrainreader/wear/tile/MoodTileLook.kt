package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodVocabulary
import java.time.LocalDate

/**
 * What the Mood tile shows (v14, WO3; the owner's Q32): the five faces (the classic five until the
 * phone sends its own), today's last check-in, and whether the faces can be tapped (never on a
 * read-only phone, which would refuse the check-in). Pure, for the tests.
 */
data class MoodTileLook(
    val faces: List<Face>,
    /**
     * The bottom pill's lines: today's last check-in ("Last 😐 14:20", then its quadrant), the
     * read-only notice, or none. Two short lines at most: the bottom of a round screen is too narrow
     * for "Last 😐 14:20 · Charged" on one, and nothing of it is ever cut.
     */
    val bottom: List<String>,
    val bottomDescription: String?,
    val tappable: Boolean
) {
    /** One face: its [score] (1 to 5), the [face] shown and what TalkBack reads. */
    data class Face(val score: Int, val face: String, val description: String)

    companion object {
        const val TITLE = "Mood"

        /** The read-only notice, on its two lines. */
        val READ_ONLY: List<String> = listOf("Read-only", "phone")

        /** The look for the phone's last [state] on the watch's [today]: a check-in from another day isn't "last" any more. */
        fun of(state: WatchState?, today: LocalDate): MoodTileLook {
            val vocabulary = MoodVocabulary.of(state)
            val faces = (1..5).map { score ->
                val word = vocabulary.scoreWord(score)
                Face(score, vocabulary.face(score), if (word != null) "$word, $score out of 5" else "$score out of 5")
            }
            if (vocabulary.readOnly) return MoodTileLook(faces, READ_ONLY, "The phone is read-only: check in there", tappable = false)
            val last = state?.mood?.today?.last?.takeIf { state.day == today.toString() && it.score in 1..5 }
                ?: return MoodTileLook(faces, bottom = emptyList(), bottomDescription = null, tappable = true)
            val face = last.face.ifBlank { vocabulary.face(last.score) }
            val quadrant = last.quadrant?.takeIf { it.isNotBlank() }?.let(vocabulary::quadrantLabel)
            val word = vocabulary.scoreWord(last.score) ?: "${last.score} out of 5"
            return MoodTileLook(
                faces = faces,
                bottom = listOfNotNull("Last $face ${last.time}", quadrant),
                bottomDescription = "Last check-in at ${last.time}: $word" + (quadrant?.let { ", $it" } ?: ""),
                tappable = true
            )
        }
    }
}
