package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapLayoutTest.Companion.threeGroups
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class MapClustersTest {

    @Test
    fun `about one group per three notes squared, from 2 to 12`() {
        assertEquals(1, MapClusters.countFor(0))
        assertEquals(1, MapClusters.countFor(5))
        assertEquals(2, MapClusters.countFor(6))
        assertEquals(3, MapClusters.countFor(30))
        assertEquals(10, MapClusters.countFor(300))
        assertEquals(12, MapClusters.countFor(432))
        assertEquals(12, MapClusters.countFor(10_000))
    }

    @Test
    fun `notes close in meaning share a group`() {
        val (vectors, truth) = threeGroups(perGroup = 12, seed = 8)

        val groups = MapClusters.assign(vectors, 3, seed = 1)

        for (g in 0 until 3) {
            val found = truth.indices.filter { truth[it] == g }.map { groups[it] }.toSet()
            assertEquals("group $g split into $found", 1, found.size)
        }
        assertEquals(3, groups.toSet().size)
    }

    @Test
    fun `the same notes fall in the same groups`() {
        val (vectors, _) = threeGroups(perGroup = 9, seed = 6)

        assertArrayEquals(MapClusters.assign(vectors, 4, seed = 2), MapClusters.assign(vectors, 4, seed = 2))
    }

    @Test
    fun `groups are numbered by size, the largest first`() {
        val rng = Random(4)
        val sizes = listOf(5, 20, 10)
        val vectors = sizes.flatMapIndexed { g, size ->
            List(size) {
                val v = FloatArray(8) { rng.nextGaussian().toFloat() * 0.1f }
                v[g] += 1f
                MapClusters.normalised(v)!!
            }
        }

        val groups = MapClusters.assign(vectors, 3, seed = 3)

        val counts = groups.toList().groupingBy { it }.eachCount()
        assertEquals(mapOf(0 to 20, 1 to 10, 2 to 5), counts)
    }

    @Test
    fun `no group is left empty, even with copies of one note`() {
        val vectors = List(5) { MapLayoutTest.angle(0.0) } + listOf(MapLayoutTest.angle(90.0), MapLayoutTest.angle(180.0))

        val groups = MapClusters.assign(vectors, 3, seed = 5)

        assertEquals(setOf(0, 1, 2), groups.toSet())
    }

    @Test
    fun `one group when asked for one or when there is a single note`() {
        val (vectors, _) = threeGroups(perGroup = 3, seed = 1)
        assertTrue(MapClusters.assign(vectors, 1, seed = 1).all { it == 0 })
        assertArrayEquals(intArrayOf(0), MapClusters.assign(vectors.take(1), 4, seed = 1))
        assertEquals(0, MapClusters.assign(emptyList(), 3, seed = 1).size)
    }
}
