package cloud.wafflecommons.pixelbrainreader.data.modes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * The modes with the custody calendar on: Off with a child home, Perso without, Work in work hours.
 * 13.7: several children, each with its rhythm and handover time.
 */
class ModeResolverCustodyTest {

    private val zone = ZoneOffset.UTC
    private val config = ModesConfig(
        scheduleEnabled = true,
        workDays = listOf(1, 2, 3, 4, 5),
        workStart = "08:00",
        workEnd = "18:00",
        outsideHoursMode = ContextMode.PERSONAL,
        // The child arrives on Friday 2026-11-06 and leaves on Friday 2026-11-13.
        custody = CustodySchedule.everyOtherWeek(name = "Kid", arrival = "2026-11-06")
    )

    /** The elder every other week from Friday 2026-11-06; the younger every other weekend from Monday 2026-11-09, handed over at 10:00. */
    private val siblings = CustodySchedule(
        enabled = true,
        children = listOf(
            CustodyChild.everyOtherWeek(id = "0000000a", name = "Elder", arrival = "2026-11-06"),
            CustodyChild(id = "0000000b", name = "Younger", start = "2026-11-09", nights = CustodyPreset.EVERY_OTHER_WEEKEND.nights, handover = "10:00")
        )
    )
    private fun at(month: Int, day: Int, hour: Int) = LocalDateTime.of(2026, month, day, hour, 0)
    private fun mode(config: ModesConfig, moment: LocalDateTime) = ModeResolver.resolve(config, null, moment, zone).mode

    @Test
    fun `work hours stay Work whoever is home`() {
        assertEquals(ContextMode.WORK, mode(config, at(11, 9, 10)))
        assertEquals(ContextMode.WORK, mode(config, at(11, 16, 10)))
    }

    @Test
    fun `outside work hours the mode follows who is home`() {
        assertEquals(ContextMode.OFF, mode(config, at(11, 9, 19)))
        assertTrue(ModeResolver.resolve(config, null, at(11, 9, 19), zone).withChild!!)
        assertEquals(ContextMode.PERSONAL, mode(config, at(11, 16, 19)))
        assertEquals(ContextMode.OFF, mode(config, at(11, 13, 7)))
        assertEquals(ContextMode.PERSONAL, mode(config, at(11, 13, 19)))
        assertEquals(ContextMode.PERSONAL, mode(config, at(11, 14, 10)))
        assertEquals(ContextMode.OFF, mode(config, at(11, 20, 19)))
        assertEquals(ContextMode.OFF, mode(config, at(11, 21, 10)))
    }

    @Test
    fun `the modes for each side are the owner's`() {
        val swapped = config.copy(withChildMode = ContextMode.PERSONAL, outsideHoursMode = ContextMode.OFF)
        assertEquals(ContextMode.PERSONAL, mode(swapped, at(11, 9, 19)))
        assertEquals(ContextMode.OFF, mode(swapped, at(11, 16, 19)))
    }

    @Test
    fun `a leave only takes Work away`() {
        val leave = config.copy(leavePeriods = listOf(LeavePeriod("2026-12-21", "2027-01-03", "Christmas")))
        val withChild = ModeResolver.resolve(leave, null, at(12, 22, 10), zone)
        assertEquals(ContextMode.OFF, withChild.mode)
        assertEquals(ModeSource.LEAVE, withChild.source)
        assertEquals(ContextMode.PERSONAL, mode(leave, at(12, 28, 10)))
        // Without the calendar a leave is Off, as before.
        assertEquals(ContextMode.OFF, mode(leave.copy(custody = CustodySchedule()), at(12, 28, 10)))
    }

    @Test
    fun `the calendar off changes nothing`() {
        val off = config.copy(custody = config.custody.copy(enabled = false))
        assertEquals(ContextMode.PERSONAL, mode(off, at(11, 9, 19)))
        assertNull(ModeResolver.resolve(off, null, at(11, 9, 19), zone).withChild)
        assertEquals(ContextMode.WORK, mode(config.copy(scheduleEnabled = false), at(11, 9, 19)))
    }

    @Test
    fun `the handover is a schedule change even on a day off`() {
        val fourDays = config.copy(workDays = listOf(1, 2, 3, 4))
        assertEquals(at(11, 13, 18), ModeResolver.nextBoundary(fourDays, at(11, 13, 10)))
        assertEquals(at(11, 13, 18), ModeResolver.overrideUntil(fourDays, at(11, 13, 10)))
        val noCustody = fourDays.copy(custody = CustodySchedule())
        assertEquals(LocalDate.of(2026, 11, 16).atTime(8, 0), ModeResolver.nextBoundary(noCustody, at(11, 13, 10)))
    }

    @Test
    fun `the evening the shutdown offers is the custody's`() {
        assertEquals(ContextMode.PERSONAL, ModeResolver.outsideHoursModeAt(config, at(11, 13, 18)))
        assertEquals(ContextMode.OFF, ModeResolver.outsideHoursModeAt(config, at(11, 20, 18)))
        assertEquals(ContextMode.PERSONAL, ModeResolver.outsideHoursModeAt(config.copy(custody = CustodySchedule()), at(11, 20, 18)))
    }

    @Test
    fun `with several children, the evening is the with-child mode while any one is home`() {
        val both = config.copy(custody = siblings)
        // Friday the 13th: the elder left at 18:00, the younger arrived at 10:00.
        assertEquals(ContextMode.OFF, mode(both, at(11, 13, 19)))
        assertEquals(ContextMode.OFF, mode(both, at(11, 14, 10)))
        assertEquals(ContextMode.OFF, mode(both, LocalDateTime.of(2026, 11, 15, 9, 59)))
        assertEquals(ContextMode.PERSONAL, mode(both, at(11, 15, 10)))
        assertEquals(ContextMode.PERSONAL, mode(both, at(11, 16, 19)))
        assertEquals(ContextMode.WORK, mode(both, at(11, 13, 10)))
    }

    @Test
    fun `each child's handover is a schedule change, at its own time`() {
        val fourDays = config.copy(workDays = listOf(1, 2, 3, 4), custody = siblings)
        // Friday the 13th, a day off here: the younger arrives at 10:00, the elder leaves at 18:00.
        assertEquals(at(11, 13, 10), ModeResolver.nextBoundary(fourDays, LocalDateTime.of(2026, 11, 13, 9, 0)))
        assertEquals(at(11, 13, 18), ModeResolver.nextBoundary(fourDays, at(11, 13, 10)))
        // Sunday: the younger goes back at 10:00.
        assertEquals(at(11, 15, 10), ModeResolver.nextBoundary(fourDays, at(11, 14, 12)))
        assertEquals(at(11, 15, 10), ModeResolver.overrideUntil(fourDays, at(11, 15, 8)))
    }

    @Test
    fun `a child's exceptions are changes, and a child without a rhythm changes nothing`() {
        val holidays = siblings.updateChild("0000000b") { it.withException(CustodyException("2026-12-01", "2026-12-03", withChild = true)) }
        val noSchedule = ModesConfig(custody = holidays)
        val now = LocalDateTime.of(2026, 11, 30, 10, 0)
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), ModeResolver.nextChange(noSchedule, null, now, zone))
        val unset = noSchedule.copy(custody = holidays.updateChild("0000000b") { it.copy(start = "") })
        assertNull(ModeResolver.nextChange(unset, null, now, zone))
    }

    @Test
    fun `without a schedule, on leave, a 2-2-3 child's handovers are changes`() {
        val onLeave = ModesConfig(
            outsideHoursMode = ContextMode.PERSONAL,
            withChildMode = ContextMode.OFF,
            leavePeriods = listOf(LeavePeriod("2026-11-09", "2026-11-22")),
            custody = CustodySchedule(
                enabled = true,
                children = listOf(CustodyChild(id = "0000000c", name = "Kid", start = "2026-11-09", nights = CustodyPreset.TWO_TWO_THREE.nights))
            )
        )
        // Monday the 9th: the child arrives at the workday's end, goes on Wednesday, comes back on Friday.
        assertEquals(at(11, 9, 18), ModeResolver.nextChange(onLeave, null, at(11, 9, 12), zone))
        assertEquals(at(11, 11, 18), ModeResolver.nextChange(onLeave, null, LocalDateTime.of(2026, 11, 9, 18, 30), zone))
        assertEquals(ContextMode.OFF, mode(onLeave, LocalDateTime.of(2026, 11, 11, 17, 59)))
        assertEquals(ContextMode.PERSONAL, mode(onLeave, at(11, 11, 18)))
        assertEquals(at(11, 13, 18), ModeResolver.nextChange(onLeave, null, at(11, 11, 18), zone))
    }

    @Test
    fun `Off shows no project, Perso the ticked ones or all, Work every one`() {
        val job = "20_Projects/28_Job"
        val mine = "20_Projects/21_Mine"
        val other = "20_Projects/23_Other"
        val folders = listOf(job)
        assertTrue(Visibility(mode = ContextMode.WORK, workFolders = folders).showsProject(job))
        assertTrue(Visibility(mode = ContextMode.WORK, workFolders = folders, personalProjects = listOf(mine)).showsProject(other))
        assertTrue(Visibility(mode = ContextMode.PERSONAL, workFolders = folders).showsProject(other))
        assertFalse(Visibility(mode = ContextMode.PERSONAL, workFolders = folders).showsProject(job))
        assertTrue(Visibility(mode = ContextMode.PERSONAL, workFolders = folders, personalProjects = listOf(mine)).showsProject(mine))
        assertFalse(Visibility(mode = ContextMode.PERSONAL, workFolders = folders, personalProjects = listOf(mine)).showsProject(other))
        listOf(job, mine, other).forEach { assertFalse(Visibility(mode = ContextMode.OFF, workFolders = folders).showsProject(it)) }
    }
}
