package cloud.wafflecommons.pixelbrainreader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.wafflecommons.pixelbrainreader.data.capture.ImageShrinker
import cloud.wafflecommons.pixelbrainreader.data.capture.ShrunkImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/**
 * A dropped image's re-encode on a device (13.6, L4): ImageDecoder and Bitmap.compress are the
 * phone's, so the JVM tests can't run them. An opaque image becomes a JPEG at most 1,600 px on its
 * longest side, one with transparency stays a PNG, and what can't or needn't shrink keeps its
 * bytes. Made-up pictures in the test's cache folder; no vault, no app state. Emulator only.
 */
@RunWith(AndroidJUnit4::class)
class ImageShrinkerDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val shrinker = ImageShrinker()
    private val made = mutableListOf<File>()

    @After
    fun cleanUp() {
        made.forEach { it.delete() }
    }

    private fun file(name: String): File = File(context.cacheDir, "shrink-test-$name").also { made += it }

    /** A PNG of seeded noise: it compresses badly, as a photo or a busy screenshot does. */
    private fun noisePng(name: String, width: Int, height: Int, transparent: Boolean): File {
        val random = Random(SEED)
        val pixels = IntArray(width * height) {
            val alpha = if (transparent) random.nextInt(256) else 0xFF
            (alpha shl 24) or (random.nextInt() and 0xFFFFFF)
        }
        return png(name, width, height, pixels)
    }

    private fun png(name: String, width: Int, height: Int, pixels: IntArray): File {
        val bitmap = createBitmap(width, height)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val target = file(name)
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return target
    }

    private fun bytesFile(name: String, prefix: ByteArray, size: Int): File {
        val random = Random(SEED)
        val bytes = ByteArray(size).also(random::nextBytes)
        prefix.copyInto(bytes)
        return file(name).apply { writeBytes(bytes) }
    }

    @Test
    fun anOpaqueImageBecomesASmallerJpegAt1600Px() {
        val source = noisePng("opaque.png", 2_000, 1_500, transparent = false)

        val shrunk = requireShrunk(shrinker.shrink(source, "image/png"))

        assertEquals("image/jpeg", shrunk.mime)
        assertTrue("${shrunk.bytes.size} vs ${source.length()}", shrunk.bytes.size < source.length())
        val decoded = BitmapFactory.decodeByteArray(shrunk.bytes, 0, shrunk.bytes.size)
        assertEquals(1_600, decoded.width)
        assertEquals(1_200, decoded.height)
    }

    @Test
    fun anImageWithTransparencyStaysAPngAndKeepsIt() {
        val source = noisePng("clear.png", 2_000, 1_000, transparent = true)

        val shrunk = requireShrunk(shrinker.shrink(source, "image/png"))

        assertEquals("image/png", shrunk.mime)
        val decoded = BitmapFactory.decodeByteArray(shrunk.bytes, 0, shrunk.bytes.size)
        assertEquals(1_600, decoded.width)
        assertEquals(800, decoded.height)
        assertTrue(decoded.hasAlpha())
        val row = IntArray(decoded.width)
        decoded.getPixels(row, 0, decoded.width, 0, decoded.height / 2, decoded.width, 1)
        assertTrue(row.any { (it ushr 24) != 0xFF })
    }

    @Test
    fun aSmallImageKeepsItsBytes() {
        val source = png("flat.png", 300, 200, IntArray(300 * 200) { 0xFF3366AA.toInt() })

        assertNull(shrinker.shrink(source, "image/png"))
    }

    @Test
    fun aGifKeepsItsBytesWhateverItsType() {
        val source = bytesFile("moving.gif", "GIF89a".toByteArray(Charsets.US_ASCII), 300 * 1024)

        assertNull(shrinker.shrink(source, "image/gif"))
        assertNull(shrinker.shrink(source, "image/png"))
    }

    @Test
    fun whatThePhoneCannotDecodeKeepsItsBytes() {
        val source = bytesFile("broken.jpg", byteArrayOf(0x42, 0x42), 300 * 1024)

        assertNull(shrinker.shrink(source, "image/jpeg"))
    }

    private fun requireShrunk(value: ShrunkImage?): ShrunkImage {
        assertNotNull("expected a re-encode", value)
        return value!!
    }

    private companion object {
        const val SEED = 20_261_202L
    }
}
