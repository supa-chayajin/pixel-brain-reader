package cloud.wafflecommons.pixelbrainreader.data.brainmap

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MapLayoutTest {

    @Test
    fun `nearest lists the closest notes in order and never the note itself`() {
        val vectors = listOf(0.0, 10.0, 25.0, 90.0, 100.0, 180.0).map { angle(it) }

        val neighbours = MapLayout.nearest(vectors, k = 3)

        assertArrayEquals(intArrayOf(1, 2, 3), neighbours.indices[0])
        assertArrayEquals(intArrayOf(0, 2, 3), neighbours.indices[1])
        assertArrayEquals(intArrayOf(3, 2, 5), neighbours.indices[4])
        for (i in vectors.indices) assertTrue(i !in neighbours.indices[i])
        val d = neighbours.distances[0]
        assertTrue(d[0] <= d[1] && d[1] <= d[2])
    }

    @Test
    fun `a tie keeps the earlier note`() {
        val vectors = listOf(angle(0.0), angle(30.0), angle(-30.0), angle(30.0))

        val neighbours = MapLayout.nearest(vectors, k = 2)

        assertArrayEquals(intArrayOf(1, 2), neighbours.indices[0])
    }

    @Test
    fun `the neighbours worked out in parts join into the same answer`() {
        val vectors = randomUnits(40, 8, seed = 3)

        val whole = MapLayout.nearest(vectors, k = 5)
        val parts = MapLayout.join(
            listOf(
                MapLayout.nearest(vectors, 5, from = 0, until = 13),
                MapLayout.nearest(vectors, 5, from = 13, until = 27),
                MapLayout.nearest(vectors, 5, from = 27, until = 40)
            )
        )

        for (i in vectors.indices) assertArrayEquals(whole.indices[i], parts.indices[i])
    }

    @Test
    fun `the graph links both ways with the same weight, each in 0 to 1`() {
        val vectors = randomUnits(30, 6, seed = 5)
        val graph = MapLayout.graph(MapLayout.nearest(vectors, k = 5))

        val weights = HashMap<Pair<Int, Int>, Float>()
        for (e in 0 until graph.size) {
            assertTrue(graph.weights[e] > 0f && graph.weights[e] <= 1f)
            assertEquals(null, weights.put(graph.heads[e] to graph.tails[e], graph.weights[e]))
        }
        for ((link, weight) in weights) assertEquals(weight, weights[link.second to link.first])
    }

    @Test
    fun `notes close in meaning sit together on the map`() {
        val (vectors, truth) = threeGroups(perGroup = 20, seed = 11)
        val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)

        val xy = MapLayout.layout(vectors, neighbours, MapLayout.graph(neighbours), seed = 1)

        val centres = (0 until 3).map { g -> centre(xy, truth.indices.filter { truth[it] == g }) }
        val spread = vectors.indices.map { i -> distance(xy, i, centres[truth[i]]) }.average()
        val apart = listOf(0 to 1, 0 to 2, 1 to 2).minOf { (a, b) -> hypot(centres[a].first - centres[b].first, centres[a].second - centres[b].second) }
        assertTrue("groups $apart apart, notes $spread from their group's middle", apart > 2 * spread)
    }

    @Test
    fun `the same notes draw the same map`() {
        val (vectors, _) = threeGroups(perGroup = 10, seed = 2)
        val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)
        val graph = MapLayout.graph(neighbours)

        assertArrayEquals(
            MapLayout.layout(vectors, neighbours, graph, seed = 7),
            MapLayout.layout(vectors, neighbours, graph, seed = 7),
            0f
        )
    }

    @Test
    fun `a map drawn again from the last one keeps its groups where they were`() {
        for (seed in 1L..6L) {
            val (vectors, truth) = threeGroups(perGroup = 15, seed = seed)
            val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)
            val graph = MapLayout.graph(neighbours)
            val first = MapLayout.layout(vectors, neighbours, graph, seed = 1)

            val again = MapLayout.layout(vectors, neighbours, graph, seed = 9, previous = placesOf(first, vectors.size) { true })

            // Set back onto the last map, each group stays within a third of the map's reach of its place.
            val all = vectors.indices.toList()
            val middle = centre(first, all)
            val reach = all.maxOf { distance(first, it, middle) }
            for (g in 0 until 3) {
                val members = truth.indices.filter { truth[it] == g }
                val before = centre(first, members)
                val after = centre(again, members)
                assertTrue("seed $seed group $g", hypot(before.first - after.first, before.second - after.second) < reach / 3)
            }
        }
    }

    @Test
    fun `new and changed notes find their groups when the map is drawn again`() {
        for (seed in 1L..5L) {
            val (vectors, truth) = threeGroups(perGroup = 15, seed = seed)
            val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)
            val graph = MapLayout.graph(neighbours)
            val first = MapLayout.layout(vectors, neighbours, graph, seed = 1)
            // A third of the notes are new; one of group 0's last stood among group 1's notes.
            val fresh = vectors.indices.filter { it % 3 == 0 }.toSet()
            val changed = truth.indices.first { truth[it] == 0 && it !in fresh }
            val elsewhere = truth.indices.first { truth[it] == 1 }
            val previous = placesOf(first, vectors.size) { it !in fresh }
            previous[changed] = floatArrayOf(first[2 * elsewhere], first[2 * elsewhere + 1])

            val again = MapLayout.layout(vectors, neighbours, graph, seed = 9, previous = previous)

            val centres = (0 until 3).map { g -> centre(again, truth.indices.filter { truth[it] == g && it !in fresh && it != changed }) }
            for (i in fresh + changed) {
                val closest = centres.indices.minBy { distance(again, i, centres[it]) }
                assertEquals("seed $seed note $i", truth[i], closest)
            }
        }
    }

    @Test
    fun `a fresh map stands upright, keeping its distances`() {
        // A long cloud along a diagonal: after the turn it runs up and down.
        val y = FloatArray(40)
        for (i in 0 until 20) {
            y[2 * i] = i * 1f + (i % 3) * 0.1f
            y[2 * i + 1] = i * 0.8f - (i % 2) * 0.1f
        }
        val before = apart(y, 0, 19)

        MapLayout.standUpright(y)

        val xs = (0 until 20).map { y[2 * it] }
        val ys = (0 until 20).map { y[2 * it + 1] }
        assertTrue(ys.max() - ys.min() > 4 * (xs.max() - xs.min()))
        assertEquals(before, apart(y, 0, 19), 1e-3f)
    }

    @Test
    fun `a group with no link to the rest stays near the map, its shape kept`() {
        for (seed in 1L..3L) {
            val vectors = meshAndIsland(seed)
            val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)
            val graph = MapLayout.graph(neighbours)

            val y = MapLayout.layout(vectors, neighbours, graph, seed = 1)

            val mesh = (0 until 120).toList()
            val island = (120 until 140).toList()
            val middle = centre(y, mesh)
            val reach = mesh.map { distance(y, it, middle) }.sorted()[108]
            val islandMiddle = centre(y, island)
            val away = hypot((islandMiddle.first - middle.first).toDouble(), (islandMiddle.second - middle.second).toDouble())
            // Without the wall it floated 2.6 to 4.5 reaches away.
            assertTrue("seed $seed: ${away / reach}", away < 2.2 * reach)
            assertTrue("seed $seed", island.maxOf { distance(y, it, islandMiddle) } < 0.3 * reach)
        }
    }

    @Test
    fun `tiny maps draw without trouble`() {
        assertEquals(0, MapLayout.layout(emptyList(), MapLayout.nearest(emptyList(), 15), MapLayout.graph(MapLayout.nearest(emptyList(), 15)), 1).size)
        val one = listOf(angle(0.0))
        val oneNear = MapLayout.nearest(one, 15)
        assertArrayEquals(floatArrayOf(0f, 0f), MapLayout.layout(one, oneNear, MapLayout.graph(oneNear), 1), 0f)
        val two = listOf(angle(0.0), angle(40.0))
        val twoNear = MapLayout.nearest(two, 15)
        val xy = MapLayout.layout(two, twoNear, MapLayout.graph(twoNear), 1)
        assertEquals(4, xy.size)
        assertTrue(xy.all { it.isFinite() })
    }

    @Test
    fun `notes on one spot are pushed apart`() {
        // Twelve copies of one note, all starting on one spot (a map drawn again keeps the places it
        // knows exactly): nothing but the push for two notes on one spot can part them.
        val vectors = List(12) { angle(30.0) }
        val neighbours = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)
        val start = Array<FloatArray?>(vectors.size) { floatArrayOf(1f, 2f) }

        val xy = MapLayout.layout(vectors, neighbours, MapLayout.graph(neighbours), seed = 3, previous = start)

        assertTrue(xy.all { it.isFinite() })
        val pairs = vectors.indices.flatMap { i -> (i + 1 until vectors.size).map { j -> apart(xy, i, j) } }
        val reach = pairs.max()
        val closest = pairs.min()
        assertTrue("closest $closest, reach $reach", reach > 0.1f && closest > reach / 100)
    }

    @Test
    fun `the first k of a longer neighbour list are the k nearest`() {
        // Five notes twice over: ties, which keep the earlier note either way.
        val vectors = randomUnits(40, 8, seed = 4) + randomUnits(5, 8, seed = 4)

        val long = MapLayout.nearest(vectors, BrainMapBuilder.NEAR_KEPT).limitedTo(MapLayout.NEIGHBOURS)
        val short = MapLayout.nearest(vectors, MapLayout.NEIGHBOURS)

        for (i in vectors.indices) {
            assertArrayEquals(short.indices[i], long.indices[i])
            assertArrayEquals(short.distances[i], long.distances[i], 0f)
        }
    }

    @Test
    fun `the soft wall leaves a map spread like a disc untouched`() {
        // 200 points spread evenly over a disc (a sunflower): the farthest is 1.4 times the median distance out.
        val y = FloatArray(400)
        for (i in 0 until 200) {
            val r = kotlin.math.sqrt((i + 0.5) / 200)
            val a = i * 2.39996323
            y[2 * i] = (3 + r * cos(a)).toFloat()
            y[2 * i + 1] = (-2 + r * sin(a)).toFloat()
        }
        val before = y.copyOf()

        MapLayout.softWall(y, alpha = 1f)

        assertArrayEquals(before, y, 0f)
    }

    @Test
    fun `the soft wall pulls a point past it back by alpha times the excess`() {
        // A ring at the middle and one point far out.
        val y = FloatArray(2 * 21)
        for (i in 0 until 20) {
            val a = i * 2 * Math.PI / 20
            y[2 * i] = cos(a).toFloat()
            y[2 * i + 1] = sin(a).toFloat()
        }
        y[40] = 50f
        y[41] = 0f
        val before = y.copyOf()

        MapLayout.softWall(y, alpha = 0.5f)

        val cx = (0 until 21).map { before[2 * it].toDouble() }.average()
        val cy = (0 until 21).map { before[2 * it + 1].toDouble() }.average()
        val wall = 2 * (0 until 21).map { hypot(before[2 * it] - cx, before[2 * it + 1] - cy) }.sorted()[10]
        val r = hypot(before[40] - cx, before[41] - cy)
        assertEquals(r - 0.5 * (r - wall), hypot(y[40] - cx, y[41] - cy), 1e-3)
        assertEquals(0.0, (y[41] - cy) / (y[40] - cx), 1e-6)
        for (i in 0 until 40) assertEquals(before[i], y[i], 0f)
    }

    companion object {
        /** 120 notes along a continuum of three topics, and 20 on a topic of their own: no link between them. */
        fun meshAndIsland(seed: Long): List<FloatArray> {
            val rng = Random(seed)
            val vectors = ArrayList<FloatArray>()
            repeat(120) {
                val a = rng.nextFloat()
                val b = rng.nextFloat() * (1 - a)
                val v = FloatArray(32) { rng.nextGaussian().toFloat() * 0.05f }
                v[0] += a
                v[1] += b
                v[2] += 1 - a - b
                vectors += MapClusters.normalised(v)!!
            }
            repeat(20) {
                val v = FloatArray(32) { rng.nextGaussian().toFloat() * 0.05f }
                v[5] += 1f
                vectors += MapClusters.normalised(v)!!
            }
            return vectors
        }

        fun placesOf(xy: FloatArray, n: Int, kept: (Int) -> Boolean): Array<FloatArray?> =
            Array(n) { if (kept(it)) floatArrayOf(xy[2 * it], xy[2 * it + 1]) else null }

        fun apart(y: FloatArray, a: Int, b: Int): Float {
            val dx = y[2 * a] - y[2 * b]
            val dy = y[2 * a + 1] - y[2 * b + 1]
            return kotlin.math.sqrt(dx * dx + dy * dy)
        }

        fun angle(degrees: Double): FloatArray {
            val r = Math.toRadians(degrees)
            return floatArrayOf(cos(r).toFloat(), sin(r).toFloat())
        }

        fun randomUnits(n: Int, dims: Int, seed: Long): List<FloatArray> {
            val rng = Random(seed)
            return List(n) { MapClusters.normalised(FloatArray(dims) { rng.nextGaussian().toFloat() })!! }
        }

        /** Three groups around three orthogonal directions, each note a little off its group's direction. */
        fun threeGroups(perGroup: Int, seed: Long, dims: Int = 16): Pair<List<FloatArray>, IntArray> {
            val rng = Random(seed)
            val vectors = ArrayList<FloatArray>()
            val truth = ArrayList<Int>()
            for (g in 0 until 3) repeat(perGroup) {
                val v = FloatArray(dims) { rng.nextGaussian().toFloat() * 0.15f }
                v[g] += 1f
                vectors += MapClusters.normalised(v)!!
                truth += g
            }
            return vectors to truth.toIntArray()
        }

        fun centre(xy: FloatArray, members: List<Int>): Pair<Float, Float> =
            members.map { xy[2 * it] }.average().toFloat() to members.map { xy[2 * it + 1] }.average().toFloat()

        fun distance(xy: FloatArray, i: Int, to: Pair<Float, Float>): Double =
            hypot((xy[2 * i] - to.first).toDouble(), (xy[2 * i + 1] - to.second).toDouble())
    }
}
