package cloud.wafflecommons.pixelbrainreader.data.local.entity

import androidx.room.Entity

/**
 * One past day's vector for Days like this (13.6, SB4): the mean of its day document's passages,
 * embedded by the same on-device model as the notes. A table of its own, so no note search (RAG,
 * hybrid search, related while writing, the golden set) ever reads a day.
 *
 * [variant] 0 is the day's document; 1 adds the day's private notes, kept only while the owner lets
 * private notes reach the AI (settled decision #20). [vector] is the floats joined by commas, as the
 * embeddings table keeps them; [signature] is the hash of the document it was embedded from, so a
 * day whose note, mood or play changed is embedded again. Today is never stored (settled decision #3).
 */
@Entity(tableName = "day_vectors", primaryKeys = ["day", "variant"])
data class DayVectorEntity(
    /** `yyyy-MM-dd`. */
    val day: String,
    val variant: Int,
    val vector: String,
    val signature: String,
    val updatedAt: Long
)
