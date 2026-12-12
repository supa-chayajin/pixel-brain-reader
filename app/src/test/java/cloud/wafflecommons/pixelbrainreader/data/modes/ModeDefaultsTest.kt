package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

/** Off's defaults (13.7, OH, the owner's A9): applied once, never over a later choice. */
class ModeDefaultsTest {

    // ModesRepository's own settings.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    @Test
    fun `a configuration without the mark gets Off's three, keeping what Off already hid`() {
        val before = ModesConfig(hiddenTabs = mapOf(ContextMode.OFF to listOf("projects"), ContextMode.WORK to listOf("games")))
        val after = ModeDefaults.applied(before)
        assertEquals(listOf("projects", ModeTabs.TOOLKIT), after.hiddenTabs[ContextMode.OFF])
        assertEquals(listOf("watch", ModeBlocks.FOCUS), after.hiddenBlocks[ContextMode.OFF])
        assertEquals(listOf("games"), after.hiddenTabs[ContextMode.WORK])
        assertFalse(ContextMode.PERSONAL in after.hiddenBlocks)
        assertEquals(ModeDefaults.CURRENT, after.modeDefaults)
        assertEquals(after, ModeDefaults.applied(after))
    }

    @Test
    fun `a device without a file starts with them`() {
        val fresh = ModeDefaults.applied(ModesConfig())
        assertEquals(setOf(ModeTabs.TOOLKIT), ModeTabs.hiddenIn(fresh, ContextMode.OFF))
        assertEquals(setOf("watch", ModeBlocks.FOCUS), ModeBlocks.hiddenIn(fresh, ContextMode.OFF))
        assertEquals(emptySet<String>(), ModeBlocks.hiddenIn(fresh, ContextMode.WORK))
    }

    @Test
    fun `a configuration with the mark is left as it is`() {
        val marked = ModesConfig(modeDefaults = ModeDefaults.CURRENT)
        assertSame(marked, ModeDefaults.applied(marked))
    }

    @Test
    fun `a 13_6 file gets them on read, and the owner's later choice survives every read after it`() {
        val older = """{ "workFolders": ["Work"], "hiddenTabs": { "OFF": ["projects"] } }"""
        val read = ModeDefaults.applied(json.decodeFromString(ModesConfig.serializer(), older))
        assertEquals(setOf("projects", ModeTabs.TOOLKIT), ModeTabs.hiddenIn(read, ContextMode.OFF))
        // The owner shows the chip and the Feeds block in Off again; the change is written.
        val chosen = ModeBlocks.withShownIn(ModeTabs.withShownIn(read, ModeTabs.TOOLKIT, ContextMode.entries.toSet()), "watch", ContextMode.entries.toSet())
        val written = json.encodeToString(ModesConfig.serializer(), chosen)
        val again = ModeDefaults.applied(json.decodeFromString(ModesConfig.serializer(), written))
        assertEquals(setOf("projects"), ModeTabs.hiddenIn(again, ContextMode.OFF))
        assertEquals(setOf(ModeBlocks.FOCUS), ModeBlocks.hiddenIn(again, ContextMode.OFF))
        assertEquals(listOf("Work"), again.workFolders)
    }
}
