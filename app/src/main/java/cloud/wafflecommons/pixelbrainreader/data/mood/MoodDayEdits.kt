package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodSummaryDto

/**
 * Finds a shown check-in in its day file as read now (MD5).
 * - An entry with a valid id is found by its id alone, whatever its content.
 * - An id-less entry is found by its content and position: first the entry at
 *   [MoodEntry.position] if its content is equal; else the only entry in the file with equal
 *   content; else null (two twins away from their places are never guessed).
 *
 * Content = normalizedTime(time), score, label, activities without blanks, note (blank = null),
 * and the Mood Meter's part (v14): energy and quadrant (blank = null), feelings without blanks. Ids
 * are not compared for an id-less entry: a widget write may have given the day's entries their ids
 * since the tab last read Room.
 */
object MoodEntryMatch {

    fun indexIn(entries: List<MoodEntryDto>, entry: MoodEntry): Int? {
        if (MoodEntryIds.isValid(entry.id)) {
            return entries.indexOfFirst { it.id == entry.id }.takeIf { it >= 0 }
        }
        val wanted = Content.of(entry)
        val atItsPlace = entries.getOrNull(entry.position)
        if (atItsPlace != null && Content.of(atItsPlace) == wanted) return entry.position
        return entries.indices.filter { Content.of(entries[it]) == wanted }.singleOrNull()
    }

    /** What a check-in says, normalized the same way on both sides. */
    private data class Content(
        val time: String,
        val score: Int,
        val label: String,
        val activities: List<String>,
        val note: String?,
        val energy: String?,
        val quadrant: String?,
        val feelings: List<String>
    ) {
        companion object {
            fun of(entry: MoodEntry): Content =
                of(entry.time, entry.score, entry.label, entry.activities, entry.note, entry.energy, entry.quadrant, entry.feelings)

            fun of(dto: MoodEntryDto): Content =
                of(dto.time, dto.score, dto.label, dto.activities, dto.note, dto.energy, dto.quadrant, dto.feelings)

            private fun of(
                time: String,
                score: Int,
                label: String,
                activities: List<String>,
                note: String?,
                energy: String?,
                quadrant: String?,
                feelings: List<String>
            ): Content = Content(
                time = MoodRows.normalizedTime(time),
                score = score,
                label = label,
                activities = activities.filter { it.isNotBlank() },
                note = note?.takeIf { it.isNotBlank() },
                energy = energy?.takeIf { it.isNotBlank() },
                quadrant = quadrant?.takeIf { it.isNotBlank() },
                feelings = feelings.filter { it.isNotBlank() }
            )
        }
    }
}

/** The pure edits of a day's entries (13.5, MD4, MD5). Ids are assigned by the caller, after. */
object MoodDayEdits {

    /** A new check-in is appended: it never replaces another, same minute included (default 17). */
    fun added(entries: List<MoodEntryDto>, entry: MoodEntryDto): List<MoodEntryDto> = entries + entry

    /**
     * The entry at [index] with its new score, label, tags and note. With [meter], its Mood Meter part as
     * chosen ([withMeter]); without, the part as written but for a quadrant the new face derives or rules
     * out ([keptQuadrant]). Its time and id are kept.
     */
    fun updated(
        entries: List<MoodEntryDto>,
        index: Int,
        score: Int,
        label: String,
        activities: List<String>,
        note: String?,
        meter: MoodMeterChoice? = null
    ): List<MoodEntryDto> = entries.mapIndexed { i, entry ->
        if (i != index) return@mapIndexed entry
        val fixed = entry.copy(score = score, label = label, activities = activities, note = note)
        if (meter != null) withMeter(fixed, meter) else fixed.copy(quadrant = keptQuadrant(entry, score))
    }

    /**
     * The quadrant a fix without the Mood Meter writes for [entry] with its new [score] (v14, MM1): as
     * written while the face is the same, or when the key is one this version doesn't know; else the
     * quadrant the check-in showed carries over as its pick, written only while it is a pick between the
     * new face's quadrants ([MoodMeter.storedQuadrant]). A day file never keeps a quadrant its face
     * derives or rules out.
     */
    fun keptQuadrant(entry: MoodEntryDto, score: Int): String? = keptQuadrant(entry.score, entry.energy, entry.quadrant, score)

    /**
     * [keptQuadrant] from a check-in's fields as written: its [writtenScore], energy and quadrant keys. The
     * check-in sheet shows the same pick while a fix leaves the Mood Meter untouched (the review of MM3).
     */
    fun keptQuadrant(writtenScore: Int, energyKey: String?, quadrantKey: String?, score: Int): String? {
        if (score == writtenScore) return quadrantKey
        val picked = MoodQuadrant.fromKey(quadrantKey)
        if (picked == null && !quadrantKey.isNullOrBlank()) return quadrantKey
        val energy = MoodEnergy.fromKey(energyKey)
        return MoodMeter.storedQuadrant(score, energy, MoodMeter.quadrantOf(writtenScore, energy, picked))?.key
    }

    /**
     * [entry] with the [energy] a quick log gave it (v14, MM4: the evening check-in, the Mood widget): its
     * words and the rest stay as written, and its quadrant follows the new energy as [keptQuadrant] makes
     * it follow a new face: the quadrant it showed carries over while it is a pick between the new
     * candidates, and goes once the face and the new energy name one or rule it out. A quadrant key this
     * version doesn't know stays as written. The energy it already has: [entry] unchanged.
     */
    fun withEnergy(entry: MoodEntryDto, energy: MoodEnergy?): MoodEntryDto {
        if (entry.energy == energy?.key) return entry
        val picked = MoodQuadrant.fromKey(entry.quadrant)
        val quadrant = if (picked == null && !entry.quadrant.isNullOrBlank()) {
            entry.quadrant
        } else {
            val shown = MoodMeter.quadrantOf(entry.score, MoodEnergy.fromKey(entry.energy), picked)
            MoodMeter.storedQuadrant(entry.score, energy, shown)?.key
        }
        return entry.copy(energy = energy?.key, quadrant = quadrant)
    }

    /**
     * [entry] with [meter] written in (v14, MM1): the energy's key, the quadrant only when it is a pick
     * between quadrants for the entry's face and energy ([MoodMeter.storedQuadrant]), the feelings
     * cleaned ([MoodMeter.cleanFeelings]); a skipped step leaves its field out. Null: [entry] as it is.
     * An energy or a quadrant key this version doesn't know stays as written unless the choice puts a
     * known one in its place (MM7's review): the sheet can't show it, so a skipped step never cleared it,
     * as [keptQuadrant] and [withEnergy] keep one.
     */
    fun withMeter(entry: MoodEntryDto, meter: MoodMeterChoice?): MoodEntryDto {
        if (meter == null) return entry
        return entry.copy(
            energy = meter.energy?.key ?: entry.energy?.takeIf { it.isNotBlank() && MoodEnergy.fromKey(it) == null },
            quadrant = MoodMeter.storedQuadrant(entry.score, meter.energy, meter.quadrant)?.key
                ?: entry.quadrant?.takeIf { it.isNotBlank() && MoodQuadrant.fromKey(it) == null },
            feelings = MoodMeter.cleanFeelings(meter.feelings)
        )
    }

    /**
     * A new check-in as its day file holds it, without an id yet: its Mood Meter part written by
     * [withMeter] from the keys it carries (an energy or a quadrant key this version doesn't know is left
     * out; the feelings keys are written cleaned, whatever they are).
     */
    fun newEntry(entry: MoodEntry, note: String?): MoodEntryDto = withMeter(
        MoodEntryDto(time = entry.time, score = entry.score, label = entry.label, activities = entry.activities, note = note),
        MoodMeterChoice(MoodEnergy.fromKey(entry.energy), MoodQuadrant.fromKey(entry.quadrant), entry.feelings)
    )

    /** True when [meter] would write, for [score], the Mood Meter part [current] already holds; null changes nothing. */
    fun meterUnchanged(current: MoodEntryDto, score: Int, meter: MoodMeterChoice?): Boolean {
        if (meter == null) return true
        val written = withMeter(current.copy(score = score), meter)
        return written.energy == current.energy && written.quadrant == current.quadrant && written.feelings == current.feelings
    }

    fun removed(entries: List<MoodEntryDto>, index: Int): List<MoodEntryDto> = entries.filterIndexed { i, _ -> i != index }

    /** [entry] back at [position] (clamped to 0..size); unchanged when an entry with its id is there. */
    fun restored(entries: List<MoodEntryDto>, entry: MoodEntryDto, position: Int): List<MoodEntryDto> {
        val id = entry.id
        if (id != null && MoodEntryIds.isValid(id) && entries.any { it.id == id }) return entries
        return entries.toMutableList().apply { add(position.coerceIn(0, size), entry) }
    }

    /** Null without entries; else the average and `set.forAverage(average)`. */
    fun summaryOf(entries: List<MoodEntryDto>, set: MoodEmojiSet): MoodSummaryDto? {
        if (entries.isEmpty()) return null
        val average = entries.map { it.score }.average()
        return MoodSummaryDto(average, set.forAverage(average))
    }
}
