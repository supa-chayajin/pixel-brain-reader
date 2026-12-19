package cloud.wafflecommons.pixelbrainreader.data.ai

import kotlin.math.abs
import kotlin.math.nextDown
import kotlin.math.nextUp

/**
 * A stored vector's text, as `RoomTypeConverters.fromFloatList` writes it (the floats joined by
 * commas), read straight into a [FloatArray]. The search index used to load every vector through
 * the converter as a `List<Float>`: 384 boxed floats per passage, the whole table at once, which
 * ran the Fold out of its 256 MB heap during Measure retrieval (2026-11-15).
 *
 * Each value is the float `toFloatOrNull` reads, bit for bit (15.0's BM): the converter's own shape
 * (a sign, digits, a point, an exponent) is computed in place, anything else goes through
 * `toFloatOrNull`. The platform parser takes a slow road for a float written with 8 or 9 digits,
 * as most of them are: reading 23,000 passages took 4 minutes on the phone emulator.
 */
internal object VectorText {

    /** The vector, or null when [text] is empty or holds a value that isn't a number. */
    fun parse(text: String?): FloatArray? {
        if (text.isNullOrEmpty()) return null
        var count = 1
        for (c in text) if (c == ',') count++
        val vector = FloatArray(count)
        var start = 0
        for (i in 0 until count) {
            val end = text.indexOf(',', start).let { if (it < 0) text.length else it }
            // Unboxed: a boxed Float per value made 140 MB of garbage for one read of the index.
            val direct = direct(text, start, end)
            vector[i] = if (!direct.isNaN()) direct else text.substring(start, end).toFloatOrNull() ?: return null
            start = end + 1
        }
        return vector
    }

    /** [text] from [start] to [end] as `toFloatOrNull` reads it. */
    internal fun valueOf(text: String, start: Int, end: Int): Float? {
        val direct = direct(text, start, end)
        return if (!direct.isNaN()) direct else text.substring(start, end).toFloatOrNull()
    }

    /**
     * The value when it is plain digits with an optional sign, point and exponent, at most
     * [MAX_DIGITS] significant digits scaled by at most 10^[MAX_POWER], else NaN (left to the
     * platform). Exact: the digits are an exact double, one multiplication or division by an exact
     * power of ten rounds once to the nearest double, and that double rounds to the same float as the
     * written value unless it lies exactly halfway between two floats, which is left to the platform
     * too, as are a subnormal and an overflow.
     */
    private fun direct(text: String, start: Int, end: Int): Float {
        var i = start
        val negative = i < end && text[i] == '-'
        if (negative) i++
        var digits = 0L
        var kept = 0
        var scale = 0
        var anyDigit = false
        var point = false
        while (i < end) {
            val c = text[i]
            if (c in '0'..'9') {
                anyDigit = true
                if (digits != 0L || c != '0') {
                    if (kept == MAX_DIGITS) return Float.NaN
                    digits = digits * 10 + (c - '0')
                    kept++
                }
                if (point) scale--
            } else if (c == '.' && !point) {
                point = true
            } else {
                break
            }
            i++
        }
        if (!anyDigit) return Float.NaN
        if (i < end) {
            if (text[i] != 'E' && text[i] != 'e') return Float.NaN
            i++
            val below = i < end && text[i] == '-'
            if (below) i++
            if (i == end) return Float.NaN
            var exponent = 0
            while (i < end) {
                val c = text[i]
                if (c !in '0'..'9' || exponent > MAX_EXPONENT) return Float.NaN
                exponent = exponent * 10 + (c - '0')
                i++
            }
            scale += if (below) -exponent else exponent
        }
        if (digits == 0L) return if (negative) -0f else 0f
        if (scale < -MAX_POWER || scale > MAX_POWER) return Float.NaN
        val exact = digits.toDouble()
        val nearest = if (scale >= 0) exact * POWERS[scale] else exact / POWERS[-scale]
        val rounded = nearest.toFloat()
        if (rounded.isInfinite() || abs(rounded) < java.lang.Float.MIN_NORMAL) return Float.NaN
        if (rounded.toDouble() != nearest) {
            val other = if (rounded.toDouble() < nearest) rounded.nextUp() else rounded.nextDown()
            if ((rounded.toDouble() + other.toDouble()) / 2 == nearest) return Float.NaN
        }
        return if (negative) -rounded else rounded
    }

    /** Below 2^53: the digits are an exact double. */
    private const val MAX_DIGITS = 15

    /** 10^22 is the largest power of ten a double holds exactly. */
    private const val MAX_POWER = 22

    private const val MAX_EXPONENT = 10_000

    private val POWERS = DoubleArray(MAX_POWER + 1).also {
        it[0] = 1.0
        for (p in 1..MAX_POWER) it[p] = it[p - 1] * 10
    }
}
