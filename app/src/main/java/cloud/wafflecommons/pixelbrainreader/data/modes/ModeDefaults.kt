package cloud.wafflecommons.pixelbrainreader.data.modes

import cloud.wafflecommons.pixelbrainreader.data.model.DailySection

/**
 * The modes' defaults that arrived after a configuration was first written (13.7, OH, the owner's
 * A9: Off hides the Feeds block, the toolkit chip and Focus). Applied once to a configuration whose
 * [ModesConfig.modeDefaults] is below [CURRENT], each time it is read (the file, or the defaults of a
 * device without one), and kept in memory until the next change writes it with its mark: a choice
 * the owner makes afterwards, such as the chip shown again in Off, is never undone. Pure.
 */
object ModeDefaults {

    const val CURRENT = 1

    fun applied(config: ModesConfig): ModesConfig {
        if (config.modeDefaults >= CURRENT) return config
        return config.copy(
            hiddenTabs = withHidden(config.hiddenTabs, ContextMode.OFF, listOf(ModeTabs.TOOLKIT), ModeTabs.KEYS),
            hiddenBlocks = withHidden(config.hiddenBlocks, ContextMode.OFF, listOf(DailySection.WATCH.key, ModeBlocks.FOCUS), ModeBlocks.KEYS),
            modeDefaults = CURRENT
        )
    }

    /** [map] with [keys] added to [mode]'s list, in [order], a key [order] doesn't know after them. */
    private fun withHidden(
        map: Map<ContextMode, List<String>>,
        mode: ContextMode,
        keys: List<String>,
        order: List<String>
    ): Map<ContextMode, List<String>> {
        val next = (map[mode].orEmpty() + keys).distinct()
        return map + (mode to (order.filter { it in next } + next.filterNot { it in order }))
    }
}
