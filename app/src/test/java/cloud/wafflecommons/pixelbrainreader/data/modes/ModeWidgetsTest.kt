package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ModeWidgetsTest {

    @Test
    fun `withShownIn hides the widget in the modes left out, in the settings' order`() {
        var config = ModeWidgets.withShownIn(ModesConfig(), ModeWidgets.PROJECTS, setOf(ContextMode.WORK))
        config = ModeWidgets.withShownIn(config, ModeWidgets.COMPANION, setOf(ContextMode.WORK, ContextMode.PERSONAL))

        assertNull(config.hiddenWidgets[ContextMode.WORK])
        assertEquals(listOf(ModeWidgets.PROJECTS), config.hiddenWidgets[ContextMode.PERSONAL])
        // The Off list keeps KEYS' order: the dashboard before the projects.
        assertEquals(listOf(ModeWidgets.COMPANION, ModeWidgets.PROJECTS), config.hiddenWidgets[ContextMode.OFF])
        assertEquals(setOf(ContextMode.WORK), ModeWidgets.shownIn(config, ModeWidgets.PROJECTS))
        assertEquals(ContextMode.entries.toSet(), ModeWidgets.shownIn(config, ModeWidgets.MOOD))
    }

    @Test
    fun `shown in every mode again, nothing is kept`() {
        var config = ModeWidgets.withShownIn(ModesConfig(), ModeWidgets.ECHO, emptySet())
        ContextMode.entries.forEach { mode -> assertTrue(ModeWidgets.ECHO in ModeWidgets.hiddenIn(config, mode)) }

        config = ModeWidgets.withShownIn(config, ModeWidgets.ECHO, ContextMode.entries.toSet())

        assertTrue(config.hiddenWidgets.isEmpty())
    }

    @Test
    fun `a key this version doesn't know is kept after the known ones`() {
        val config = ModesConfig(hiddenWidgets = mapOf(ContextMode.OFF to listOf("later_widget")))

        val next = ModeWidgets.withShownIn(config, ModeWidgets.HABITS, setOf(ContextMode.WORK, ContextMode.PERSONAL))

        assertEquals(listOf(ModeWidgets.HABITS, "later_widget"), next.hiddenWidgets[ContextMode.OFF])
    }

    @Test
    fun `the widgets each mode hides survive the vault file, and an older file reads as none`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val config = ModeWidgets.withShownIn(ModesConfig(), ModeWidgets.NOW_PLAYING, setOf(ContextMode.PERSONAL))

        val back = json.decodeFromString(ModesConfig.serializer(), json.encodeToString(ModesConfig.serializer(), config))

        assertEquals(config.hiddenWidgets, back.hiddenWidgets)
        assertTrue(json.decodeFromString(ModesConfig.serializer(), """{"workFolders":["20_Projects/41_Example_Work"]}""").hiddenWidgets.isEmpty())
    }

    @Test
    fun `the visibility carries the current mode's hidden widgets`() {
        val config = ModeWidgets.withShownIn(ModesConfig(), ModeWidgets.TODAY, setOf(ContextMode.WORK))
        assertEquals(setOf(ModeWidgets.TODAY), ModeWidgets.hiddenIn(config, ContextMode.OFF))
        assertEquals(emptySet<String>(), ModeWidgets.hiddenIn(config, ContextMode.WORK))
    }

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    @Test
    fun `the next change is the schedule's next boundary`() {
        val scheduled = ModesConfig(scheduleEnabled = true)
        // Monday 2026-11-30, 08:00: work starts at 09:00.
        val now = LocalDateTime.of(2026, 11, 30, 8, 0)
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 0), ModeResolver.nextChange(scheduled, null, now, zone))
        // Without a schedule, a manual choice or a leave, nothing changes the mode on its own.
        assertNull(ModeResolver.nextChange(ModesConfig(), null, now, zone))
    }

    @Test
    fun `a manual choice's end comes first when it is sooner`() {
        val now = LocalDateTime.of(2026, 11, 30, 8, 0)
        val until = LocalDateTime.of(2026, 11, 30, 8, 30)
        val override = ModeOverride(ContextMode.PERSONAL, until.atZone(zone).toInstant().toEpochMilli())
        assertEquals(until, ModeResolver.nextChange(ModesConfig(scheduleEnabled = true), override, now, zone))
        // One already over is no change ahead.
        val past = ModeOverride(ContextMode.PERSONAL, now.minusMinutes(1).atZone(zone).toInstant().toEpochMilli())
        assertNull(ModeResolver.nextChange(ModesConfig(), past, now, zone))
    }

    @Test
    fun `a leave starting or ending at midnight is a change`() {
        val now = LocalDateTime.of(2026, 11, 30, 20, 0)
        val starting = ModesConfig(leavePeriods = listOf(LeavePeriod("2026-12-01", "2026-12-04")))
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), ModeResolver.nextChange(starting, null, now, zone))
        val ending = ModesConfig(leavePeriods = listOf(LeavePeriod("2026-11-25", "2026-11-30")))
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), ModeResolver.nextChange(ending, null, now, zone))
        // A leave going on past tomorrow changes nothing at midnight.
        val going = ModesConfig(leavePeriods = listOf(LeavePeriod("2026-11-25", "2026-12-10")))
        assertNull(ModeResolver.nextChange(going, null, now, zone))
    }
}
