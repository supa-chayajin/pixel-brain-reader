package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.DaysLikeQuestion
import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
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

/** The days like one day, as the reader's card shows them (13.6, SB4, the owner's answer of 2026-12-02). */
sealed interface DaysLikeResult {
    /** The day has no vector yet (the days aren't indexed, or not this one): its similar days come once it is. */
    data object NotIndexed : DaysLikeResult

    /** The day holds nothing a day is compared by (13.7, F1): it never gets a vector, so nothing to wait for. */
    data object NothingWritten : DaysLikeResult

    /** The days like it, best first; empty when none clears the floor (or today holds nothing yet). */
    data class Found(val days: List<SimilarDay>) : DaysLikeResult
}

/**
 * Days like this (13.6, SB4): the past days most like today, for Daily's block and the chat.
 *
 * Today's document is built now and embedded now, never stored (settled decision #3); the past
 * days' vectors come from `day_vectors`, kept by [DayIndexer] in the indexing worker's runs and read
 * a page at a time, then cached until the table changes. Private notes count only while the owner's
 * switch is on and the journal is unlocked (settled decisions #20, #21). Nothing on a read-only
 * device: the AI is off there. The reader's card asks for any past day ([likeDay]), through its
 * stored vector.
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

    /**
     * The past days most like [day] (a daily note open in the reader) under [visibility]. A past day
     * is compared through its stored vector, so the model never loads; today through what Daily's
     * block reads ([likeToday]). The day itself, today and later never come back ([DayRanking]).
     * Nothing on a read-only device, unless its debug switch (IX).
     */
    suspend fun likeDay(day: LocalDate, today: LocalDate, visibility: Visibility): DaysLikeResult =
        withContext(Dispatchers.IO) {
            if (!ReadOnlyIndexing.indexes) return@withContext DaysLikeResult.Found(emptyList())
            vectorSearchEngine.ensureSchemaVersion()
            val vectors = storedVectors()
            when {
                day.isAfter(today) || vectors.isEmpty() -> DaysLikeResult.NotIndexed
                day == today -> DaysLikeResult.Found(find(today, visibility)?.second.orEmpty())
                else -> {
                    // The private variant only while the switch is on and the journal open (#20, #21).
                    val allowPrivate = facts.privateAllowed()
                    val own = vectors.filter { it.day == day }
                    val query = own.firstOrNull { allowPrivate && it.variant == DayVariant.WITH_PRIVATE }
                        ?: own.firstOrNull { it.variant == DayVariant.PUBLIC }
                        ?: return@withContext if (writtenOn(day)) DaysLikeResult.NotIndexed else DaysLikeResult.NothingWritten
                    DaysLikeResult.Found(similar(DayRanking.rank(query.vector, day, today, vectors, allowPrivate), visibility))
                }
            }
        }

    /** True when [day] holds something its vector is made from (DayIndexer embeds no empty day). */
    private suspend fun writtenOn(day: LocalDate): Boolean =
        DayDocument.passages(facts.factsFor(listOf(day))[day] ?: DayFacts(day)).isNotEmpty()

    /**
     * The matches [visibility] shows, with their facts (for their lines). DA (15.0): the facts first, so
     * visibility judges the day's real note, an archived one too.
     */
    private suspend fun similar(matches: List<DayMatch>, visibility: Visibility): List<SimilarDay> {
        val byDay = facts.factsFor(matches.map { it.day })
        return matches.mapNotNull { match ->
            val dayFacts = byDay[match.day] ?: DayFacts(match.day)
            SimilarDay(dayFacts, match.score).takeIf { visibility.isVisible(dayFacts.path) }
        }
    }

    private suspend fun find(today: LocalDate, visibility: Visibility): Pair<DayFacts, List<SimilarDay>>? =
        withContext(Dispatchers.IO) {
            if (!ReadOnlyIndexing.indexes) return@withContext null
            // A new embedder wipes the days' vectors first: none is compared across two models.
            vectorSearchEngine.ensureSchemaVersion()
            val vectors = storedVectors()
            if (vectors.isEmpty()) return@withContext null
            val todayFacts = facts.todayFacts(today)
            // Nothing yet to compare (no check-in, no line written, no game): no day is "like" it.
            if (!DayDocument.hasSubstance(todayFacts)) return@withContext null
            val allowPrivate = facts.privateAllowed()
            val own = if (allowPrivate) facts.privateTexts(today)?.let(DayDocument::privatePassages).orEmpty() else emptyList()
            val passages = DayDocument.passages(todayFacts) + own
            val query = queryVectorFor(passages) ?: return@withContext null
            todayFacts to similar(DayRanking.rank(query, today, today, vectors, allowPrivate), visibility)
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
