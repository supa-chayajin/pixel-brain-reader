package cloud.wafflecommons.pixelbrainreader.data.brainmap

import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The brain map's groups (15.0's BM): spherical k-means over the notes' mean vectors (cosine, each
 * centre the normalised mean of its notes), started k-means++ style from a fixed seed, so the same
 * notes fall in the same groups each time. Groups are numbered by size, the largest first.
 */
object MapClusters {

    const val MIN_GROUPS = 2
    const val MAX_GROUPS = 12

    /** Below this many notes the map is one group. */
    const val MIN_NOTES = 6

    private const val ROUNDS = 50

    /** About one group per three notes squared: 30 notes make 3 groups, 300 make 10, 432 and more 12. */
    fun countFor(notes: Int): Int =
        if (notes < MIN_NOTES) 1 else sqrt(notes / 3.0).roundToInt().coerceIn(MIN_GROUPS, MAX_GROUPS)

    /** Each note's group among [groups] (fewer when there are fewer notes), for unit [vectors]. */
    fun assign(vectors: List<FloatArray>, groups: Int, seed: Long): IntArray {
        val n = vectors.size
        if (n == 0) return IntArray(0)
        val k = groups.coerceIn(1, n)
        if (k == 1) return IntArray(n)
        val rng = Random(seed)
        val centres = seeds(vectors, k, rng)
        val assignment = IntArray(n) { -1 }
        for (round in 0 until ROUNDS) {
            var changed = false
            for (i in 0 until n) {
                val best = closest(vectors[i], centres)
                if (best != assignment[i]) {
                    assignment[i] = best
                    changed = true
                }
            }
            if (!changed) break
            recentre(vectors, assignment, centres)
        }
        return bySize(assignment, k)
    }

    /** k-means++: the first centre at random, each next one drawn with odds that grow with its distance to the nearest. */
    private fun seeds(vectors: List<FloatArray>, k: Int, rng: Random): Array<FloatArray> {
        val n = vectors.size
        val centres = Array(k) { FloatArray(vectors[0].size) }
        vectors[rng.nextInt(n)].copyInto(centres[0])
        val nearest = FloatArray(n) { distance(vectors[it], centres[0]) }
        for (c in 1 until k) {
            var total = 0.0
            for (d in nearest) total += d.toDouble() * d
            val pick = if (total <= 0.0) {
                rng.nextInt(n)
            } else {
                var target = rng.nextDouble() * total
                var chosen = n - 1
                for (i in 0 until n) {
                    target -= nearest[i].toDouble() * nearest[i]
                    if (target <= 0.0) {
                        chosen = i
                        break
                    }
                }
                chosen
            }
            vectors[pick].copyInto(centres[c])
            for (i in 0 until n) nearest[i] = min(nearest[i], distance(vectors[i], centres[c]))
        }
        return centres
    }

    /** Each centre moved to its notes' normalised mean; an empty group takes the note farthest from its own centre. */
    private fun recentre(vectors: List<FloatArray>, assignment: IntArray, centres: Array<FloatArray>) {
        val k = centres.size
        val dims = centres[0].size
        val sums = Array(k) { FloatArray(dims) }
        val sizes = IntArray(k)
        for (i in vectors.indices) {
            val g = assignment[i]
            sizes[g]++
            val v = vectors[i]
            val s = sums[g]
            for (t in 0 until dims) s[t] += v[t]
        }
        for (g in 0 until k) {
            if (sizes[g] > 0) {
                normalised(sums[g])?.copyInto(centres[g])
                continue
            }
            var far = -1
            var farthest = -1f
            for (i in vectors.indices) {
                if (sizes[assignment[i]] < 2) continue
                val d = distance(vectors[i], centres[assignment[i]])
                if (d > farthest) {
                    farthest = d
                    far = i
                }
            }
            if (far < 0) continue
            sizes[assignment[far]]--
            assignment[far] = g
            sizes[g] = 1
            vectors[far].copyInto(centres[g])
        }
    }

    private fun closest(v: FloatArray, centres: Array<FloatArray>): Int {
        var best = 0
        var bestDot = Float.NEGATIVE_INFINITY
        for (c in centres.indices) {
            val d = MapLayout.dot(v, centres[c])
            if (d > bestDot) {
                bestDot = d
                best = c
            }
        }
        return best
    }

    /** Groups renumbered by size, the largest first (a tie: the one holding the earlier note). */
    private fun bySize(assignment: IntArray, k: Int): IntArray {
        val sizes = IntArray(k)
        val first = IntArray(k) { Int.MAX_VALUE }
        assignment.forEachIndexed { i, g ->
            sizes[g]++
            if (i < first[g]) first[g] = i
        }
        val order = (0 until k).filter { sizes[it] > 0 }
            .sortedWith(compareByDescending<Int> { sizes[it] }.thenBy { first[it] })
        val renamed = IntArray(k) { -1 }
        order.forEachIndexed { place, g -> renamed[g] = place }
        return IntArray(assignment.size) { renamed[assignment[it]] }
    }

    private fun distance(a: FloatArray, b: FloatArray): Float = max(0f, 1f - MapLayout.dot(a, b))

    internal fun normalised(v: FloatArray): FloatArray? {
        var s = 0f
        for (x in v) s += x * x
        val norm = sqrt(s)
        if (norm <= 1e-12f || norm.isNaN()) return null
        return FloatArray(v.size) { v[it] / norm }
    }
}
