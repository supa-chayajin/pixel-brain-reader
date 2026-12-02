package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.VectorText
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DayVectorEntity
import java.time.LocalDate
import javax.inject.Inject

/** The days' vectors in Room's `day_vectors` (13.6, SB4): never in the notes' embeddings table. */
class RoomDayVectorStore @Inject constructor(private val dao: DayVectorDao) : DayVectorStore {

    override suspend fun signatures(): Map<Pair<LocalDate, DayVariant>, String> =
        dao.signatures().mapNotNull { row ->
            val day = runCatching { LocalDate.parse(row.day) }.getOrNull() ?: return@mapNotNull null
            val variant = DayVariant.of(row.variant) ?: return@mapNotNull null
            (day to variant) to row.signature
        }.toMap()

    override suspend fun put(day: LocalDate, variant: DayVariant, vector: FloatArray, signature: String) {
        dao.upsert(
            DayVectorEntity(
                day = day.toString(),
                variant = variant.code,
                vector = vector.joinToString(","),
                signature = signature,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun delete(day: LocalDate, variant: DayVariant) = dao.delete(day.toString(), variant.code)

    override suspend fun deleteVariant(variant: DayVariant) = dao.deleteVariant(variant.code)

    /** Every day's vector, when the embedder changes ([DayVectorReset]). */
    suspend fun deleteAll() = dao.deleteAll()

    /** Every stored vector, read [PAGE] rows at a time (never the table whole); an unreadable row is skipped. */
    suspend fun all(): List<StoredDayVector> {
        val out = ArrayList<StoredDayVector>()
        var after = 0L
        while (true) {
            val page = dao.vectorPage(after, PAGE)
            if (page.isEmpty()) break
            page.forEach { row ->
                val day = runCatching { LocalDate.parse(row.day) }.getOrNull()
                val variant = DayVariant.of(row.variant)
                val vector = VectorText.parse(row.vector)
                if (day != null && variant != null && vector != null) out += StoredDayVector(day, variant, vector)
            }
            after = page.last().rowId
            if (page.size < PAGE) break
        }
        return out
    }

    companion object {
        const val PAGE = 500
    }
}
