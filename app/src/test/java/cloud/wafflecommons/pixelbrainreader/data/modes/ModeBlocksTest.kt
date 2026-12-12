package cloud.wafflecommons.pixelbrainreader.data.modes

import cloud.wafflecommons.pixelbrainreader.data.model.DailySection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Per-mode Daily blocks and Focus (13.7, OH, the owner's A9). */
class ModeBlocksTest {

    @Test
    fun `the keys are the blocks' persisted keys, then Focus`() {
        assertEquals(DailySection.entries.map { it.key }, ModeBlocks.KEYS.dropLast(1))
        assertEquals("focus", ModeBlocks.KEYS.last())
        assertEquals(ModeBlocks.KEYS.size, ModeBlocks.KEYS.toSet().size)
    }

    @Test
    fun `a block shown in some modes is hidden in the others, in the keys' order`() {
        val start = ModesConfig(hiddenBlocks = mapOf(ContextMode.OFF to listOf("focus")))
        val config = ModeBlocks.withShownIn(start, "weather", setOf(ContextMode.WORK))
        assertEquals(listOf("weather"), config.hiddenBlocks[ContextMode.PERSONAL])
        // Off keeps Focus after the block: the keys' order, not the clicks'.
        assertEquals(listOf("weather", "focus"), config.hiddenBlocks[ContextMode.OFF])
        assertFalse(ContextMode.WORK in config.hiddenBlocks)
        assertEquals(setOf(ContextMode.WORK), ModeBlocks.shownIn(config, "weather"))
        assertEquals(setOf("weather", "focus"), ModeBlocks.hiddenIn(config, ContextMode.OFF))
    }

    @Test
    fun `a mode left hiding nothing leaves the map, and an unknown key is kept after the known ones`() {
        val start = ModesConfig(hiddenBlocks = mapOf(ContextMode.OFF to listOf("someday_block", "watch")))
        val config = ModeBlocks.withShownIn(start, "tasks", setOf(ContextMode.WORK, ContextMode.PERSONAL))
        assertEquals(listOf("tasks", "watch", "someday_block"), config.hiddenBlocks[ContextMode.OFF])
        val shownEverywhere = ModeBlocks.withShownIn(
            ModesConfig(hiddenBlocks = mapOf(ContextMode.WORK to listOf("tasks"))), "tasks", ContextMode.entries.toSet()
        )
        assertTrue(shownEverywhere.hiddenBlocks.isEmpty())
    }
}
