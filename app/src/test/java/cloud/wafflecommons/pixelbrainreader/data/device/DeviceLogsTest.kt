package cloud.wafflecommons.pixelbrainreader.data.device

import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationState
import cloud.wafflecommons.pixelbrainreader.data.gamification.PlayerProfile
import cloud.wafflecommons.pixelbrainreader.data.gamification.XpCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 15.0's SD5: how a second device's own logs are named, found and read beside the phone's. */
class DeviceLogsTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `each log lives in the device's own folder`() {
        assertEquals("10_Journal/data/devices/0a1b2c3d/habits/log_2026.json", DeviceLogs.habitLog("0a1b2c3d", 2026))
        assertEquals("10_Journal/data/devices/0a1b2c3d/chores.json", DeviceLogs.chores("0a1b2c3d"))
        assertEquals("10_Journal/data/devices/0a1b2c3d/xp.json", DeviceLogs.xp("0a1b2c3d"))
    }

    @Test
    fun `a later change wins, an untimed one counts as older and a tie keeps the one held`() {
        assertTrue(DeviceLogs.newer(6L, 5L))
        assertFalse(DeviceLogs.newer(5L, 6L))
        assertFalse(DeviceLogs.newer(5L, 5L))
        assertTrue(DeviceLogs.newer(1L, null))
        assertFalse(DeviceLogs.newer(null, 1L))
        assertFalse(DeviceLogs.newer(null, null))
    }

    @Test
    fun `a chore takes its latest done date`() {
        assertEquals("2026-12-18", DeviceLogs.laterDate("", "2026-12-18"))
        assertEquals("2026-12-18", DeviceLogs.laterDate("2026-12-10", "2026-12-18"))
        assertEquals("2026-12-19", DeviceLogs.laterDate("2026-12-19", "2026-12-18"))
        assertEquals("2026-12-18", DeviceLogs.laterDate("2026-12-18", "2026-12-18"))
        assertEquals("2026-12-17", DeviceLogs.laterDate("2026-12-17", "soon"))
    }

    @Test
    fun `the points shown climb levels as a grant would`() {
        val state = GamificationState(profile = PlayerProfile(level = 1, currentXp = 90.0, xpToNextLevel = 100.0))

        val shown = DeviceLogs.shown(state, 15.0).profile

        assertEquals(2, shown.level)
        assertEquals(5.0, shown.currentXp, 1e-9)
        assertEquals(XpCalculator.getXpForNextLevel(2), shown.xpToNextLevel, 1e-9)
        assertSame(state, DeviceLogs.shown(state, 0.0))
        assertSame(state, DeviceLogs.shown(state, Double.NaN))
        assertEquals(15.0, DeviceLogs.points(mapOf("2026-12-17" to 10.0, "2026-12-18" to 5.0, "bad" to -3.0)), 1e-9)
    }

    @Test
    fun `only a device's folder and its yearly logs are read`() {
        val root = folder.newFolder("devices")
        File(root, "0a1b2c3d/habits").mkdirs()
        File(root, "0a1b2c3d/habits/log_2026.json").writeText("{}")
        File(root, "0a1b2c3d/habits/log_2026.json.corrupt-1").writeText("{")
        File(root, "0a1b2c3d/habits/notes.json").writeText("{}")
        File(root, "0a1b2c3d/xp.json").writeText("{}")
        File(root, "Tablet/habits").mkdirs()
        File(root, "Tablet/habits/log_2026.json").writeText("{}")
        File(root, "Tablet/xp.json").writeText("{}")

        assertEquals(listOf("0a1b2c3d"), DeviceLogs.folders(root).map { it.name })
        assertEquals(listOf("log_2026.json"), DeviceLogs.habitLogFiles(root).map { it.name })
        assertEquals(1, DeviceLogs.xpFiles(root).size)
        assertTrue(DeviceLogs.choreFiles(root).isEmpty())
        assertTrue(DeviceLogs.folders(File(root, "missing")).isEmpty())
    }
}
