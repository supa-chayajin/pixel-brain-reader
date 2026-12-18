package cloud.wafflecommons.pixelbrainreader.data.mood

/**
 * One feelings word of the Mood Meter (v14, MM2): its [key], written in the day files (never rename
 * one), the English [label] the screens show, the French [noun] the AI and the vault's French notes
 * read (a noun, so it agrees with nothing), and the [quadrant] that offers it.
 */
data class MoodFeeling(val key: String, val label: String, val noun: String, val quadrant: MoodQuadrant)

/**
 * The Mood Meter's built-in vocabulary (v14, MM2; the owner's Q3, Q4 and Q12 of 12 December 2026): six
 * words a quadrant, offered after the face and the energy by the quadrant they point to. The owner
 * changes them since 15.0 (MW): what a slot offers, and every word lookup, is [MeterWords]'s. Also the
 * English names of the energies and the quadrants, and their French ones for the AI and the vault's
 * French notes (v14, MM5, the owner's Q18).
 */
object MoodFeelings {

    /** Words a quadrant offers (Q4): what a watch screen holds, so the phone and the watch offer the same. */
    const val PER_QUADRANT = 6

    /** The 24 built-in words, each quadrant's in its slots' order ([MeterWords.slots] follows it). */
    val ALL: List<MoodFeeling> = listOf(
        MoodFeeling("excited", "Excited", "enthousiasme", MoodQuadrant.CHARGED),
        MoodFeeling("motivated", "Motivated", "motivation", MoodQuadrant.CHARGED),
        MoodFeeling("proud", "Proud", "fierté", MoodQuadrant.CHARGED),
        MoodFeeling("happy", "Happy", "bonheur", MoodQuadrant.CHARGED),
        MoodFeeling("focused", "Focused", "concentration", MoodQuadrant.CHARGED),
        MoodFeeling("inspired", "Inspired", "inspiration", MoodQuadrant.CHARGED),
        MoodFeeling("relaxed", "Relaxed", "détente", MoodQuadrant.CALM),
        MoodFeeling("content", "Content", "contentement", MoodQuadrant.CALM),
        MoodFeeling("grateful", "Grateful", "gratitude", MoodQuadrant.CALM),
        MoodFeeling("peaceful", "Peaceful", "paix", MoodQuadrant.CALM),
        MoodFeeling("cozy", "Cozy", "bien-être", MoodQuadrant.CALM),
        MoodFeeling("relieved", "Relieved", "soulagement", MoodQuadrant.CALM),
        MoodFeeling("anxious", "Anxious", "anxiété", MoodQuadrant.TENSE),
        MoodFeeling("stressed", "Stressed", "stress", MoodQuadrant.TENSE),
        MoodFeeling("frustrated", "Frustrated", "frustration", MoodQuadrant.TENSE),
        MoodFeeling("angry", "Angry", "colère", MoodQuadrant.TENSE),
        MoodFeeling("overwhelmed", "Overwhelmed", "surcharge", MoodQuadrant.TENSE),
        MoodFeeling("worried", "Worried", "inquiétude", MoodQuadrant.TENSE),
        MoodFeeling("exhausted", "Exhausted", "épuisement", MoodQuadrant.DRAINED),
        MoodFeeling("down", "Down", "déprime", MoodQuadrant.DRAINED),
        MoodFeeling("disappointed", "Disappointed", "déception", MoodQuadrant.DRAINED),
        MoodFeeling("empty", "Empty", "vide", MoodQuadrant.DRAINED),
        MoodFeeling("unmotivated", "Unmotivated", "démotivation", MoodQuadrant.DRAINED),
        MoodFeeling("melancholic", "Melancholic", "mélancolie", MoodQuadrant.DRAINED)
    )

    /** The energy's English name on the screens. */
    fun label(energy: MoodEnergy): String = when (energy) {
        MoodEnergy.LOW -> "Low"
        MoodEnergy.MEDIUM -> "Medium"
        MoodEnergy.HIGH -> "High"
    }

    /** The quadrant's English name on the screens (the owner's words). */
    fun label(quadrant: MoodQuadrant): String = when (quadrant) {
        MoodQuadrant.CHARGED -> "Charged"
        MoodQuadrant.CALM -> "Calm"
        MoodQuadrant.TENSE -> "Tense"
        MoodQuadrant.DRAINED -> "Drained"
    }

    /**
     * The quadrant's French name (MM5, the owner's Q18), capitalised as a heading or a label writes it:
     * nouns, so they agree with nothing, and none repeats one of the 24 words.
     */
    fun noun(quadrant: MoodQuadrant): String = when (quadrant) {
        MoodQuadrant.CHARGED -> "Élan"
        MoodQuadrant.CALM -> "Calme"
        MoodQuadrant.TENSE -> "Tension"
        MoodQuadrant.DRAINED -> "Fatigue"
    }

    /** The energy in French (Q18): "énergie basse", "énergie moyenne", "énergie haute". */
    fun noun(energy: MoodEnergy): String = "énergie ${level(energy)}"

    /** The energy's level alone in French, agreeing with "énergie" (Q18): "basse", "moyenne", "haute". */
    fun level(energy: MoodEnergy): String = when (energy) {
        MoodEnergy.LOW -> "basse"
        MoodEnergy.MEDIUM -> "moyenne"
        MoodEnergy.HIGH -> "haute"
    }
}
