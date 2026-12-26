package cloud.wafflecommons.pixelbrainreader.wear.mood

import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.wear.tile.TileGlance
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Today's last check-in as the watch shows it, the same on the Mood tile, the Today tile and the Today
 * page: the watch's own while it waits for the phone (14.1, WO8; [waiting]), else the phone's. Pure.
 */
data class LastMood(
    val score: Int,
    val face: String,
    /** "14:20". */
    val time: String,
    /** The owner's word for the score, null until the phone sent them. */
    val word: String?,
    /** Its quadrant's name on the Mood Meter, when it has one. */
    val quadrant: String?,
    val waiting: Boolean,
    /** Today's check-ins, the ones still waiting included. */
    val count: Int
) {
    /** [word], or "4 out of 5" without one. */
    val said: String get() = word ?: "$score out of 5"

    companion object {
        /** [today]'s last check-in in [state] with the taps still [pending]; null before the day's first. */
        fun of(state: WatchState?, today: LocalDate, pending: List<WatchAction>, zone: ZoneId): LastMood? {
            val vocabulary = MoodVocabulary.of(state)
            val logged = state?.mood?.today?.takeIf { state.day == today.toString() }
            val mine = pending.filterIsInstance<WatchAction.LogMood>()
                .filter { it.score in 1..5 && Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
            val count = (logged?.count ?: 0) + mine.size
            mine.maxByOrNull { it.at }?.let { newest ->
                val details = pending.filterIsInstance<WatchAction.MoodDetails>().lastOrNull { it.checkIn == newest.id }
                // A part the details leave null is the check-in's; "" clears it.
                val energy = (details?.energy ?: newest.energy)?.takeIf { it.isNotEmpty() }
                val picked = (details?.quadrant ?: newest.quadrant)?.takeIf { it.isNotEmpty() }
                return LastMood(
                    score = newest.score,
                    face = vocabulary.face(newest.score),
                    time = TileGlance.time(newest.at, zone),
                    word = vocabulary.scoreWord(newest.score),
                    quadrant = MoodMeterRules.quadrantOf(newest.score, energy, picked)?.let(vocabulary::quadrantLabel),
                    waiting = true,
                    count = count
                )
            }
            val last = logged?.last?.takeIf { it.score in 1..5 } ?: return null
            return LastMood(
                score = last.score,
                face = last.face.ifBlank { vocabulary.face(last.score) },
                time = last.time,
                word = vocabulary.scoreWord(last.score),
                quadrant = last.quadrant?.takeIf { it.isNotBlank() }?.let(vocabulary::quadrantLabel),
                waiting = false,
                count = count
            )
        }
    }
}
