package cloud.wafflecommons.pixelbrainreader.data.notifications

import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.data.capture.CheckInRouting
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.wear.KeptPrompt
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchPromptList
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The evening check-in as the watch asks it (14.1, WO7; the owner's Q53 to Q55), pure: the owner's
 * five faces, then the energy; the line stays on the phone. One prompt a day (`checkin:<day>`), asked
 * until the phone's midnight. After a face, wherever it was tapped, the prompt moves on to the energy
 * of that check-in, its day and id kept on the phone ([EXTRA_DATE], [EXTRA_ENTRY]).
 */
object CheckInPrompts {

    const val TITLE = "How was today?"
    const val PHONE_TEXT = "One tap for your mood, one for your energy, then a line if you like."
    const val WATCH_TEXT = "One tap for your mood, then your energy."
    const val ENERGY_TEXT = "And your energy?"
    const val SKIP = "Skip"

    /** The face's step before any face: its title can't name one yet. */
    const val FACE_SAVED = "Mood saved"

    const val EXTRA_DATE = "date"
    const val EXTRA_ENTRY = "entry"
    const val EXTRA_SCORE = "score"

    /** The watch action that answered the face (a resend after a lost answer finds it applied). */
    const val EXTRA_ANSWERED_BY = "answered_by"

    fun id(day: LocalDate): String = "${WatchPromptKinds.CHECK_IN}:${WatchPromptList.dayKey(day)}"

    /** The day of a check-in prompt's [id]; null for any other id. */
    fun dayOf(id: String): LocalDate? {
        val prefix = "${WatchPromptKinds.CHECK_IN}:"
        if (!id.startsWith(prefix)) return null
        return try {
            LocalDate.parse(id.removePrefix(prefix))
        } catch (e: java.time.format.DateTimeParseException) {
            null
        }
    }

    /** The faces' choices, best first as on the phone's check-in, with the owner's [words]; key = the score. */
    fun faceChoices(set: MoodEmojiSet, words: MoodScoreWords): List<WatchChoice> =
        (5 downTo 1).map { score -> WatchChoice(score.toString(), CheckInRouting.scoreLabel(score, set, words)) }

    /** The energy's choices, then Skip (on the phone, the step's text). */
    fun energyChoices(): List<WatchChoice> =
        MoodEnergy.entries.map { WatchChoice(it.key, MoodFeelings.label(it)) } + WatchChoice(WatchPromptKinds.CHOICE_SKIP, SKIP)

    fun energyStep(title: String): WatchPromptStep =
        WatchPromptStep(key = WatchPromptKinds.STEP_ENERGY, title = title, text = ENERGY_TEXT, choices = energyChoices())

    /** Asked at [now]: the faces, then the energy the watch walks to at once. */
    fun asked(set: MoodEmojiSet, words: MoodScoreWords, now: Long, zone: ZoneId): KeptPrompt {
        val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val faces = WatchPromptStep(key = WatchPromptKinds.STEP_MOOD, title = TITLE, text = WATCH_TEXT, choices = faceChoices(set, words))
        return KeptPrompt(WatchPrompt(id(day), WatchPromptKinds.CHECK_IN, listOf(faces, energyStep(FACE_SAVED)), now, WatchPromptList.midnightAfter(now, zone)))
    }

    /**
     * [asked] once its face is saved as the check-in [entryId] of [day]: only the energy is left, titled
     * with the face ([faceLabel]), still asked until the prompt's end. [answeredBy]: the watch's answer.
     */
    fun afterFace(asked: KeptPrompt, day: LocalDate, entryId: String, score: Int, faceLabel: String, answeredBy: String?): KeptPrompt {
        val extras = buildMap {
            put(EXTRA_DATE, day.toString())
            put(EXTRA_ENTRY, entryId)
            put(EXTRA_SCORE, score.toString())
            if (answeredBy != null) put(EXTRA_ANSWERED_BY, answeredBy)
        }
        return KeptPrompt(asked.prompt.copy(steps = listOf(energyStep(CheckInRouting.savedTitle(faceLabel, null)))), extras)
    }
}
