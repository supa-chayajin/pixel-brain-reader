package cloud.wafflecommons.pixelbrainreader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The forecast's WMO code, in words and as the system's picture: the same on Daily and on the watch. */
class SkyTest {

    /** Every code Open-Meteo answers with. */
    private val codes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)

    @Test
    fun `every forecast has its words and its picture`() {
        codes.forEach { code ->
            assertNotNull("no words for $code", skyWords(code))
            assertNotEquals("no picture for $code", skyEmoji(-1), skyEmoji(code))
        }
    }

    @Test
    fun `one picture for one sky`() {
        val pictures = codes.groupBy({ skyWords(it) }, { skyEmoji(it) }).mapValues { it.value.distinct() }
        assertEquals(emptyMap<String?, List<String>>(), pictures.filterValues { it.size != 1 })
        assertEquals(pictures.size, pictures.values.flatten().distinct().size)
        assertEquals("Overcast" to "☁️", skyWords(3) to skyEmoji(3))
        assertEquals("Snowy" to "🌨️", skyWords(75) to skyEmoji(75))
    }

    @Test
    fun `an unknown code says nothing of the sky`() {
        assertNull(skyWords(150))
        assertEquals("🌡️", skyEmoji(150))
    }
}
