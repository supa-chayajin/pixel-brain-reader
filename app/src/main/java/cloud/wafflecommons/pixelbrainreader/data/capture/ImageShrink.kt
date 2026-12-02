package cloud.wafflecommons.pixelbrainreader.data.capture

/** The formats a dropped image may be re-encoded to (13.6, L4); [quality] as Bitmap.compress takes it. */
enum class ShrinkFormat(val mime: String, val quality: Int) {
    JPEG("image/jpeg", PhotoCapture.JPEG_QUALITY),
    PNG("image/png", 100)
}

/**
 * A dropped image is resized and compressed before it lands in the vault (13.6, L4), by the photo
 * notes' rules ([PhotoCapture.MAX_SIDE], [PhotoCapture.JPEG_QUALITY]): an opaque still becomes a
 * JPEG, one with transparency stays a PNG; an animation (GIF, WebP, APNG, an AVIF or HEIF sequence),
 * a small file, a type the phone doesn't re-encode, or a re-encode that saves too little keeps its own
 * bytes. The pure side.
 */
object ImageShrink {

    /** How much of the file [mayShrink] looks at: an APNG's acTL or a WebP's VP8X flags sit well inside it. */
    const val HEADER_BYTES = 65_536

    /** At or below this an image lands as it came: the saving wouldn't pay for a generation loss. */
    const val SMALL_BYTES = 200L * 1024

    /** The still types the phone decodes and re-encodes; anything else keeps its bytes. */
    val STILL_TYPES: Set<String> = setOf(
        "image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif", "image/bmp"
    )

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** A still of a type the phone re-encodes, over [SMALL_BYTES], and no animation in its [header]. */
    fun mayShrink(mime: String, sizeBytes: Long, header: ByteArray): Boolean =
        mime.lowercase() in STILL_TYPES && sizeBytes > SMALL_BYTES && !isAnimated(header)

    /** A re-encode would keep only the first frame. */
    fun isAnimated(header: ByteArray): Boolean =
        isGif(header) || isAnimatedWebp(header) || isAnimatedPng(header) || isImageSequence(header)

    /**
     * An ISO-BMFF image (AVIF, HEIF) whose leading "ftyp" box names a sequence brand, as its major
     * brand (at 8) or a compatible one (from 16 to the box's end): an animated AVIF ("avis") or a HEIF
     * image sequence ("msf1", "hevs"), whatever type the file was given.
     */
    fun isImageSequence(header: ByteArray): Boolean {
        if (header.size < FTYP_COMPATIBLE || !header.hasAscii(4, "ftyp")) return false
        if (header.brandAt(8) in SEQUENCE_BRANDS) return true
        // A box size under 16 (0: to the file's end, 1: a 64-bit size) names no compatible brand we trust.
        val end = header.uInt32(0).takeIf { it >= FTYP_COMPATIBLE }?.coerceAtMost(header.size.toLong())?.toInt() ?: return false
        return (FTYP_COMPATIBLE until end - 3 step 4).any { header.brandAt(it) in SEQUENCE_BRANDS }
    }

    /** "GIF8" at 0, whatever the type says. */
    fun isGif(header: ByteArray): Boolean = header.hasAscii(0, "GIF8")

    /** "RIFF" at 0, "WEBP" at 8, "VP8X" at 12, and the animation bit (0x02) of the flags byte at 20. */
    fun isAnimatedWebp(header: ByteArray): Boolean =
        header.size > WEBP_FLAGS && header.hasAscii(0, "RIFF") && header.hasAscii(8, "WEBP") && header.hasAscii(12, "VP8X") &&
            (header[WEBP_FLAGS].toInt() and WEBP_ANIMATION) != 0

    /**
     * The 8-byte PNG signature, then chunks (4-byte big-endian length, 4-byte type, data, 4-byte
     * CRC), lengths read as Long (no overflow): true at an "acTL" chunk, false at the first "IDAT".
     * A header that ends before either can't tell, so it counts as animated: the file keeps its
     * bytes. Not a PNG: false.
     */
    fun isAnimatedPng(header: ByteArray): Boolean {
        if (!header.startsWith(PNG_SIGNATURE)) return false
        var offset = PNG_SIGNATURE.size.toLong()
        while (offset + CHUNK_HEAD <= header.size) {
            val at = offset.toInt()
            when {
                header.hasAscii(at + 4, "acTL") -> return true
                header.hasAscii(at + 4, "IDAT") -> return false
            }
            offset += CHUNK_HEAD + header.uInt32(at) + CHUNK_CRC
        }
        return true
    }

    /** A pixel row (ARGB ints) holds a pixel that isn't fully opaque. */
    fun hasTransparency(row: IntArray): Boolean = row.any { (it ushr 24) != 0xFF }

    /** JPEG has no transparency: an image that uses it stays a PNG. */
    fun formatFor(transparent: Boolean): ShrinkFormat = if (transparent) ShrinkFormat.PNG else ShrinkFormat.JPEG

    /** The re-encode is kept only when at least 10 % smaller. */
    fun keepsEncoded(originalBytes: Long, encodedBytes: Long): Boolean =
        encodedBytes > 0 && encodedBytes * 10 <= originalBytes * 9

    private fun ByteArray.hasAscii(at: Int, text: String): Boolean =
        at >= 0 && at + text.length <= size && text.indices.all { this[at + it] == text[it].code.toByte() }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    /** The four characters at [at], as an ISO-BMFF brand. */
    private fun ByteArray.brandAt(at: Int): String = String(this, at, 4, Charsets.ISO_8859_1)

    /** The big-endian unsigned 32-bit number at [at]. */
    private fun ByteArray.uInt32(at: Int): Long =
        (0 until 4).fold(0L) { value, i -> (value shl 8) or (this[at + i].toLong() and 0xFF) }

    /** A chunk's length and type, before its data. */
    private const val CHUNK_HEAD = 8

    /** A chunk's CRC, after its data. */
    private const val CHUNK_CRC = 4

    /** Where an "ftyp" box's compatible brands start, after its size, type, major brand and minor version. */
    private const val FTYP_COMPATIBLE = 16

    /** An animated AVIF, a HEIF image sequence (any codec), a scalable HEVC sequence. */
    private val SEQUENCE_BRANDS = setOf("avis", "msf1", "hevs")

    /** The VP8X chunk's flags byte, and its animation bit. */
    private const val WEBP_FLAGS = 20
    private const val WEBP_ANIMATION = 0x02
}
