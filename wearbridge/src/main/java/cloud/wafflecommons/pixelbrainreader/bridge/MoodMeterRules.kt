package cloud.wafflecommons.pixelbrainreader.bridge

import java.util.Locale

/**
 * The Mood Meter's rules on the keys the bridge carries (v14, WO3): the phone's `MoodMeter` (MM1, the
 * owner's A13, Q2 and Q14), so the watch asks the steps the phone's sheet asks and sends what the
 * phone's writer keeps. The phone's `MoodMeterRulesEquivalenceTest` holds these to its own rules.
 *
 * A face of 4–5 is pleasant, 1–2 unpleasant, 3 in between; a low or high energy points to one side,
 * a medium or skipped one sits between, and so does a key this version doesn't know. A check-in's
 * quadrant is derived when its face and its energy both point to a side; in between, the owner picks
 * the closer of the quadrants they sit between ([candidates]), and only that pick is written.
 */
object MoodMeterRules {

    /** The energies, as the phone's day files write them (never renamed). */
    const val LOW = "low"
    const val MEDIUM = "medium"
    const val HIGH = "high"

    /** The energy keys, low to high (the phone's `MoodEnergy` order). */
    val ENERGIES: List<String> = listOf(LOW, MEDIUM, HIGH)

    /** The quadrants, as the phone's day files write them (never renamed). */
    const val CHARGED = "charged"
    const val CALM = "calm"
    const val TENSE = "tense"
    const val DRAINED = "drained"

    /** The quadrant keys, in the phone's `MoodQuadrant` order: the order [candidates] keeps. */
    val QUADRANTS: List<String> = listOf(CHARGED, CALM, TENSE, DRAINED)

    /** The energy [key] names, case and surrounding spaces aside; null for none or one this version doesn't know. */
    fun energyKey(key: String?): String? = key?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in ENERGIES }

    /** The quadrant [key] names, case and surrounding spaces aside; null for none or one this version doesn't know. */
    fun quadrantKey(key: String?): String? = key?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in QUADRANTS }

    /** True for a pleasant face (4–5), false for an unpleasant one (1–2), null in between (3). */
    fun pleasantness(score: Int): Boolean? = when {
        score >= PLEASANT_FROM -> true
        score <= UNPLEASANT_TO -> false
        else -> null
    }

    /** The one quadrant a face and an [energy] key point to; null when either sits in between. */
    fun quadrantFor(score: Int, energy: String?): String? {
        val pleasant = pleasantness(score) ?: return null
        val side = side(energy) ?: return null
        return QUADRANTS.first { isPleasant(it) == pleasant && energyOf(it) == side }
    }

    /**
     * The quadrants a check-in can be in, in [QUADRANTS] order: the one [quadrantFor] names; else the two
     * its face and energy sit between; all four for the neutral face with a medium or skipped energy.
     */
    fun candidates(score: Int, energy: String?): List<String> {
        quadrantFor(score, energy)?.let { return listOf(it) }
        val pleasant = pleasantness(score)
        val side = side(energy)
        return QUADRANTS.filter { (pleasant == null || isPleasant(it) == pleasant) && (side == null || energyOf(it) == side) }
    }

    /** The quadrant a check-in shows: derived when its face and energy name one, else its [picked] key while that is still a candidate. */
    fun quadrantOf(score: Int, energy: String?, picked: String?): String? =
        quadrantFor(score, energy) ?: quadrantKey(picked)?.takeIf { it in candidates(score, energy) }

    /** The quadrant a check-in writes: a pick among two or more candidates, never a derivable one. */
    fun storedQuadrant(score: Int, energy: String?, picked: String?): String? =
        if (quadrantFor(score, energy) != null) null else quadrantKey(picked)?.takeIf { it in candidates(score, energy) }

    /** The side an energy points to ([LOW] or [HIGH]); null for a medium, skipped or unknown one. */
    private fun side(energy: String?): String? = energyKey(energy)?.takeIf { it != MEDIUM }

    private fun isPleasant(quadrant: String): Boolean = quadrant == CHARGED || quadrant == CALM

    private fun energyOf(quadrant: String): String = if (quadrant == CHARGED || quadrant == TENSE) HIGH else LOW

    private const val PLEASANT_FROM = 4
    private const val UNPLEASANT_TO = 2
}
