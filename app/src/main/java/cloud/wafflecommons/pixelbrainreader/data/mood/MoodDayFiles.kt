package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.random.Random

/** Where the day files are, and which files are days (13.5, default 18). */
object MoodFiles {

    const val DIR = "10_Journal/data/health/mood"

    fun path(date: LocalDate): String = "$DIR/$date.json"

    /**
     * The day a file holds: its name is exactly `yyyy-MM-dd.json` for a real date (15 characters,
     * `LocalDate.parse` of the first 10). Null for anything else: the legacy `config.json`, a
     * `.corrupt-<millis>` copy, `2026-02-30.json`.
     */
    fun dateOf(fileName: String): LocalDate? {
        if (fileName.length != NAME_LENGTH || !fileName.endsWith(".json")) return null
        val stem = fileName.substring(0, DATE_LENGTH)
        val shaped = stem.indices.all { i -> if (i == 4 || i == 7) stem[i] == '-' else stem[i] in '0'..'9' }
        if (!shaped) return null
        return runCatching { LocalDate.parse(stem) }.getOrNull()
    }

    private const val DATE_LENGTH = 10
    private const val NAME_LENGTH = DATE_LENGTH + 5
}

/** A check-in's id (MD5): 8 lowercase hex characters, random, unique in its day. */
object MoodEntryIds {

    const val LENGTH = 8

    /** The longest id this version keeps as it is (a hand-edited file may hold its own). */
    private const val MAX_LENGTH = 32

    /** `"%08x".format(Locale.ROOT, random.nextInt())`: always 8 characters. */
    fun newId(random: Random = Random.Default): String = "%08x".format(Locale.ROOT, random.nextInt())

    /** Usable as an id: 1 to 32 characters, no whitespace, not starting with '#' (Room's position keys). */
    fun isValid(id: String?): Boolean =
        id != null && id.length in 1..MAX_LENGTH && id.none { it.isWhitespace() } && !id.startsWith("#")

    /**
     * [entries] in their order, each with a valid id unique in the day: a valid id seen for the
     * first time is kept; a missing, invalid or repeated one gets [next]() (drawn again while it
     * collides with an id of the day).
     */
    fun assign(entries: List<MoodEntryDto>, next: () -> String = { newId() }): List<MoodEntryDto> {
        // Every valid id of the day, the later entries' included: a new id never takes one of them.
        val taken = entries.mapNotNullTo(HashSet()) { entry -> entry.id?.takeIf { isValid(it) } }
        val seen = HashSet<String>()
        return entries.map { entry ->
            val id = entry.id
            if (id != null && isValid(id) && seen.add(id)) {
                entry
            } else {
                var fresh = next()
                while (fresh in taken) fresh = next()
                taken += fresh
                seen += fresh
                entry.copy(id = fresh)
            }
        }
    }

    /** Each entry's Room key, in file order: its id when valid and first seen, else "#<index>". */
    fun rowKeys(entries: List<MoodEntryDto>): List<String> {
        val seen = HashSet<String>()
        return entries.mapIndexed { index, entry ->
            val id = entry.id
            if (id != null && isValid(id) && seen.add(id)) id else "#$index"
        }
    }
}

/** A day file's Room rows (MD5): one row per entry, never merged. */
object MoodRows {

    /** Joins a check-in's tags in Room's `activities`, and its feelings words in `feelings` (v14): a value holding a comma stays whole. */
    const val TAG_SEPARATOR = '\u001F'

    /**
     * One row per entry: key from [MoodEntryIds.rowKeys], position = file index, timestamp = date +
     * time read as UTC: an ordering key, never an instant, so the rows don't follow the phone's zone
     * and a time in the hour a spring-forward skips keeps its place. `entryId` = the entry's id ONLY
     * when that id is the row's key (valid and first seen in its day); a repeated or invalid id is
     * stored as null, so a fix or a delete of that entry goes by its content and place
     * (MoodEntryMatch), never to the first entry holding the id.
     *
     * The only way rows are made (the reconcile and every write), so an unchanged file always gives
     * equal rows, wherever the phone is.
     */
    fun of(date: LocalDate, entries: List<MoodEntryDto>): List<MoodEntity> {
        val keys = MoodEntryIds.rowKeys(entries)
        return entries.mapIndexed { index, entry ->
            val time = normalizedTime(entry.time)
            val key = keys[index]
            MoodEntity(
                timestamp = LocalDateTime.of(date, LocalTime.parse(time)).toEpochSecond(ZoneOffset.UTC) * 1000,
                date = date.toString(),
                time = time,
                score = entry.score,
                label = entry.label,
                activities = entry.activities.joinToString(TAG_SEPARATOR.toString()),
                note = entry.note,
                entryKey = key,
                entryId = entry.id?.takeIf { it == key },
                position = index,
                energy = entry.energy.orEmpty(),
                quadrant = entry.quadrant.orEmpty(),
                feelings = entry.feelings.joinToString(TAG_SEPARATOR.toString())
            )
        }
    }

    /** "HH:mm" as Room keeps it; an unreadable time reads as noon (as before 13.5). */
    fun normalizedTime(raw: String): String {
        val time = runCatching { LocalTime.parse(raw.trim()) }.getOrNull() ?: LocalTime.NOON
        return String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
    }

    /** The check-in's tags as written, blanks dropped. */
    fun tagsOf(entity: MoodEntity): List<String> =
        entity.activities.split(TAG_SEPARATOR).filter { it.isNotBlank() }

    /** The check-in's feelings words as written (v14), blanks dropped. */
    fun feelingsOf(entity: MoodEntity): List<String> =
        entity.feelings.split(TAG_SEPARATOR).filter { it.isNotBlank() }

    /** The check-in as the screens read it: its id only when the row is keyed by it, its key and its place. */
    fun toEntry(entity: MoodEntity): MoodEntry = MoodEntry(
        time = entity.time,
        score = entity.score,
        label = entity.label,
        activities = tagsOf(entity),
        note = entity.note,
        id = entity.entryId ?: "",
        key = entity.entryKey,
        position = entity.position,
        energy = entity.energy.takeIf { it.isNotBlank() },
        quadrant = entity.quadrant.takeIf { it.isNotBlank() },
        feelings = feelingsOf(entity)
    )
}
