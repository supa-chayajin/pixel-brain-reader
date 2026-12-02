package cloud.wafflecommons.pixelbrainreader.data.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Which dropped images shrink (13.6, L4): opaque and transparent stills over 200 KB of a type the
 * phone re-encodes; never an animation, a small file or an unknown type. Headers built by hand.
 */
class ImageShrinkTest {

    private val big = 300L * 1024

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(64)
    private val gif = "GIF89a".toByteArray(Charsets.US_ASCII) + ByteArray(64)

    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** A PNG header: the signature, then each chunk (type, data length) with zeroed data and CRC. */
    private fun png(vararg chunks: Pair<String, Int>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(pngSignature)
        chunks.forEach { (type, length) ->
            out.write(byteArrayOf((length ushr 24).toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte()))
            out.write(type.toByteArray(Charsets.US_ASCII))
            out.write(ByteArray(length))
            out.write(ByteArray(4))
        }
        return out.toByteArray()
    }

    /** A WebP header with a VP8X chunk whose flags byte is [flags]. */
    private fun webp(flags: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(4))
        out.write("WEBPVP8X".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(10, 0, 0, 0))
        out.write(byteArrayOf(flags.toByte(), 0, 0, 0))
        out.write(ByteArray(6))
        out.write(ByteArray(32))
        return out.toByteArray()
    }

    private val stillPng = png("IHDR" to 13, "IDAT" to 100)
    private val animatedPng = png("IHDR" to 13, "acTL" to 8, "IDAT" to 100)

    @Test
    fun `a large photo shrinks, a small one lands as it came`() {
        assertTrue(ImageShrink.mayShrink("image/jpeg", big, jpeg))
        assertFalse(ImageShrink.mayShrink("image/jpeg", ImageShrink.SMALL_BYTES, jpeg))
        assertTrue(ImageShrink.mayShrink("image/jpeg", ImageShrink.SMALL_BYTES + 1, jpeg))
        assertEquals(204_800L, ImageShrink.SMALL_BYTES)
    }

    @Test
    fun `a GIF keeps its bytes, by its type or by its header`() {
        assertFalse(ImageShrink.mayShrink("image/gif", big, gif))
        assertFalse(ImageShrink.mayShrink("image/png", big, gif))
        assertTrue(ImageShrink.isGif(gif))
        assertFalse(ImageShrink.isGif(jpeg))
    }

    @Test
    fun `types the phone doesn't re-encode keep their bytes`() {
        assertFalse(ImageShrink.mayShrink("image/svg+xml", big, ByteArray(64)))
        assertFalse(ImageShrink.mayShrink("image/tiff", big, ByteArray(64)))
        assertFalse(ImageShrink.mayShrink("application/octet-stream", big, jpeg))
        // The type's case doesn't matter.
        assertTrue(ImageShrink.mayShrink("IMAGE/PNG", big, stillPng))
    }

    @Test
    fun `an animated WebP keeps its bytes, a still one shrinks`() {
        assertFalse(ImageShrink.mayShrink("image/webp", big, webp(flags = 0x02)))
        assertTrue(ImageShrink.isAnimatedWebp(webp(flags = 0x12)))
        // Transparency alone (0x10) is a still.
        assertTrue(ImageShrink.mayShrink("image/webp", big, webp(flags = 0x10)))
        assertFalse(ImageShrink.isAnimatedWebp(jpeg))
    }

    @Test
    fun `an animated PNG keeps its bytes, a still one shrinks`() {
        assertFalse(ImageShrink.mayShrink("image/png", big, animatedPng))
        assertTrue(ImageShrink.mayShrink("image/png", big, stillPng))
        // A chunk before the frames is stepped over.
        assertFalse(ImageShrink.isAnimatedPng(png("IHDR" to 13, "iCCP" to 3_000, "IDAT" to 100)))
        assertTrue(ImageShrink.isAnimatedPng(png("IHDR" to 13, "iCCP" to 3_000, "acTL" to 8, "IDAT" to 100)))
        // Not a PNG at all.
        assertFalse(ImageShrink.isAnimatedPng(jpeg))
    }

    @Test
    fun `a PNG whose header ends before its first frame can't be told, so it keeps its bytes`() {
        assertFalse(ImageShrink.mayShrink("image/png", big, pngSignature))
        // A chunk longer than the header, even one claiming 4 GB, never overflows.
        assertTrue(ImageShrink.isAnimatedPng(png("IHDR" to 13) + byteArrayOf(-1, -1, -1, -1) + "tEXt".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun `a pixel that isn't fully opaque is transparency`() {
        assertFalse(ImageShrink.hasTransparency(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF336699.toInt())))
        assertTrue(ImageShrink.hasTransparency(intArrayOf(0xFF000000.toInt(), 0x80FFFFFF.toInt())))
        assertTrue(ImageShrink.hasTransparency(intArrayOf(0x00000000)))
        assertFalse(ImageShrink.hasTransparency(IntArray(0)))
    }

    @Test
    fun `an opaque image becomes a JPEG at the photo notes' quality, a transparent one stays a PNG`() {
        assertEquals(ShrinkFormat.JPEG, ImageShrink.formatFor(transparent = false))
        assertEquals("image/jpeg", ShrinkFormat.JPEG.mime)
        assertEquals(PhotoCapture.JPEG_QUALITY, ShrinkFormat.JPEG.quality)
        assertEquals(ShrinkFormat.PNG, ImageShrink.formatFor(transparent = true))
        assertEquals("image/png", ShrinkFormat.PNG.mime)
    }

    @Test
    fun `a re-encode is kept only when at least a tenth smaller`() {
        assertTrue(ImageShrink.keepsEncoded(1000, 900))
        assertFalse(ImageShrink.keepsEncoded(1000, 901))
        assertFalse(ImageShrink.keepsEncoded(1000, 1200))
        assertFalse(ImageShrink.keepsEncoded(1000, 0))
    }
}
