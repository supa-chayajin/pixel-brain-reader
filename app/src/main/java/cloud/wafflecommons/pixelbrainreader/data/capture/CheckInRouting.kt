package cloud.wafflecommons.pixelbrainreader.data.capture

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords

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
     * The three one-tap moods of the notification: score (1..5) and the label the app stores. The
     * button says the owner's word for the score ([buttonLabel]).
     */
    val MOODS: List<Pair<Int, String>> = listOf(4 to "Good", 3 to "Okay", 2 to "Bad")

    /** "🙂 Good": a mood's button, and the title of the step that follows it, in [emojiSet] and [words]. */
    fun buttonLabel(mood: Pair<Int, String>, emojiSet: MoodEmojiSet, words: MoodScoreWords): String =
        scoreLabel(mood.first, emojiSet, words)

    /**
     * "🙂 Good" for any face (v14, MM4: a check-in fixed in the app between two steps is titled with its
     * own): the face of [emojiSet] and the owner's word for the score ([words], Settings › Moods; 14.1,
     * the owner's S-F4: the buttons had words of their own before, score 2 reading "Hard").
     */
    fun scoreLabel(score: Int, emojiSet: MoodEmojiSet, words: MoodScoreWords): String =
        "${emojiSet.forScore(score)} ${words.of(score)}"

    /** What a step says was saved (v14, MM4): "🙂 Good — saved", then "🙂 Good · High energy — saved" once the energy is in. */
    fun savedTitle(moodLabel: String, energy: MoodEnergy?): String =
        if (energy == null) "$moodLabel — saved" else "$moodLabel · ${MoodFeelings.label(energy)} energy — saved"

    /** The label a check-in from the evening check-in is written with: the app's own, never the owner's words; Awful and Great beyond the buttons. */
    fun entryLabel(score: Int): String = MOODS.firstOrNull { it.first == score }?.second ?: if (score <= 1) "Awful" else "Great"

    /** The title of the line step when the energy couldn't be saved (the check-in itself is). */
    const val ENERGY_NOT_SAVED = "Couldn't save the energy"
}
