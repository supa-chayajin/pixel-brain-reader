package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.ai.IndexedChunk
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingTableSignature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.min

/** Draws the brain map from the notes' vectors (15.0's BM): pure, but for the threads it shares the neighbours between. */
object BrainMapBuilder {

    /** The map's fixed seed: the same notes draw the same map. */
    const val SEED = 0x627261696EL

    /**
     * How many nearest notes each note keeps: more than the layout's [MapLayout.NEIGHBOURS] and the
     * five a held note shows ([ShownMaps.NEIGHBOURS]), so the notes the mode or a folder chip hides
     * still leave five to show. The layout reads the first [MapLayout.NEIGHBOURS] of them, the very
     * list it would compute itself.
     */
    const val NEAR_KEPT = 32

    /**
     * The map of [notes] (sorted by path, unit vectors), for the index of [signature]. The notes
     * [previous] placed keep their places as the layout's start when they are at least half the
     * notes, so a small change to the index leaves the map much as it was. The nearest neighbours,
     * the costly part (every pair of notes), are shared between [workers] threads.
     */
    suspend fun build(
        notes: List<NoteVector>,
        signature: EmbeddingTableSignature,
        previous: BrainMap?,
        workers: Int
    ): BrainMap {
        val base = BrainMap(count = signature.count, newest = signature.newest, total = signature.total)
        val n = notes.size
        if (n == 0) return base
        val vectors = notes.map { it.vector }
        val kept = nearest(vectors, workers)
        val neighbours = kept.limitedTo(MapLayout.NEIGHBOURS)
        val graph = MapLayout.graph(neighbours)
        val places = previous?.notes?.associateBy { it.path }
        val start = places?.let { known -> Array(n) { i -> known[notes[i].path]?.let { floatArrayOf(it.x, it.y) } } }
        val xy = MapLayout.layout(vectors, neighbours, graph, SEED, start)
        val groups = MapClusters.assign(vectors, MapClusters.countFor(n), SEED)
        return base.copy(
            groups = (groups.maxOrNull() ?: -1) + 1,
            notes = List(n) { i ->
                MapNote(notes[i].path, xy[2 * i], xy[2 * i + 1], groups[i], kept.indices[i].toList())
            }
        )
    }

    private suspend fun nearest(vectors: List<FloatArray>, workers: Int): MapLayout.Neighbours = coroutineScope {
        val n = vectors.size
        val step = (n + workers.coerceIn(1, n) - 1) / workers.coerceIn(1, n)
        val parts = (0 until n step step).map { from ->
            async(Dispatchers.Default) { MapLayout.nearest(vectors, NEAR_KEPT, from, min(n, from + step)) }
        }
        MapLayout.join(parts.awaitAll())
    }

    /**
     * Each note's meaning: the normalised mean of its passages in [chunks], private passages and the
     * notes [accept] refuses left out; sorted by path, so the same index gives the same list.
     */
    // Its own call, so it runs compiled even in a debuggable app (see MapLayout's epochs).
    private fun addInto(sum: FloatArray, vector: FloatArray) {
        for (t in sum.indices) sum[t] += vector[t]
    }

    internal fun means(chunks: List<IndexedChunk>, accept: (String) -> Boolean): List<NoteVector> {
        val accepted = HashMap<String, Boolean>()
        val sums = HashMap<String, FloatArray>()
        for (chunk in chunks) {
            if (chunk.isPrivate) continue
            if (!accepted.getOrPut(chunk.fileId) { accept(chunk.fileId) }) continue
            val sum = sums.getOrPut(chunk.fileId) { FloatArray(chunk.vector.size) }
            if (sum.size != chunk.vector.size) continue
            addInto(sum, chunk.vector)
        }
        return sums.mapNotNull { (path, sum) -> MapClusters.normalised(sum)?.let { NoteVector(path, it) } }
            .sortedBy { it.path }
    }
}
