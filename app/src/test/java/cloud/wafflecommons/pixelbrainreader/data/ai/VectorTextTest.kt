package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.local.RoomTypeConverters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.util.Random
import kotlin.math.nextUp

/** The search index reads stored vectors straight from their text (12.19, the Fold's out-of-memory). */
class VectorTextTest {

    private val converter = RoomTypeConverters()

    @Test
    fun `a vector reads back exactly as the converter writes and reads it`() {
        val vector = List(384) { i -> ((i * 37) % 101 - 50) / 97f } + listOf(1.0E-5f, -0.0f, 0.99999994f, -1.0f)
        val text = converter.fromFloatList(vector)

        val parsed = VectorText.parse(text)!!

        assertArrayEquals(vector.toFloatArray(), parsed, 0f)
        assertEquals(converter.toFloatList(text), parsed.toList())
    }

    @Test
    fun `every float reads back as toFloatOrNull reads it, bit for bit`() {
        val rng = Random(15)
        val floats = buildList {
            repeat(1_000_000) { add(Float.fromBits(rng.nextInt())) }
            repeat(1_000_000) { add((rng.nextGaussian() / 20).toFloat()) }
            addAll(
                listOf(
                    0f, -0f, 1f, -1f, Float.MIN_VALUE, -Float.MIN_VALUE, java.lang.Float.MIN_NORMAL, Float.MAX_VALUE,
                    Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0.99999994f, 1.0E-5f, 1.0E7f, 9999999f
                )
            )
        }
        for (f in floats) assertSame(f.toString())
    }

    @Test
    fun `any decimal text reads as toFloatOrNull reads it, ties and odd shapes included`() {
        val rng = Random(16)
        repeat(1_000_000) {
            val digits = buildString { repeat(1 + rng.nextInt(17)) { append('0' + rng.nextInt(10)) } }
            val point = rng.nextInt(digits.length + 1)
            val body = digits.substring(0, point) + (if (rng.nextBoolean()) "." else "") + digits.substring(point)
            val exponent = if (rng.nextInt(3) == 0) "" else "E" + (rng.nextInt(91) - 45)
            assertSame((if (rng.nextBoolean()) "-" else "") + body + exponent)
        }
        // Exactly halfway between two floats, and a hair either side of it.
        repeat(20_000) {
            val f = (rng.nextGaussian() / 10).toFloat()
            val half = BigDecimal(f.toDouble()).add(BigDecimal(f.nextUp().toDouble())).divide(BigDecimal(2))
            assertSame(half.toPlainString())
            assertSame(half.toString())
            assertSame(half.round(java.math.MathContext(15)).toString())
            assertSame(half.round(java.math.MathContext(9)).toString())
        }
        listOf(
            "", "-", ".", "-.", "1.", ".5", "-.5", "+1", "1e5", "1E", "1E-", "1E+5", "1.0f", "1.0d", "0x1p3", " 1.0", "1.0 ",
            "NaN", "-NaN", "Infinity", "-Infinity", "1..0", "1.0.0", "--1", "1-", "00012.500", "0.0000000000000000000000001",
            "1E-46", "1E-45", "1.4E-45", "3.4028235E38", "3.4028236E38", "1E39", "1E2147483648", "9007199254740993", "1234567890123456789"
        ).forEach(::assertSame)
    }

    private fun assertSame(text: String) {
        val expected = text.toFloatOrNull()
        val actual = VectorText.valueOf(text, 0, text.length)
        assertEquals(text, expected?.toRawBits(), actual?.toRawBits())
    }

    @Test
    fun `no text, or a value that isn't a number, gives no vector`() {
        assertNull(VectorText.parse(null))
        assertNull(VectorText.parse(""))
        assertNull(VectorText.parse("0.1,abc,0.3"))
        assertNull(VectorText.parse("0.1,,0.3"))
        assertEquals(1, VectorText.parse("0.5")!!.size)
    }
}
