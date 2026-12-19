package cloud.wafflecommons.pixelbrainreader.data.brainmap

import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where each note sits on the brain map (15.0's BM): the notes' mean vectors laid out on a plane, so
 * that notes close in meaning sit close together. A small UMAP (McInnes, Healy and Melville, 2018):
 * each note's nearest neighbours by cosine, each link weighted by how far past the note's nearest
 * neighbour it reaches, then a layout pulled along the links and pushed away from random others.
 * Pure and seeded: the same vectors give the same map.
 */
object MapLayout {

    /** The neighbours each note is linked to (UMAP's default). */
    const val NEIGHBOURS = 15

    /** Passes over the links: UMAP takes 500 below 10,000 points; 200 already settle a vault. */
    const val EPOCHS = 200

    private const val NEGATIVE_SAMPLES = 5

    /** UMAP's curve for min_dist 0.1 and spread 1: how close linked notes may sit. */
    private const val A = 1.577f
    private const val B = 0.895f

    /** A step's largest move along each axis (UMAP's clip). */
    private const val CLIP = 4f

    /** A first layout spans −10…10 on its longer side, as UMAP's own. */
    private const val SPREAD = 10f

    private const val POWER_STEPS = 60
    private const val SIGMA_STEPS = 64
    private const val SIGMA_TOLERANCE = 1e-5
    private const val MIN_SIGMA_SCALE = 1e-3f

    /** A first layout starts at full speed; one that starts from the last map moves less. */
    private const val FRESH_RATE = 1f
    private const val WARM_RATE = 0.2f

    /**
     * The soft wall: a point further from the map's middle than [WALL_REACH] times the median point's
     * distance is pulled back by [WALL_PULL] of the excess each epoch, scaled like every step (measured
     * on a far group with no link to the rest: 1.6 to 1.9 of the map's reach away instead of 2.6 to 4.5,
     * its own spread unchanged).
     */
    private const val WALL_REACH = 2f
    private const val WALL_PULL = 1f

    /** Each note's [k] nearest others, nearest first: indices and cosine distances (1 − dot). */
    class Neighbours(val indices: Array<IntArray>, val distances: Array<FloatArray>) {
        val size: Int get() = indices.size

        /** Each note's [k] nearest: the first [k] of a longer list, the very list [nearest] gives for [k]. */
        fun limitedTo(k: Int): Neighbours = Neighbours(
            Array(size) { indices[it].copyOf(min(k, indices[it].size)) },
            Array(size) { distances[it].copyOf(min(k, distances[it].size)) }
        )
    }

    /** The links, both ways (a symmetric graph), with their weights in 0…1. */
    class Graph(val heads: IntArray, val tails: IntArray, val weights: FloatArray) {
        val size: Int get() = heads.size
    }

    /**
     * The [k] nearest neighbours of the notes [from] until [until] among [vectors] (unit vectors), the
     * note itself left out; a tie keeps the lower index. Rows are independent, so a caller may split
     * the notes between threads and [join] the parts.
     */
    fun nearest(vectors: List<FloatArray>, k: Int, from: Int = 0, until: Int = vectors.size): Neighbours {
        val n = vectors.size
        val kk = min(k, n - 1).coerceAtLeast(0)
        val rows = (until - from).coerceAtLeast(0)
        val indices = Array(rows) { IntArray(kk) }
        val distances = Array(rows) { FloatArray(kk) }
        for (r in 0 until rows) {
            val i = from + r
            val own = vectors[i]
            val idx = indices[r]
            val dist = distances[r]
            var filled = 0
            for (j in 0 until n) {
                if (j == i) continue
                val d = max(0f, 1f - dot(own, vectors[j]))
                val slot = when {
                    filled < kk -> filled++
                    kk > 0 && d < dist[kk - 1] -> kk - 1
                    else -> continue
                }
                var p = slot
                while (p > 0 && dist[p - 1] > d) {
                    dist[p] = dist[p - 1]
                    idx[p] = idx[p - 1]
                    p--
                }
                dist[p] = d
                idx[p] = j
            }
        }
        return Neighbours(indices, distances)
    }

    /** The parts [nearest] computed for consecutive ranges of notes, in their order. */
    fun join(parts: List<Neighbours>): Neighbours =
        Neighbours(parts.flatMap { it.indices.asList() }.toTypedArray(), parts.flatMap { it.distances.asList() }.toTypedArray())

    /**
     * UMAP's fuzzy graph: each note's links weighted exp(−(d − ρ)/σ), ρ its nearest neighbour's
     * distance and σ chosen so that its weights add up to log2(k); then each pair's two weights
     * joined as a + b − a·b. Links too weak to be sampled in [EPOCHS] passes are left out.
     */
    fun graph(neighbours: Neighbours): Graph {
        val n = neighbours.size
        if (n == 0) return Graph(IntArray(0), IntArray(0), FloatArray(0))
        val k = neighbours.indices[0].size
        if (k == 0) return Graph(IntArray(0), IntArray(0), FloatArray(0))
        val target = ln(k.toDouble()) / ln(2.0)
        val directed = HashMap<Long, Float>(n * k * 2)
        for (i in 0 until n) {
            val d = neighbours.distances[i]
            val rho = d.firstOrNull { it > 0f } ?: 0f
            val sigma = sigmaFor(d, rho, target)
            for (p in 0 until k) {
                val w = exp(-(max(0f, d[p] - rho) / sigma).toDouble()).toFloat()
                directed[key(i, neighbours.indices[i][p], n)] = w
            }
        }
        val heads = ArrayList<Int>(n * k * 2)
        val tails = ArrayList<Int>(n * k * 2)
        val weights = ArrayList<Float>(n * k * 2)
        for (i in 0 until n) {
            for (p in 0 until k) {
                val j = neighbours.indices[i][p]
                val a = directed.getValue(key(i, j, n))
                val b = directed[key(j, i, n)]
                val w = if (b == null) a else a + b - a * b
                heads += i; tails += j; weights += w
                // The other way round, unless j's own links already name i (it is added then).
                if (b == null) {
                    heads += j; tails += i; weights += w
                }
            }
        }
        val strongest = weights.maxOrNull() ?: 0f
        val floor = strongest / EPOCHS
        val kept = weights.indices.filter { weights[it] >= floor && weights[it] > 0f }
        return Graph(
            IntArray(kept.size) { heads[kept[it]] },
            IntArray(kept.size) { tails[kept[it]] },
            FloatArray(kept.size) { weights[kept[it]] }
        )
    }

    /**
     * The map: x and y of note i at [2i] and [2i + 1]. [previous] holds the last map's place of the
     * notes that had one: when they are at least half the notes the layout starts from it (a new note
     * at the average place of its neighbours that had one), so an index that changed a little leaves
     * the map much as it was; otherwise it starts from the vectors' two main directions.
     */
    fun layout(
        vectors: List<FloatArray>,
        neighbours: Neighbours,
        graph: Graph,
        seed: Long,
        previous: Array<FloatArray?>? = null
    ): FloatArray {
        val n = vectors.size
        if (n == 0) return FloatArray(0)
        if (n == 1) return FloatArray(2)
        val rng = Random(seed)
        val known = previous?.count { it != null } ?: 0
        val warm = previous != null && known * 2 >= n
        val y = if (warm) warmStart(previous!!, neighbours, rng) else principalPlane(vectors, rng)
        optimise(y, graph, n, rng, if (warm) WARM_RATE else FRESH_RATE)
        // A map's turn and place mean nothing, only its distances do, so the optimisation lets them
        // wander. A fresh map stands upright, its longest side up and down, as the panes it shows in
        // are taller than wide; a map drawn again is set back onto the last one, so it stays recognisable.
        if (warm) alignTo(y, previous!!) else standUpright(y)
        return y
    }

    /**
     * Turns and moves [y] as a whole to lie best over the [previous] places of the notes both share
     * (least squares, never a mirror image): the noise of the optimisation no longer turns the map.
     */
    internal fun alignTo(y: FloatArray, previous: Array<FloatArray?>) {
        val n = y.size / 2
        var known = 0
        var cx = 0.0
        var cy = 0.0
        var px = 0.0
        var py = 0.0
        for (i in 0 until n) {
            val p = previous.getOrNull(i) ?: continue
            known++
            cx += y[2 * i]; cy += y[2 * i + 1]
            px += p[0]; py += p[1]
        }
        if (known < 2) return
        cx /= known; cy /= known; px /= known; py /= known
        var straight = 0.0
        var across = 0.0
        for (i in 0 until n) {
            val p = previous.getOrNull(i) ?: continue
            val ax = y[2 * i] - cx
            val ay = y[2 * i + 1] - cy
            val bx = p[0] - px
            val by = p[1] - py
            straight += ax * bx + ay * by
            across += ax * by - ay * bx
        }
        val turn = atan2(across, straight)
        val c = cos(turn)
        val s = sin(turn)
        for (i in 0 until n) {
            val ax = y[2 * i] - cx
            val ay = y[2 * i + 1] - cy
            y[2 * i] = (px + ax * c - ay * s).toFloat()
            y[2 * i + 1] = (py + ax * s + ay * c).toFloat()
        }
    }

    /** Turns [y] about its middle so its longest axis (the points' main direction) runs up and down. */
    internal fun standUpright(y: FloatArray) {
        val n = y.size / 2
        if (n < 2) return
        var cx = 0.0
        var cy = 0.0
        for (i in 0 until n) {
            cx += y[2 * i]
            cy += y[2 * i + 1]
        }
        cx /= n
        cy /= n
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (i in 0 until n) {
            val dx = y[2 * i] - cx
            val dy = y[2 * i + 1] - cy
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        val axis = 0.5 * atan2(2 * sxy, sxx - syy)
        val turn = PI / 2 - axis
        val c = cos(turn)
        val s = sin(turn)
        for (i in 0 until n) {
            val dx = y[2 * i] - cx
            val dy = y[2 * i + 1] - cy
            y[2 * i] = (cx + dx * c - dy * s).toFloat()
            y[2 * i + 1] = (cy + dx * s + dy * c).toFloat()
        }
    }

    private fun optimise(y: FloatArray, graph: Graph, n: Int, rng: Random, rate: Float) {
        if (graph.size == 0) return
        val strongest = graph.weights.maxOrNull() ?: return
        val every = FloatArray(graph.size) { strongest / graph.weights[it] }
        val sampling = Sampling(every, FloatArray(graph.size) { every[it] / NEGATIVE_SAMPLES })
        // One call per epoch, as umap-learn does: a debuggable app runs a long loop uncompiled while
        // it stays inside one call, and the map then took minutes to draw on the emulator.
        for (epoch in 0 until EPOCHS) {
            val alpha = rate * (1f - epoch.toFloat() / EPOCHS)
            oneEpoch(y, graph, sampling, n, rng, alpha, epoch)
            softWall(y, alpha)
        }
    }

    /**
     * Holds back a group that drifts far out. UMAP lets a tight group with few links to the rest float
     * away, pushed by every other note and held by nothing (one group of game guides sat at twice the
     * map's reach on the sandbox, the rest squeezed into a third of the pane). Past [WALL_REACH] times
     * the median distance from the middle, a point is pulled back in proportion to how far past it is,
     * [alpha] times the excess; a point within it never moves, and a far group settles where the pull
     * meets the push. A map spread like a disc has nothing past it; a fresh start shaped like a
     * Gaussian cloud has about a sixteenth there, set on the wall at the first epoch. Part of the
     * forces, so it is smooth and a map drawn again starts where it settles.
     */
    internal fun softWall(y: FloatArray, alpha: Float) {
        val n = y.size / 2
        if (n < 3) return
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) {
            cx += y[2 * i]
            cy += y[2 * i + 1]
        }
        cx /= n
        cy /= n
        val distances = FloatArray(n) { hypot(y[2 * it] - cx, y[2 * it + 1] - cy) }
        val wall = WALL_REACH * medianOf(distances.copyOf())
        if (wall <= 0f) return
        for (i in 0 until n) {
            val r = distances[i]
            if (r <= wall) continue
            val pull = alpha * WALL_PULL * (r - wall) / r
            y[2 * i] -= pull * (y[2 * i] - cx)
            y[2 * i + 1] -= pull * (y[2 * i + 1] - cy)
        }
    }

    private fun medianOf(values: FloatArray): Float {
        values.sort()
        return values[values.size / 2]
    }

    /** When each edge is next pulled together, and when its next notes are pushed away. */
    private class Sampling(val every: FloatArray, val everyNegative: FloatArray) {
        val next: FloatArray = every.copyOf()
        val nextNegative: FloatArray = everyNegative.copyOf()
    }

    private fun oneEpoch(y: FloatArray, graph: Graph, sampling: Sampling, n: Int, rng: Random, alpha: Float, epoch: Int) {
        val every = sampling.every
        val next = sampling.next
        val everyNegative = sampling.everyNegative
        val nextNegative = sampling.nextNegative
        for (e in 0 until graph.size) {
            if (next[e] > epoch) continue
            val j = graph.heads[e]
            val k = graph.tails[e]
            val dx = y[2 * j] - y[2 * k]
            val dy = y[2 * j + 1] - y[2 * k + 1]
            val dist2 = dx * dx + dy * dy
            if (dist2 > 0f) {
                val coeff = -2f * A * B * dist2.pow(B - 1f) / (A * dist2.pow(B) + 1f)
                val gx = clip(coeff * dx) * alpha
                val gy = clip(coeff * dy) * alpha
                y[2 * j] += gx; y[2 * j + 1] += gy
                y[2 * k] -= gx; y[2 * k + 1] -= gy
            }
            next[e] += every[e]
            val negatives = ((epoch - nextNegative[e]) / everyNegative[e]).toInt()
            for (s in 0 until negatives) {
                val o = rng.nextInt(n)
                if (o == j) continue
                val ox = y[2 * j] - y[2 * o]
                val oy = y[2 * j + 1] - y[2 * o + 1]
                val od2 = ox * ox + oy * oy
                if (od2 > 0f) {
                    val coeff = 2f * B / ((0.001f + od2) * (A * od2.pow(B) + 1f))
                    y[2 * j] += clip(coeff * ox) * alpha
                    y[2 * j + 1] += clip(coeff * oy) * alpha
                } else {
                    // Two notes on one spot: pushed apart at full stride, as UMAP does.
                    y[2 * j] += CLIP * alpha
                    y[2 * j + 1] += CLIP * alpha
                }
            }
            nextNegative[e] += negatives * everyNegative[e]
        }
    }

    /** UMAP's smooth_knn_dist: the σ that makes Σ exp(−max(0, d − ρ)/σ) equal [target]. */
    private fun sigmaFor(distances: FloatArray, rho: Float, target: Double): Float {
        var lo = 0.0
        var hi = Double.POSITIVE_INFINITY
        var mid = 1.0
        for (step in 0 until SIGMA_STEPS) {
            var sum = 0.0
            for (d in distances) sum += exp(-max(0.0, (d - rho).toDouble()) / mid)
            if (kotlin.math.abs(sum - target) < SIGMA_TOLERANCE) break
            if (sum > target) {
                hi = mid
                mid = (lo + hi) / 2
            } else {
                lo = mid
                mid = if (hi == Double.POSITIVE_INFINITY) mid * 2 else (lo + hi) / 2
            }
        }
        val mean = if (distances.isEmpty()) 0f else distances.average().toFloat()
        return max(mid.toFloat(), MIN_SIGMA_SCALE * mean).takeIf { it > 0f } ?: 1f
    }

    /** The vectors' two main directions (power iteration on the centred vectors), scaled to [SPREAD]. */
    internal fun principalPlane(vectors: List<FloatArray>, rng: Random): FloatArray {
        val n = vectors.size
        val dims = vectors[0].size
        val mean = FloatArray(dims)
        for (v in vectors) for (t in 0 until dims) mean[t] += v[t]
        for (t in 0 until dims) mean[t] /= n
        val axes = Array(2) { FloatArray(dims) }
        for (c in 0 until 2) {
            val axis = FloatArray(dims) { rng.nextGaussian().toFloat() }
            repeat(POWER_STEPS) {
                if (c == 1) removeAlong(axis, axes[0])
                normalise(axis)
                val step = FloatArray(dims)
                for (v in vectors) addAlong(step, v, mean, along(v, mean, axis))
                if (step.any { it != 0f }) step.copyInto(axis)
            }
            if (c == 1) removeAlong(axis, axes[0])
            normalise(axis)
            axis.copyInto(axes[c])
        }
        val y = FloatArray(2 * n)
        for (i in 0 until n) for (c in 0 until 2) y[2 * i + c] = along(vectors[i], mean, axes[c])
        val reach = y.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
        val scale = if (reach > 0f) SPREAD / reach else 1f
        // A little noise keeps two identical notes from starting on one spot.
        for (t in y.indices) y[t] = y[t] * scale + (rng.nextFloat() - 0.5f) * 1e-3f * SPREAD
        return y
    }

    /** How far [v] lies along [axis] from [mean]. */
    private fun along(v: FloatArray, mean: FloatArray, axis: FloatArray): Float {
        var s = 0f
        for (t in axis.indices) s += (v[t] - mean[t]) * axis[t]
        return s
    }

    private fun addAlong(step: FloatArray, v: FloatArray, mean: FloatArray, along: Float) {
        for (t in step.indices) step[t] += along * (v[t] - mean[t])
    }

    private fun warmStart(previous: Array<FloatArray?>, neighbours: Neighbours, rng: Random): FloatArray {
        val n = previous.size
        val y = FloatArray(2 * n)
        var cx = 0f
        var cy = 0f
        var known = 0
        for (p in previous) if (p != null) {
            cx += p[0]; cy += p[1]; known++
        }
        cx /= known; cy /= known
        for (i in 0 until n) {
            val own = previous[i]
            if (own != null) {
                y[2 * i] = own[0]; y[2 * i + 1] = own[1]
                continue
            }
            var sx = 0f
            var sy = 0f
            var m = 0
            for (j in neighbours.indices[i]) {
                val p = previous[j] ?: continue
                sx += p[0]; sy += p[1]; m++
            }
            val jitter = 0.05f * SPREAD
            y[2 * i] = (if (m > 0) sx / m else cx) + (rng.nextFloat() - 0.5f) * jitter
            y[2 * i + 1] = (if (m > 0) sy / m else cy) + (rng.nextFloat() - 0.5f) * jitter
        }
        return y
    }

    internal fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (t in a.indices) s += a[t] * b[t]
        return s
    }

    private fun normalise(v: FloatArray) {
        val norm = sqrt(dot(v, v))
        if (norm > 1e-12f) for (t in v.indices) v[t] /= norm
    }

    private fun removeAlong(v: FloatArray, axis: FloatArray) {
        val along = dot(v, axis)
        for (t in v.indices) v[t] -= along * axis[t]
    }

    private fun clip(value: Float): Float = value.coerceIn(-CLIP, CLIP)

    private fun key(i: Int, j: Int, n: Int): Long = i.toLong() * n + j
}
