package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMix
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry

/**
 * What the Mood tab's rows and the day's header (Daily, the reader) say of the Mood Meter (v14, MM5;
 * the owner's Q10 and Q19), in English. Pure, for the tests. A key this version doesn't know counts as
 * none, as [MoodMeter.quadrantOf] reads it, except a word's, which shows as written.
 */
internal object MoodMeterLook {

    /**
     * A check-in's line under its face: "Calm · Low energy"; the energy alone when it has no quadrant
     * ("Medium energy"); the quadrant alone when it has no energy (a pick, the energy skipped); null when
     * it has neither.
     */
    fun line(entry: MoodEntry): String? =
        listOfNotNull(quadrantWords(entry), energyWords(entry)).takeIf { it.isNotEmpty() }?.joinToString(" · ")

    /** The quadrant a check-in shows, by its English name; null when it has none. */
    fun quadrantWords(entry: MoodEntry): String? = MoodMeter.quadrantOf(entry)?.let { MoodFeelings.label(it) }

    /** "Low energy", "Medium energy" or "High energy"; null when skipped. */
    fun energyWords(entry: MoodEntry): String? = MoodEnergy.fromKey(entry.energy)?.let { "${MoodFeelings.label(it)} energy" }

    /** A check-in's words by their labels in [vocabulary], in its order; a key no word answers as written. */
    fun words(entry: MoodEntry, vocabulary: MeterWords = MeterWords.BUILT_IN): List<String> = vocabulary.labels(entry.feelings)

    /**
     * A row's TalkBack description (MD7, MM5): the time, [scoreWord] and "N out of 5", then the quadrant,
     * the energy and the words, then [tags] and the note. A check-in without a Mood Meter part reads as
     * it did before v14.
     */
    fun rowDescription(
        entry: MoodEntry,
        scoreWord: String,
        tags: List<String>,
        vocabulary: MeterWords = MeterWords.BUILT_IN
    ): String = buildString {
        append(entry.time).append(", ").append(scoreWord).append(", ").append(entry.score).append(" out of 5")
        quadrantWords(entry)?.let { append(", ").append(it) }
        energyWords(entry)?.let { append(", ").append(it) }
        words(entry, vocabulary).forEach { append(", ").append(it) }
        if (tags.isNotEmpty()) append(", ").append(tags.joinToString(", "))
        entry.note?.takeIf { it.isNotBlank() }?.let { append(", note: ").append(it) }
    }

    /** What the day's header shows of its check-ins (Q19): the quadrant its halo takes, and its top words. */
    data class DayLook(val quadrant: MoodQuadrant?, val topWords: List<String>)

    /** One day's [entries]: their quadrant ([MoodMix.dominant]) and the words they named most, by their labels in [vocabulary]. */
    fun day(entries: List<MoodEntry>, vocabulary: MeterWords = MeterWords.BUILT_IN): DayLook =
        DayLook(MoodMix.dominant(entries), vocabulary.labels(MoodMix.topWords(entries)))

    /**
     * The heading over the header's top tags and top words (Q19); null when it shows neither. "Today's"
     * only on today's note: the same header tops a past daily note in the reader.
     */
    fun topHeading(hasTags: Boolean, hasWords: Boolean, isToday: Boolean = true): String? {
        val what = when {
            hasTags && hasWords -> "top tags and words"
            hasTags -> "top tags"
            hasWords -> "top words"
            else -> return null
        }
        return if (isToday) "Today's $what" else what.replaceFirstChar { it.uppercase() }
    }
}
