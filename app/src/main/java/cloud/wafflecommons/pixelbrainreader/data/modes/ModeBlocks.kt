package cloud.wafflecommons.pixelbrainreader.data.modes

import cloud.wafflecommons.pixelbrainreader.data.model.DailySection

/**
 * Per-mode Daily blocks and Focus (13.7, OH, the owner's A9): each mode hides the Daily blocks
 * chosen for it ([ModesConfig.hiddenBlocks], in `context_modes.json`, edited on Settings › Daily
 * screen) and, as [FOCUS], the start of a Focus session (Daily's + and the tile; a session that runs
 * can always be stopped). The block keys are [DailySection]'s, persisted: never rename one. Pure.
 */
object ModeBlocks {

    const val FOCUS = "focus"

    /** Every key a mode can hide: the blocks in their enum order, then Focus. */
    val KEYS: List<String> = DailySection.entries.map { it.key } + FOCUS

    /**
     * [config] with [key] shown in the modes of [shown] and hidden in every other one. Each mode's
     * list keeps [KEYS]' order, a key this version doesn't know after them; a mode left hiding
     * nothing is removed.
     */
    fun withShownIn(config: ModesConfig, key: String, shown: Set<ContextMode>): ModesConfig {
        var hiddenBlocks = config.hiddenBlocks
        ContextMode.entries.forEach { mode ->
            val hidden = hiddenBlocks[mode].orEmpty()
            val next = if (mode in shown) hidden.filterNot { it == key } else (hidden + key).distinct()
            val ordered = KEYS.filter { it in next } + next.filterNot { it in KEYS }
            hiddenBlocks = if (ordered.isEmpty()) hiddenBlocks - mode else hiddenBlocks + (mode to ordered)
        }
        return config.copy(hiddenBlocks = hiddenBlocks)
    }

    fun hiddenIn(config: ModesConfig, mode: ContextMode): Set<String> = config.hiddenBlocks[mode].orEmpty().toSet()

    /** The modes that show [key] in [config]. */
    fun shownIn(config: ModesConfig, key: String): Set<ContextMode> =
        ContextMode.entries.filter { key !in config.hiddenBlocks[it].orEmpty() }.toSet()
}
