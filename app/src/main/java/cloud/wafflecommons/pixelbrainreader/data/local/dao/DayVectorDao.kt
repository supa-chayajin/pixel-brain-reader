package cloud.wafflecommons.pixelbrainreader.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DayVectorEntity

/** A stored day's document hash: what the indexer compares before it embeds the day again. */
data class DaySignatureRow(val day: String, val variant: Int, val signature: String)

/** A stored day's vector as the table keeps it (the floats joined by commas), and its row id. */
data class DayVectorText(val rowId: Long, val day: String, val variant: Int, val vector: String)

/** Changes whenever a day vector is added, replaced or removed: the search's cache key. */
data class DayVectorTableSignature(val count: Int, val newest: Long?, val total: Long?)

/** Days like this (13.6, SB4): the past days' vectors, apart from the notes' embeddings. */
@Dao
interface DayVectorDao {
    @Upsert
    suspend fun upsert(row: DayVectorEntity)

    @Query("SELECT day, variant, signature FROM day_vectors")
    suspend fun signatures(): List<DaySignatureRow>

    /** The stored vectors after [afterRowId], in row order, [limit] at a time. */
    @Query("SELECT rowid AS rowId, day, variant, vector FROM day_vectors WHERE rowid > :afterRowId ORDER BY rowid LIMIT :limit")
    suspend fun vectorPage(afterRowId: Long, limit: Int): List<DayVectorText>

    @Query("SELECT COUNT(*) AS count, MAX(updatedAt) AS newest, SUM(updatedAt) AS total FROM day_vectors")
    suspend fun signature(): DayVectorTableSignature

    @Query("DELETE FROM day_vectors WHERE day = :day AND variant = :variant")
    suspend fun delete(day: String, variant: Int)

    /** Every vector of a variant: the private ones when the owner keeps private notes out of the AI. */
    @Query("DELETE FROM day_vectors WHERE variant = :variant")
    suspend fun deleteVariant(variant: Int)

    /** Every day's vector: the embedder changed, so none compares with a new query any more. */
    @Query("DELETE FROM day_vectors")
    suspend fun deleteAll()
}
