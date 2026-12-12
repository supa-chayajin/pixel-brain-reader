package cloud.wafflecommons.pixelbrainreader.data.ai

/**
 * How a passage's tokens reach the sentence encoder (13.7, SB1).
 *
 * The model says it through its input tensors' shape signatures, read once when the interpreter
 * starts. `[1, -1]` is a variable-length model: each passage goes in at its own length, so a
 * passage of 99 tokens costs 99 and not the whole window. `[1, n]` is a fixed-length model (the
 * 256-token export the app shipped before 13.7): fed exactly as before, the tokens then padding up
 * to `n`. TFLite doesn't run in JVM tests, so the decisions live here and the engine applies them.
 */
internal object EncoderInput {

    /** `<pad>` in the tokenizer: what a fixed-length model reads after the passage's tokens. */
    const val PAD_ID = 1

    /** No length allocated yet, or the last resize failed: the next passage resizes. */
    const val UNALLOCATED = -1

    /** A shape signature's dimension that the model takes at any size. */
    private const val ANY_SIZE = -1

    sealed interface Shape {
        /** Resized to each passage's length. */
        data object Variable : Shape

        /** Every passage padded, or cut, to [length]. */
        data class Fixed(val length: Int) : Shape
    }

    /** The arrays one run feeds the model, both [length] long. */
    class Feed(val ids: IntArray, val mask: IntArray) {
        val length: Int get() = ids.size
    }

    /**
     * The model's shape from its two inputs' shape signatures: `[1, -1]` on both is
     * [Shape.Variable], `[1, n]` on both is [Shape.Fixed]. Null when they disagree or aren't one row
     * of tokens: the engine refuses such a model rather than feed it wrong.
     */
    fun shapeOf(idsSignature: IntArray, maskSignature: IntArray): Shape? {
        if (!idsSignature.contentEquals(maskSignature)) return null
        if (idsSignature.size != 2 || idsSignature[0] != 1) return null
        val sequence = idsSignature[1]
        return when {
            sequence == ANY_SIZE -> Shape.Variable
            sequence > 0 -> Shape.Fixed(sequence)
            else -> null
        }
    }

    /**
     * One passage's ids and mask as the model takes them. A variable-length model gets the tokens up
     * to the mask's last 1 (the tokenizer pads to its window), at most [cap], and no padding. A
     * fixed-length model gets what it always had: the first ids and mask values up to its length,
     * then [PAD_ID] with a 0 mask. A [Feed] of length 0 holds no token: the passage is rejected.
     */
    fun feed(ids: LongArray, mask: LongArray, shape: Shape, cap: Int): Feed = when (shape) {
        Shape.Variable -> {
            val length = realLength(mask, minOf(cap, ids.size))
            Feed(IntArray(length) { ids[it].toInt() }, IntArray(length) { mask[it].toInt() })
        }
        is Shape.Fixed -> {
            val copied = minOf(ids.size, mask.size, shape.length)
            Feed(
                IntArray(shape.length) { if (it < copied) ids[it].toInt() else PAD_ID },
                IntArray(shape.length) { if (it < copied) mask[it].toInt() else 0 },
            )
        }
    }

    /** The passage's real length: up to the last position the mask keeps, within [limit]. */
    fun realLength(mask: LongArray, limit: Int): Int {
        var length = 0
        for (i in 0 until minOf(limit, mask.size)) if (mask[i] != 0L) length = i + 1
        return length
    }

    /**
     * A variable-length model is resized, and its tensors allocated again, only when the passage's
     * [length] differs from the one the last run left allocated ([allocated]). A fixed one never is.
     */
    fun needsResize(shape: Shape, allocated: Int, length: Int): Boolean =
        shape is Shape.Variable && length != allocated

    /** The start-up log's words: no path, no text. */
    fun describe(shape: Shape, cap: Int): String = when (shape) {
        Shape.Variable -> "variable-length input, each passage at its own length (at most $cap tokens)"
        is Shape.Fixed -> "fixed-length input, every passage padded to ${shape.length} tokens"
    }
}
