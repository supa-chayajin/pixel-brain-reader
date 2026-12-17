package cloud.wafflecommons.pixelbrainreader.data.capture

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings

/**
 * Where a line typed into the evening check-in notification goes. The evening flavour of
 * [CaptureRouter]: a plain line is about the day (a timeline moment, not a scrap), a to-do written
 * at night is for tomorrow, and an idea lands in the scratchpad (the Second Brain text is edited
 * on screen only).
 */
object CheckInRouting {

    enum class Destination { MOMENT, GRATITUDE, TASK_TOMORROW, SCRAP }

    data class Routed(val destination: Destination, val text: String, val guess: CaptureGuess)

    /** [forceGratitude]: the reply came from the "Thankful for…" field. */
    fun route(raw: String, forceGratitude: Boolean = false): Routed? {
        val guess = CaptureRouter.guess(raw)
        if (guess.text.isBlank()) return null
        if (forceGratitude) return Routed(Destination.GRATITUDE, guess.text, guess)
        val destination = when (guess.kind) {
            CaptureKind.GRATITUDE -> Destination.GRATITUDE
            CaptureKind.TASK -> Destination.TASK_TOMORROW
            CaptureKind.IDEA -> Destination.SCRAP
            CaptureKind.MOMENT, CaptureKind.SCRAP -> Destination.MOMENT
        }
        val text = if (guess.kind == CaptureKind.IDEA) "💡 ${guess.text}" else guess.text
        return Routed(destination, text, guess)
    }

    /**
     * The three one-tap moods of the notification: score (1..5), the label the app stores, and the
     * button's word ([buttonLabel] puts the face of the device's emoji set in front of it).
     */
    val MOODS: List<Triple<Int, String, String>> = listOf(
        Triple(4, "Good", "Good"),
        Triple(3, "Okay", "Okay"),
        Triple(2, "Bad", "Hard")
    )

    /** "🙂 Good": a mood's button, and the title of the step that follows it, in [emojiSet]. */
    fun buttonLabel(mood: Triple<Int, String, String>, emojiSet: MoodEmojiSet): String = scoreLabel(mood.first, emojiSet)

    /**
     * "🙂 Good" for any face (v14, MM4: a check-in fixed in the app between two steps is titled with its
     * own): the buttons' words, Awful and Great beyond them.
     */
    fun scoreLabel(score: Int, emojiSet: MoodEmojiSet): String {
        val word = MOODS.firstOrNull { it.first == score }?.third ?: if (score <= 1) "Awful" else "Great"
        return "${emojiSet.forScore(score)} $word"
    }

    /** What a step says was saved (v14, MM4): "🙂 Good — saved", then "🙂 Good · High energy — saved" once the energy is in. */
    fun savedTitle(moodLabel: String, energy: MoodEnergy?): String =
        if (energy == null) "$moodLabel — saved" else "$moodLabel · ${MoodFeelings.label(energy)} energy — saved"

    /** The label a check-in from the evening check-in is written with: the buttons' first words, Awful and Great beyond them. */
    fun entryLabel(score: Int): String = MOODS.firstOrNull { it.first == score }?.second ?: if (score <= 1) "Awful" else "Great"

    /** The title of the line step when the energy couldn't be saved (the check-in itself is). */
    const val ENERGY_NOT_SAVED = "Couldn't save the energy"
}
