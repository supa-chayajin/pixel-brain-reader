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
 * Content = normalizedTime(time), score, label, activities without blanks, and note
 * (blank = null). Ids are not compared for an id-less entry: a widget write may have given the
 * day's entries their ids since the tab last read Room.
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
    private data class Content(val time: String, val score: Int, val label: String, val activities: List<String>, val note: String?) {
        companion object {
            fun of(entry: MoodEntry): Content = of(entry.time, entry.score, entry.label, entry.activities, entry.note)

            fun of(dto: MoodEntryDto): Content = of(dto.time, dto.score, dto.label, dto.activities, dto.note)

            private fun of(time: String, score: Int, label: String, activities: List<String>, note: String?): Content =
                Content(
                    time = MoodRows.normalizedTime(time),
                    score = score,
                    label = label,
                    activities = activities.filter { it.isNotBlank() },
                    note = note?.takeIf { it.isNotBlank() }
                )
        }
    }
}

/** The pure edits of a day's entries (13.5, MD4, MD5). Ids are assigned by the caller, after. */
object MoodDayEdits {

    /** A new check-in is appended: it never replaces another, same minute included (default 17). */
    fun added(entries: List<MoodEntryDto>, entry: MoodEntryDto): List<MoodEntryDto> = entries + entry

    /** The entry at [index] with its new score, label, tags and note; its time and id are kept. */
    fun updated(
        entries: List<MoodEntryDto>,
        index: Int,
        score: Int,
        label: String,
        activities: List<String>,
        note: String?
    ): List<MoodEntryDto> = entries.mapIndexed { i, entry ->
        if (i == index) entry.copy(score = score, label = label, activities = activities, note = note) else entry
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
