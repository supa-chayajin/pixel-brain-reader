package cloud.wafflecommons.pixelbrainreader.data.brainmap

import android.os.SystemClock
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine
import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyIndexing
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingTableSignature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The brain map (15.0's BM): the last one drawn shows at once ([lastDrawn]), and [current] draws it
 * again only when the index changed since. Reads the vectors the search reads; writes nothing but its
 * own file outside the vault, so it runs on every device that indexes ([ReadOnlyIndexing.indexes]),
 * and on no other: a read-only device whose switch was turned off keeps its vectors, never a map.
 */
@Singleton
class BrainMapRepository @Inject constructor(
    private val cache: BrainMapCache,
    private val engine: dagger.Lazy<VectorSearchEngine>,
    private val embeddingDao: EmbeddingDao
) {
    private val lock = Mutex()

    /** The map last drawn in this process: kept should its file not be (a full disk), so it isn't drawn again at each opening. */
    @Volatile
    private var drawn: BrainMap? = null

    /** The map as last drawn (its file, read each time: a fresh clone's reset deletes it), or null. */
    suspend fun lastDrawn(): BrainMap? {
        if (!ReadOnlyIndexing.indexes) return null
        return withContext(Dispatchers.IO) { cache.read() }
    }

    /**
     * The map for the index as it stands: the last one while the index is unchanged, else drawn again
     * (seconds on a large vault); an empty one on a device that doesn't index.
     */
    suspend fun current(): BrainMap {
        if (!ReadOnlyIndexing.indexes) return BrainMap()
        return lock.withLock {
            val signature = embeddingDao.signature()
            // A move keeps the table's signature: the notes the index holds say whether a map still
            // names them as they are (the distinct paths come from the index on the column alone).
            val embedded = embeddingDao.fileIds().toHashSet()
            val previous = drawn ?: lastDrawn()
            if (previous != null && previous.isFor(signature, embedded)) return@withLock previous
            // Once started, a drawing runs to its end and is kept, whoever stops waiting for it: leaving
            // the pane half-way no longer throws the work away, and the next opening shows it at once.
            withContext(NonCancellable) { draw(signature, embedded, previous) }
        }
    }

    private suspend fun draw(signature: EmbeddingTableSignature, embedded: Set<String>, previous: BrainMap?): BrainMap {
        val started = SystemClock.elapsedRealtime()
        // The engine is built off the main thread too, should this be its first use.
        val notes = withContext(Dispatchers.IO) { engine.get().noteMeans(BrainMapNotes::onMap, embedded) }
        val read = SystemClock.elapsedRealtime()
        val map = withContext(Dispatchers.Default) { BrainMapBuilder.build(notes, signature, previous, WORKERS) }
        // Counts and times only, never a path: how long a drawing takes on each device.
        Log.i(TAG, "Drawn: ${notes.size} notes, ${map.groups} groups, read in ${read - started} ms, laid out in ${SystemClock.elapsedRealtime() - read} ms")
        drawn = map
        withContext(Dispatchers.IO) { cache.write(map) }
        return map
    }

    private companion object {
        /** The neighbours' threads: as many as the model's own inference uses at most. */
        val WORKERS = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

        const val TAG = "BrainMap"
    }
}
