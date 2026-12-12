package cloud.wafflecommons.pixelbrainreader.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * One check-in of a day's mood file (13.5, MD5): keyed by its day and its entry, so two check-ins
 * in the same minute are two rows. Rows are made only by `data/mood/MoodRows.of`, from the vault's
 * day file (the source of truth). The first seven parameters keep their order.
 */
@Entity(
    tableName = "moods",
    primaryKeys = ["date", "entryKey"],
    indices = [
        Index(value = ["date"])
    ]
)
data class MoodEntity(
    /** Epoch ms of date + time read as UTC: an ordering key, not an instant (no longer the key either). */
    val timestamp: Long,
    val date: String, // ISO Date "yyyy-MM-dd"
    val time: String, // "HH:mm"
    val score: Int,
    val label: String,
    /** The check-in's tags, joined by `MoodRows.TAG_SEPARATOR`. */
    val activities: String,
    val note: String?,
    /** The entry's id when it is valid and first seen in its day, else "#<index in the file>". */
    val entryKey: String = "",
    /** The entry's id, only when it is this row's key; null for an id-less, invalid or repeated one. */
    val entryId: String? = null,
    /** The entry's index in its day file. */
    val position: Int = 0,
    /** v14 (MM1, MIGRATION_35_36): the energy's key as written; "" when skipped. */
    @ColumnInfo(defaultValue = "") val energy: String = "",
    /** v14: the quadrant picked between two or more, as written; "" when derived or skipped. */
    @ColumnInfo(defaultValue = "") val quadrant: String = "",
    /** v14: the feelings words' keys, joined by `MoodRows.TAG_SEPARATOR`. */
    @ColumnInfo(defaultValue = "") val feelings: String = ""
)
