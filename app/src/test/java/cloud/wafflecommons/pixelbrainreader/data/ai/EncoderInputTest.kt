package cloud.wafflecommons.pixelbrainreader.data.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A variable-length model gets each passage at its own length; a fixed one is padded as before (13.7, SB1). */
class EncoderInputTest {

    /** What the tokenizer hands over: `<s>` … `</s>`, then `<pad>` with a 0 mask up to its window. */
    private fun padded(tokens: List<Long>, window: Int): Pair<LongArray, LongArray> {
        val ids = LongArray(window) { if (it < tokens.size) tokens[it] else EncoderInput.PAD_ID.toLong() }
        val mask = LongArray(window) { if (it < tokens.size) 1L else 0L }
        return ids to mask
    }

    @Test
    fun `the shape signature tells a variable-length model from a fixed one`() {
        assertEquals(EncoderInput.Shape.Variable, EncoderInput.shapeOf(intArrayOf(1, -1), intArrayOf(1, -1)))
        assertEquals(EncoderInput.Shape.Fixed(256), EncoderInput.shapeOf(intArrayOf(1, 256), intArrayOf(1, 256)))
        assertEquals(EncoderInput.Shape.Fixed(128), EncoderInput.shapeOf(intArrayOf(1, 128), intArrayOf(1, 128)))
    }

    @Test
    fun `inputs that disagree or aren't one row of tokens give no shape`() {
        assertNull(EncoderInput.shapeOf(intArrayOf(1, -1), intArrayOf(1, 256)))
        assertNull(EncoderInput.shapeOf(intArrayOf(1, 256), intArrayOf(1, 128)))
        assertNull(EncoderInput.shapeOf(intArrayOf(256), intArrayOf(256)))
        assertNull(EncoderInput.shapeOf(intArrayOf(2, 256), intArrayOf(2, 256)))
        assertNull(EncoderInput.shapeOf(intArrayOf(1, 0), intArrayOf(1, 0)))
        assertNull(EncoderInput.shapeOf(intArrayOf(1, 256, 1), intArrayOf(1, 256, 1)))
        assertNull(EncoderInput.shapeOf(intArrayOf(), intArrayOf()))
    }

    @Test
    fun `a variable-length model gets the passage's tokens and no padding`() {
        val (ids, mask) = padded(listOf(0L, 581L, 9L, 2L), window = 256)

        val feed = EncoderInput.feed(ids, mask, EncoderInput.Shape.Variable, cap = 256)

        assertEquals(4, feed.length)
        assertArrayEquals(intArrayOf(0, 581, 9, 2), feed.ids)
        assertArrayEquals(intArrayOf(1, 1, 1, 1), feed.mask)
    }

    @Test
    fun `a passage that fills the window goes in whole, and never past the cap`() {
        val tokens = List(256) { (it + 5).toLong() }
        val (ids, mask) = padded(tokens, window = 256)

        assertEquals(256, EncoderInput.feed(ids, mask, EncoderInput.Shape.Variable, cap = 256).length)
        val capped = EncoderInput.feed(ids, mask, EncoderInput.Shape.Variable, cap = 100)
        assertEquals(100, capped.length)
        assertArrayEquals(IntArray(100) { it + 5 }, capped.ids)
    }

    @Test
    fun `an unpadded encoding is taken as it is`() {
        val ids = longArrayOf(0L, 17L, 2L)
        val mask = longArrayOf(1L, 1L, 1L)

        val feed = EncoderInput.feed(ids, mask, EncoderInput.Shape.Variable, cap = 256)

        assertArrayEquals(intArrayOf(0, 17, 2), feed.ids)
        assertArrayEquals(intArrayOf(1, 1, 1), feed.mask)
    }

    @Test
    fun `padding on the left stays in, masked, so the model reads the same tokens`() {
        val ids = longArrayOf(1L, 1L, 0L, 17L, 2L)
        val mask = longArrayOf(0L, 0L, 1L, 1L, 1L)

        val feed = EncoderInput.feed(ids, mask, EncoderInput.Shape.Variable, cap = 256)

        assertArrayEquals(intArrayOf(1, 1, 0, 17, 2), feed.ids)
        assertArrayEquals(intArrayOf(0, 0, 1, 1, 1), feed.mask)
    }

    @Test
    fun `a passage with no token kept gives an empty feed`() {
        val nothing = EncoderInput.feed(LongArray(256) { 1L }, LongArray(256), EncoderInput.Shape.Variable, cap = 256)
        assertEquals(0, nothing.length)

        val empty = EncoderInput.feed(LongArray(0), LongArray(0), EncoderInput.Shape.Variable, cap = 256)
        assertEquals(0, empty.length)
    }

    @Test
    fun `a fixed-length model is fed exactly as before, the window padded`() {
        val (ids, mask) = padded(listOf(0L, 581L, 9L, 2L), window = 256)

        val feed = EncoderInput.feed(ids, mask, EncoderInput.Shape.Fixed(256), cap = 256)

        assertEquals(256, feed.length)
        assertArrayEquals(ids.map { it.toInt() }.toIntArray(), feed.ids)
        assertArrayEquals(mask.map { it.toInt() }.toIntArray(), feed.mask)
    }

    @Test
    fun `a fixed-length model pads a short encoding and cuts a long one to its own length`() {
        val short = EncoderInput.feed(longArrayOf(0L, 17L, 2L), longArrayOf(1L, 1L, 1L), EncoderInput.Shape.Fixed(6), cap = 256)
        assertArrayEquals(intArrayOf(0, 17, 2, 1, 1, 1), short.ids)
        assertArrayEquals(intArrayOf(1, 1, 1, 0, 0, 0), short.mask)

        val long = EncoderInput.feed(LongArray(10) { it.toLong() }, LongArray(10) { 1L }, EncoderInput.Shape.Fixed(4), cap = 256)
        assertArrayEquals(intArrayOf(0, 1, 2, 3), long.ids)
        assertArrayEquals(intArrayOf(1, 1, 1, 1), long.mask)
    }

    @Test
    fun `the real length ends at the last kept position`() {
        assertEquals(3, EncoderInput.realLength(longArrayOf(1L, 1L, 1L, 0L, 0L), limit = 256))
        assertEquals(2, EncoderInput.realLength(longArrayOf(1L, 1L, 1L, 0L, 0L), limit = 2))
        assertEquals(0, EncoderInput.realLength(longArrayOf(0L, 0L), limit = 256))
        assertEquals(0, EncoderInput.realLength(longArrayOf(1L, 1L), limit = 0))
    }

    @Test
    fun `a variable-length model is resized only when the length changes`() {
        val variable = EncoderInput.Shape.Variable
        assertTrue(EncoderInput.needsResize(variable, EncoderInput.UNALLOCATED, 12))
        assertTrue(EncoderInput.needsResize(variable, 12, 40))
        assertFalse(EncoderInput.needsResize(variable, 40, 40))
    }

    @Test
    fun `a fixed-length model is never resized`() {
        assertFalse(EncoderInput.needsResize(EncoderInput.Shape.Fixed(256), EncoderInput.UNALLOCATED, 256))
        assertFalse(EncoderInput.needsResize(EncoderInput.Shape.Fixed(256), 256, 256))
    }

    @Test
    fun `the start-up log names the kind of model and no text`() {
        assertEquals(
            "variable-length input, each passage at its own length (at most 256 tokens)",
            EncoderInput.describe(EncoderInput.Shape.Variable, cap = 256)
        )
        assertEquals(
            "fixed-length input, every passage padded to 256 tokens",
            EncoderInput.describe(EncoderInput.Shape.Fixed(256), cap = 256)
        )
    }
}
