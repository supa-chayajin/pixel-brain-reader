package cloud.wafflecommons.pixelbrainreader.data.guard

import android.graphics.ImageDecoder
import java.io.File
import java.io.IOException

/**
 * Reads the QR code in the photo a second device took of its phone's code (15.0's SD4): the photo is
 * decoded at two sizes in turn, as a software bitmap, and its pixels handed to [GuardListQr]. The
 * photo lives in the app's cache ([file]), never the gallery or the vault, and is deleted once read
 * ([discard]). Blocking: call from Dispatchers.IO.
 */
object GuardCodePhoto {

    /** The cache folder the FileProvider serves (res/xml/guard_scan_paths.xml). */
    private const val FOLDER = "guard_scan"
    private const val NAME = "code.jpg"

    /** The one photo, in the app's cache under [cacheDir]. */
    fun file(cacheDir: File): File = File(File(cacheDir, FOLDER), NAME)

    /** A fresh place for the camera app's photo: the folder made, any older photo gone. */
    fun prepare(cacheDir: File): File = file(cacheDir).also { photo ->
        photo.parentFile?.mkdirs()
        photo.delete()
    }

    /** Deletes the photo, if any: once read. */
    fun discard(cacheDir: File) {
        file(cacheDir).delete()
    }

    /**
     * Deletes a photo left by a read that never ended, never one just taken (15.1): with the camera in
     * front Android may close the app, which then starts again on the guard's page to read that photo.
     */
    fun discardLeftBehind(cacheDir: File, nowMillis: Long = System.currentTimeMillis()) {
        val photo = file(cacheDir)
        if (nowMillis - photo.lastModified() > LEFT_BEHIND_MS) photo.delete()
    }

    /** Longer than taking the photo and coming back takes. */
    private const val LEFT_BEHIND_MS = 10 * 60_000L

    /** The longest side tried, largest first: a code filling a third of a 12 MP photo still has ~4 px a module at 2,048. */
    private val SIDES = intArrayOf(2_048, 1_280)

    /** The code's text, null when the photo holds none or can't be decoded. */
    fun read(photo: File): String? {
        for (side in SIDES) {
            val bitmap = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > side) {
                        val scale = side.toFloat() / longest
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (_: IOException) {
                return null
            }
            try {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                GuardListQr.read(pixels, bitmap.width, bitmap.height)?.let { return it }
            } finally {
                bitmap.recycle()
            }
        }
        return null
    }
}
