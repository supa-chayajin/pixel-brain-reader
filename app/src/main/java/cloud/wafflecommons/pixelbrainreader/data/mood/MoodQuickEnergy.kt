package cloud.wafflecommons.pixelbrainreader.data.mood

import java.time.LocalDate

/**
 * The energy a quick log asks after its face (v14, MM4; the owner's Q6 and Q9): the evening check-in's
 * second step and the Mood widget's energy row. The check-in is written at the face, so a face left
 * alone stays logged without energy, as 13.7's watch card settled a face left alone; the energy then
 * changes that check-in only, found in its day file by its id (`MoodRepository.setEnergy`). The Mood
 * widget keeps the check-in it asks about as a [Pending], on this device only, and draws the question
 * for [ASK_MINUTES]; an answer to the question still drawn counts until the question is cleared.
 */
object MoodQuickEnergy {

    /** How long the Mood widget asks (13.7's watch card waited as long for its tags). */
    const val ASK_MINUTES = 10L

    /** A tap this soon after the face is the face's own double tap landing on the energy row: ignored. */
    const val TAP_GUARD_MS = 700L

    /** The check-in the widget asks about: its day file, its id, its face, and when the face was tapped (epoch ms). */
    data class Pending(val date: LocalDate, val entryId: String, val score: Int, val atMillis: Long)

    fun encode(pending: Pending): String =
        listOf(pending.date.toString(), pending.entryId, pending.score.toString(), pending.atMillis.toString()).joinToString(SEP)

    /** The [Pending] [raw] holds; null for anything this version didn't write. */
    fun decode(raw: String?): Pending? {
        val parts = raw?.split(SEP) ?: return null
        if (parts.size != PARTS) return null
        val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return null
        val id = parts[1].takeIf { MoodEntryIds.isValid(it) } ?: return null
        val score = parts[2].toIntOrNull()?.takeIf { it in 1..MoodEmojiSet.SCORES } ?: return null
        val at = parts[3].toLongOrNull() ?: return null
        return Pending(date, id, score, at)
    }

    /** True while the widget draws the question: for [ASK_MINUTES] from the face's tap. A clock set back before the tap ends it. */
    fun asking(pending: Pending?, nowMillis: Long): Boolean =
        pending != null && nowMillis >= pending.atMillis && nowMillis - pending.atMillis < ASK_MINUTES * MINUTE_MS

    /** What a tap on the widget's energy row does. */
    enum class EnergyTap {
        /** The face's own double tap landing on the row that replaced the faces: nothing. */
        IGNORE,

        /** The answer to the question asked: written into its check-in (by its id). */
        WRITE,

        /** No question kept (it ended meanwhile): the faces are drawn again, nothing written. */
        REDRAW
    }

    /**
     * What a tap on the energy row does: [EnergyTap.WRITE] while the question is kept, even past
     * [ASK_MINUTES] on a row not drawn again yet (it names its check-in exactly, and a tap dropped there
     * would look like an answer saved); [EnergyTap.IGNORE] within [TAP_GUARD_MS] of the face.
     */
    fun energyTap(pending: Pending?, nowMillis: Long): EnergyTap = when {
        pending == null -> EnergyTap.REDRAW
        nowMillis >= pending.atMillis && nowMillis - pending.atMillis < TAP_GUARD_MS -> EnergyTap.IGNORE
        else -> EnergyTap.WRITE
    }

    /**
     * True when a face tap is the double tap of the energy row's last tap ([rowTapAtMillis], 0 for none):
     * an energy or Skip puts the faces back, and the second tap would log a check-in nobody meant.
     */
    fun faceIsDoubleTap(rowTapAtMillis: Long, nowMillis: Long): Boolean =
        rowTapAtMillis > 0 && nowMillis >= rowTapAtMillis && nowMillis - rowTapAtMillis < TAP_GUARD_MS

    private const val SEP = "|"
    private const val PARTS = 4
    private const val MINUTE_MS = 60_000L
}
