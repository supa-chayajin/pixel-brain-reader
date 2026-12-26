package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry

/**
 * What the Mood widget's sheet adds to the check-in its tap wrote (15.0, the owner's answer of
 * 2026-12-26): the face as the sheet holds it, and every part it picked. A part left alone keeps the
 * check-in's own: a second tap on the same face within the minute finds the check-in already there,
 * with what was picked the first time, and the sheet it opens starts blank, so leaving it must wipe
 * nothing. Pure.
 */
object MoodQuickDetails {

    /** What goes into the check-in, for `MoodRepository.updateEntry`. */
    data class Details(val score: Int, val activities: List<String>, val note: String?, val meter: MoodMeterChoice)

    /**
     * [entry] completed with the sheet's face [score], its tags, its note and its Mood Meter part: a new
     * energy or quadrant takes the old one's place, tags and words join the ones there, and a note goes
     * under the one there.
     */
    fun of(entry: MoodEntry, score: Int, activities: List<String>, note: String, meter: MoodMeterChoice?): Details = Details(
        score = score,
        activities = (entry.activities + activities).distinct(),
        note = listOfNotNull(entry.note, note).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifEmpty { null },
        meter = MoodMeterChoice(
            energy = meter?.energy ?: MoodEnergy.fromKey(entry.energy),
            quadrant = meter?.quadrant ?: MoodQuadrant.fromKey(entry.quadrant),
            feelings = (entry.feelings + meter?.feelings.orEmpty()).distinct()
        )
    )
}
