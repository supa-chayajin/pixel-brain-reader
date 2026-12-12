package cloud.wafflecommons.pixelbrainreader.widget.ui

/**
 * The Now playing widget's four shapes (13.6, GV4; 13.7, NP, pure). [Shape.POSTER] below both
 * thresholds (2×2: the cover fills the widget), [Shape.ALBUM] from [WIDE_WIDTH_DP] (4×2: the cover at
 * full height beside the text), [Shape.TOWER] from [TALL_HEIGHT_DP] only (2×3: the cover on top),
 * [Shape.LARGE] from both (4×3: the album row, then the figures, the awards and Up next). [SIZES] is
 * what SizeMode.Responsive is given: one size per shape.
 */
object NowPlayingWidgetLayout {
    const val NARROW_WIDTH_DP = 110f
    const val SHORT_HEIGHT_DP = 110f
    const val WIDE_WIDTH_DP = 250f
    const val TALL_HEIGHT_DP = 180f

    enum class Shape { POSTER, ALBUM, TOWER, LARGE }

    val SIZES: List<Pair<Float, Float>> = listOf(
        NARROW_WIDTH_DP to SHORT_HEIGHT_DP,
        WIDE_WIDTH_DP to SHORT_HEIGHT_DP,
        NARROW_WIDTH_DP to TALL_HEIGHT_DP,
        WIDE_WIDTH_DP to TALL_HEIGHT_DP
    )

    fun shapeOf(widthDp: Float, heightDp: Float): Shape {
        val wide = widthDp >= WIDE_WIDTH_DP
        val tall = heightDp >= TALL_HEIGHT_DP
        return when {
            wide && tall -> Shape.LARGE
            wide -> Shape.ALBUM
            tall -> Shape.TOWER
            else -> Shape.POSTER
        }
    }
}
