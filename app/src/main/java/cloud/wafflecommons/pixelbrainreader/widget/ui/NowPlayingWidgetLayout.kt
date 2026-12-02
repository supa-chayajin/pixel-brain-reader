package cloud.wafflecommons.pixelbrainreader.widget.ui

/**
 * The Now playing widget's two sizes (13.6, GV4, pure): compact from 2×2, and wide (the cover
 * beside the text) from [WIDE_WIDTH_DP].
 */
object NowPlayingWidgetLayout {
    const val COMPACT_WIDTH_DP = 110f
    const val HEIGHT_DP = 110f
    const val WIDE_WIDTH_DP = 250f

    fun wide(widthDp: Float): Boolean = widthDp >= WIDE_WIDTH_DP
}
