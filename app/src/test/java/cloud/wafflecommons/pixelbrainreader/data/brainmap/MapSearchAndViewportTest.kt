package cloud.wafflecommons.pixelbrainreader.data.brainmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapSearchAndViewportTest {

    private fun folded(vararg titles: String) = titles.map { ClusterNames.fold(it) }

    @Test
    fun `a search ignores accents and case`() {
        assertEquals(listOf(0), MapSearch.find("REUNION", folded("Réunion d'équipe", "Budget")))
    }

    @Test
    fun `every word typed must be in the title`() {
        assertEquals(listOf(0), MapSearch.find("plan seed", folded("Seed plan", "Seed order", "Plan B")))
    }

    @Test
    fun `a title starting with the query comes first, then one with a word starting with it`() {
        val titles = folded("Old garden", "Gardening", "Garden", "My garden plan", "Seed garden")

        assertEquals(listOf(2, 1, 0, 4, 3), MapSearch.find("garden", titles))
        assertEquals(listOf(0), MapSearch.find("arden", folded("Garden")))
    }

    @Test
    fun `nothing typed finds nothing`() {
        assertTrue(MapSearch.find("  ", folded("Garden")).isEmpty())
    }

    private val square = floatArrayOf(0f, 0f, 10f, 0f, 0f, 10f, 10f, 10f)

    @Test
    fun `framing fits the notes inside the padding, centred`() {
        val t = MapViewport.fit(square, listOf(0, 1, 2, 3), width = 120f, height = 120f, padding = 10f)

        assertEquals(10f, t.scale, 1e-4f)
        assertEquals(10f, t.x(0f), 1e-4f)
        assertEquals(110f, t.y(10f), 1e-4f)
    }

    @Test
    fun `framing a wide screen centres the map across`() {
        val t = MapViewport.fit(square, listOf(0, 1, 2, 3), width = 220f, height = 120f, padding = 10f)

        assertEquals(10f, t.scale, 1e-4f)
        assertEquals(60f, t.x(0f), 1e-4f)
        assertEquals(160f, t.x(10f), 1e-4f)
    }

    @Test
    fun `one note alone is centred at the largest zoom`() {
        val t = MapViewport.fit(square, listOf(3), width = 100f, height = 100f, padding = 10f, maxScale = 4f)

        assertEquals(4f, t.scale, 1e-4f)
        assertEquals(50f, t.x(10f), 1e-4f)
        assertEquals(50f, t.y(10f), 1e-4f)
    }

    @Test
    fun `a held note that shows stays where it is, one under the card comes up to the middle above it`() {
        val t = MapTransform(10f, 10f, 10f)

        // Note 3 at (110, 110): inside a 200 × 200 screen with 20 to spare.
        assertEquals(t, MapViewport.revealed(square, 3, t, width = 200f, height = 200f, margin = 20f))

        // The card leaves the top 100: the note comes to y 50, x and the zoom unchanged.
        val up = MapViewport.revealed(square, 3, t, width = 200f, height = 100f, margin = 20f)
        assertEquals(10f, up.scale, 1e-4f)
        assertEquals(110f, up.x(10f), 1e-4f)
        assertEquals(50f, up.y(10f), 1e-4f)

        // Off the left edge: brought to the middle across.
        val across = MapViewport.revealed(square, 0, MapTransform(10f, -30f, 60f), width = 200f, height = 200f, margin = 20f)
        assertEquals(100f, across.x(0f), 1e-4f)
        assertEquals(60f, across.y(0f), 1e-4f)
    }

    @Test
    fun `a resized screen keeps the map point at its middle there, the zoom following the width`() {
        val t = MapTransform(3f, 20f, -40f)
        val mapX = (100f - t.offsetX) / t.scale
        val mapY = (150f - t.offsetY) / t.scale

        val r = t.resized(fromWidth = 200f, fromHeight = 300f, toWidth = 500f, toHeight = 240f)

        assertEquals(7.5f, r.scale, 1e-4f)
        assertEquals(250f, r.x(mapX), 1e-3f)
        assertEquals(120f, r.y(mapY), 1e-3f)
    }

    @Test
    fun `the keyboard moves the middle and never the zoom`() {
        val t = MapTransform(2f, 15f, 30f)
        val mapX = (400f - t.offsetX) / t.scale
        val mapY = (600f - t.offsetY) / t.scale

        val r = t.resized(fromWidth = 800f, fromHeight = 1200f, toWidth = 800f, toHeight = 700f)

        assertEquals(2f, r.scale, 0f)
        assertEquals(400f, r.x(mapX), 1e-3f)
        assertEquals(350f, r.y(mapY), 1e-3f)
    }

    @Test
    fun `a screen turned and turned back shows the map as it was`() {
        val t = MapTransform(1.7f, -35f, 62f)

        val back = t.resized(1600f, 1900f, 690f, 1150f).resized(690f, 1150f, 1600f, 1900f)

        assertEquals(t.scale, back.scale, 1e-4f)
        assertEquals(t.offsetX, back.offsetX, 1e-2f)
        assertEquals(t.offsetY, back.offsetY, 1e-2f)
        assertEquals(t, t.resized(800f, 600f, 800f, 600f))
    }

    @Test
    fun `zooming keeps the point under the fingers in place`() {
        val t = MapTransform(2f, 30f, 40f)
        val mapX = (70f - t.offsetX) / t.scale
        val mapY = (90f - t.offsetY) / t.scale

        val z = t.zoomedAt(1.5f, 70f, 90f, minScale = 0.5f, maxScale = 10f)

        assertEquals(3f, z.scale, 1e-4f)
        assertEquals(70f, z.x(mapX), 1e-3f)
        assertEquals(90f, z.y(mapY), 1e-3f)
        assertEquals(10f, t.zoomedAt(100f, 0f, 0f, 0.5f, 10f).scale, 1e-4f)
    }

    @Test
    fun `a tap finds the nearest note within reach, else none`() {
        val t = MapTransform(10f, 0f, 0f)

        assertEquals(1, MapViewport.nearest(square, listOf(0, 1, 2, 3), t, 95f, 4f, radius = 10f))
        assertNull(MapViewport.nearest(square, listOf(0, 1, 2, 3), t, 50f, 50f, radius = 10f))
        assertNull(MapViewport.nearest(square, listOf(0, 2, 3), t, 95f, 4f, radius = 10f))
    }
}
