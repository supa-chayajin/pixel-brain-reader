package cloud.wafflecommons.pixelbrainreader.data.wear

import java.security.MessageDigest

/**
 * A game page's key on the watch (14.1, Q50): opaque, so a page's path never travels (RFC-010 §4),
 * and the same for the same page, so the start the watch sends back names the game it showed. The
 * first 16 bytes of the path's SHA-256, in lowercase hex. Pure.
 */
object WatchGameKeys {
    fun of(page: String): String =
        MessageDigest.getInstance("SHA-256").digest(page.toByteArray(Charsets.UTF_8))
            .take(KEY_BYTES)
            .joinToString("") { byte ->
                val value = byte.toInt() and 0xff
                "${HEX[value ushr 4]}${HEX[value and 0x0f]}"
            }

    private const val KEY_BYTES = 16
    private const val HEX = "0123456789abcdef"
}
