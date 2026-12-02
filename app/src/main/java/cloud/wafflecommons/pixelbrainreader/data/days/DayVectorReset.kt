package cloud.wafflecommons.pixelbrainreader.data.days

import javax.inject.Inject

/**
 * Clears the days' vectors when the embedder changes (Days like this, 13.6, SB4): the notes' search
 * wipes its own embeddings on a new [cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine.EMBEDDER_SCHEMA_VERSION]
 * and calls this, so no day is compared across two models; the indexer then embeds every day again.
 * It only deletes: the notes' search still never reads a day.
 */
class DayVectorReset @Inject constructor(private val store: RoomDayVectorStore) {
    suspend fun clear() = store.deleteAll()
}
