package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import java.util.Locale

/**
 * How much energy a check-in had: the Mood Meter's step after the face (v14, MM1; the owner's A13).
 * Each key is written in the day files: never rename one.
 */
enum class MoodEnergy(val key: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high");

    companion object {
        /** The energy [key] names, case and surrounding spaces aside; null for none or one this version doesn't know. */
        fun fromKey(key: String?): MoodEnergy? {
            val wanted = key?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.key == wanted }
        }
    }
}

/**
 * The Mood Meter's four quadrants (v14, MM1): the face says how pleasant a moment felt, the energy how
 * strong it was. Each key is written in the day files: never rename one.
 */
enum class MoodQuadrant(val key: String, val pleasant: Boolean, val energy: MoodEnergy) {
    CHARGED("charged", pleasant = true, energy = MoodEnergy.HIGH),
    CALM("calm", pleasant = true, energy = MoodEnergy.LOW),
    TENSE("tense", pleasant = false, energy = MoodEnergy.HIGH),
    DRAINED("drained", pleasant = false, energy = MoodEnergy.LOW);

    companion object {
        /** The quadrant [key] names, case and surrounding spaces aside; null for none or one this version doesn't know. */
        fun fromKey(key: String?): MoodQuadrant? {
            val wanted = key?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.key == wanted }
        }
    }
}

/**
 * The Mood Meter's part of a check-in as the owner chose it (v14, MM1). Every step can be skipped, so
 * each part may be empty. [quadrant] is a pick between quadrants: a derivable one is never written
 * ([MoodMeter.storedQuadrant]).
 */
data class MoodMeterChoice(
    val energy: MoodEnergy? = null,
    val quadrant: MoodQuadrant? = null,
    val feelings: List<String> = emptyList()
)

/**
 * The Mood Meter's rules (v14, MM1; the owner's A13 and Q2 of 12 December 2026).
 *
 * A face of 4–5 is pleasant, 1–2 unpleasant, 3 in between; a low or high energy points to one side, a
 * medium or skipped one sits between. A check-in's quadrant is derived from its face and its energy
 * when both point to a side. In between, the owner picks the closer of the quadrants they sit between
 * ([candidates]), and that pick is the only quadrant a day file holds.
 */
object MoodMeter {

    /** True for a pleasant face (4–5), false for an unpleasant one (1–2), null in between (3). */
    fun pleasantness(score: Int): Boolean? = when {
        score >= PLEASANT_FROM -> true
        score <= UNPLEASANT_TO -> false
        else -> null
    }

    /** The one quadrant a face and an energy point to; null when either sits in between. */
    fun quadrantFor(score: Int, energy: MoodEnergy?): MoodQuadrant? {
        val pleasant = pleasantness(score) ?: return null
        if (energy == null || energy == MoodEnergy.MEDIUM) return null
        return MoodQuadrant.entries.first { it.pleasant == pleasant && it.energy == energy }
    }

    /**
     * The quadrants a check-in can be in, in the enum's order: the one [quadrantFor] names; else the two
     * its face and energy sit between; all four for the neutral face with a medium or skipped energy.
     */
    fun candidates(score: Int, energy: MoodEnergy?): List<MoodQuadrant> {
        quadrantFor(score, energy)?.let { return listOf(it) }
        val pleasant = pleasantness(score)
        val side = energy?.takeIf { it != MoodEnergy.MEDIUM }
        return MoodQuadrant.entries.filter { (pleasant == null || it.pleasant == pleasant) && (side == null || it.energy == side) }
    }

    /** The quadrant a check-in shows: derived when its face and energy name one, else its pick while that is still a candidate. */
    fun quadrantOf(score: Int, energy: MoodEnergy?, picked: MoodQuadrant?): MoodQuadrant? =
        quadrantFor(score, energy) ?: picked?.takeIf { it in candidates(score, energy) }

    /** [quadrantOf] for a check-in as the screens read it: a key this version doesn't know counts as none. */
    fun quadrantOf(entry: MoodEntry): MoodQuadrant? =
        quadrantOf(entry.score, MoodEnergy.fromKey(entry.energy), MoodQuadrant.fromKey(entry.quadrant))

    /** The quadrant a check-in writes: a pick among two or more candidates, never a derivable one. */
    fun storedQuadrant(score: Int, energy: MoodEnergy?, picked: MoodQuadrant?): MoodQuadrant? =
        if (quadrantFor(score, energy) != null) null else picked?.takeIf { it in candidates(score, energy) }

    /** The feelings words' keys as a check-in writes them: trimmed, blanks dropped, each once, in the order given. */
    fun cleanFeelings(feelings: List<String>): List<String> =
        feelings.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private const val PLEASANT_FROM = 4
    private const val UNPLEASANT_TO = 2
}
