package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.DaysLikeQuestion
import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorTableSignature
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A past day like the asked one: its facts (for its line) and how alike. */
data class SimilarDay(val facts: DayFacts, val score: Float) {
    val day: LocalDate get() = facts.day
}

/** What "days like today" hands the chat: the French context and the days' notes as its sources. */
data class DaysLikeContext(val context: String, val sources: List<String>)

/**
 * Days like this (13.6, SB4): the past days most like today, for Daily's block and the chat.
 *
 * Today's document is built now and embedded now, never stored (settled decision #3); the past
 * days' vectors come from `day_vectors`, kept by [DayIndexer] in the indexing worker's runs and read
 * a page at a time, then cached until the table changes. Private notes count only while the owner's
 * switch is on and the journal is unlocked (settled decisions #20, #21). Nothing on a read-only
 * device: the AI is off there.
 */
@Singleton
class DaysLikeRepository @Inject constructor(
    private val facts: DayFactsReader,
    private val store: RoomDayVectorStore,
    private val dao: DayVectorDao,
    private val vectorSearchEngine: VectorSearchEngine,
    private val modesRepository: ModesRepository
) {
    private val lock = Mutex()
    private var storedKey: DayVectorTableSignature? = null
    private var stored: List<StoredDayVector> = emptyList()
    private var queryKey: String? = null
    private var queryVector: FloatArray? = null

    /** The past days most like [today] under [visibility], best first; empty when none clears the floor. */
    suspend fun likeToday(today: LocalDate, visibility: Visibility): List<SimilarDay> = find(today, visibility)?.second.orEmpty()

    /**
     * The chat's context for "days like today" under the current mode, or null when no day is like it
     * (the answer then has nothing to read, like an empty retrieval).
     */
    suspend fun chatContext(today: LocalDate): DaysLikeContext? = chatContext(today, modesRepository.visibility.value)

    /** [chatContext] under [visibility]: the days it hides stay out, and the mood and health under screen-share safe. */
    suspend fun chatContext(today: LocalDate, visibility: Visibility): DaysLikeContext? {
        val (todayFacts, days) = find(today, visibility) ?: return null
        if (days.isEmpty()) return null
        val context = DaysLikeQuestion.context(todayFacts, days.map { it.facts }, hideHealth = visibility.hideHealth)
        return DaysLikeContext(context, days.map { it.facts.path })
    }

    private suspend fun find(today: LocalDate, visibility: Visibility): Pair<DayFacts, List<SimilarDay>>? =
        withContext(Dispatchers.IO) {
            if (VaultWriteGate.readOnly) return@withContext null
            val vectors = storedVectors()
            if (vectors.isEmpty()) return@withContext null
            val todayFacts = facts.todayFacts(today)
            // Nothing yet to compare (no check-in, no line written, no game): no day is "like" it.
            if (!DayDocument.hasSubstance(todayFacts)) return@withContext null
            val allowPrivate = facts.privateAllowed()
            val own = if (allowPrivate) facts.privateTexts(today)?.let(DayDocument::privatePassages).orEmpty() else emptyList()
            val passages = DayDocument.passages(todayFacts) + own
            val query = queryVectorFor(passages) ?: return@withContext null
            val matches = DayRanking.rank(query, today, today, vectors, allowPrivate)
                .filter { visibility.isVisible(DayDocument.notePath(it.day)) }
            val byDay = facts.factsFor(matches.map { it.day })
            todayFacts to matches.map { SimilarDay(byDay[it.day] ?: DayFacts(it.day), it.score) }
        }

    /** The stored vectors, read again only when the table changed. */
    private suspend fun storedVectors(): List<StoredDayVector> = lock.withLock {
        val key = dao.signature()
        if (key != storedKey) {
            stored = store.all()
            storedKey = key
        }
        stored
    }

    /** Today's vector, embedded again only when today's document changed. */
    private suspend fun queryVectorFor(passages: List<String>): FloatArray? {
        if (passages.isEmpty()) return null
        val key = DayDocument.signature(passages)
        lock.withLock { if (key == queryKey) return queryVector }
        val vector = DayRanking.meanVector(passages.map { vectorSearchEngine.embed(it) }) ?: return null
        lock.withLock {
            queryKey = key
            queryVector = vector
        }
        return vector
    }
}
