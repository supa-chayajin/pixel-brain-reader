package cloud.wafflecommons.pixelbrainreader

import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.wafflecommons.pixelbrainreader.data.ai.VectorText
import cloud.wafflecommons.pixelbrainreader.data.local.RoomTypeConverters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.math.MathContext
import java.util.Random
import kotlin.math.nextUp

/**
 * The stored vectors' fast read (15.0's BM) held to ANDROID's own float parser and printer, bit for
 * bit: the JVM test holds it to the JVM's. Run on the emulator:
 * `adb shell am instrument -w -e class cloud.wafflecommons.pixelbrainreader.VectorTextDeviceTest
 * cloud.wafflecommons.pixelbrainreader.test/androidx.test.runner.AndroidJUnitRunner`.
 */
@RunWith(AndroidJUnit4::class)
class VectorTextDeviceTest {

    @Test
    fun everyValueReadsAsArtsToFloatOrNull() {
        val rng = Random(17)
        val texts = buildList {
            repeat(100_000) { add(Float.fromBits(rng.nextInt()).toString()) }
            repeat(100_000) { add((rng.nextGaussian() / 20).toFloat().toString()) }
            repeat(5_000) {
                val f = (rng.nextGaussian() / 10).toFloat()
                val half = BigDecimal(f.toDouble()).add(BigDecimal(f.nextUp().toDouble())).divide(BigDecimal(2))
                add(half.toString())
                add(half.round(MathContext(9)).toString())
            }
            addAll(listOf("1.4E-45", "3.4028235E38", "3.4028236E38", "1E39", "-0.0", "0.99999994", "NaN", "1.0f", "+1", "1e5", ""))
        }
        for (text in texts) {
            assertEquals(text, text.toFloatOrNull()?.toRawBits(), VectorText.valueOf(text, 0, text.length)?.toRawBits())
        }
    }

    @Test
    fun aStoredVectorReadsBackAsTheConverterWroteIt() {
        val rng = Random(18)
        val converter = RoomTypeConverters()
        repeat(200) {
            val vector = List(384) { (rng.nextGaussian() / 20).toFloat() }
            val text = converter.fromFloatList(vector)!!
            assertArrayEquals(converter.toFloatList(text)!!.toFloatArray(), VectorText.parse(text)!!, 0f)
        }
    }
}
