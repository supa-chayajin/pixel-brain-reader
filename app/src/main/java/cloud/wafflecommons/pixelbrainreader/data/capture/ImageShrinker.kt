package cloud.wafflecommons.pixelbrainreader.data.capture

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A dropped image re-encoded for the vault: its bytes and their type. */
class ShrunkImage(val bytes: ByteArray, val mime: String)

/**
 * Shrinks a dropped image by [ImageShrink]'s rules (13.6, L4): decoded straight to at most
 * [PhotoCapture.MAX_SIDE] on its longest side, then a JPEG, or a PNG when a pixel is transparent.
 * Null keeps the original: not worth it, an animation, or not an image the phone decodes. A
 * re-encode drops the file's metadata. Blocking: call it off the main thread.
 */
@Singleton
class ImageShrinker @Inject constructor() {

    fun shrink(file: File, mime: String): ShrunkImage? {
        val header = file.inputStream().use { it.readNBytes(ImageShrink.HEADER_BYTES) }
        val original = file.length()
        if (!ImageShrink.mayShrink(mime, original, header)) return null
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                // A second net behind the header check: whatever its type says, an animation keeps its bytes.
                if (info.isAnimated) throw IOException("animated")
                val (width, height) = PhotoCapture.targetSize(info.size.width, info.size.height)
                decoder.setTargetSize(width, height)
                // The encoder and the transparency check read the pixels: no hardware bitmap.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (e: Exception) {
            return null
        }
        try {
            val format = ImageShrink.formatFor(transparent = usesTransparency(bitmap))
            val compress = when (format) {
                ShrinkFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ShrinkFormat.PNG -> Bitmap.CompressFormat.PNG
            }
            val bytes = ByteArrayOutputStream().use { out ->
                if (!bitmap.compress(compress, format.quality, out)) return null
                out.toByteArray()
            }
            return if (ImageShrink.keepsEncoded(original, bytes.size.toLong())) ShrunkImage(bytes, format.mime) else null
        } finally {
            bitmap.recycle()
        }
    }

    /** Row by row (one row in memory): true at the first pixel that isn't fully opaque. */
    private fun usesTransparency(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (ImageShrink.hasTransparency(row)) return true
        }
        return false
    }
}
