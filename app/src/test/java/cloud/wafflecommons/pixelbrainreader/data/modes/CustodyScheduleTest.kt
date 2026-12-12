package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random

/**
 * The custody calendar. Every other week from one Friday to the next first (12.16): in the fortnight
 * these tests use, the child arrives on Friday 2026-11-06 (week 45) and leaves on Friday 2026-11-13
 * (week 46). Then 13.7's rhythms (A11), several children (A12) and the file a 13.6 device reads.
 */
class CustodyScheduleTest {

    private val custody = CustodySchedule.everyOtherWeek(name = "Kid", arrival = "2026-11-06")
    private val handover = LocalTime.of(18, 0)
    private fun day(month: Int, dayOfMonth: Int, year: Int = 2026) = LocalDate.of(year, month, dayOfMonth)

    /** Home every other week from Friday 2026-11-06. */
    private val elder = CustodyChild.everyOtherWeek(id = "0000000a", name = "Elder", arrival = "2026-11-06")

    /** Home the nights of Friday 13 and Saturday 14 November 2026 (and every other weekend), handed over at 10:00. */
    private val younger = CustodyChild(
        id = "0000000b",
        name = "Younger",
        start = "2026-11-09",
        nights = CustodyPreset.EVERY_OTHER_WEEKEND.nights,
        handover = "10:00"
    )
    private val siblings = CustodySchedule(enabled = true, children = listOf(elder, younger))

    /** The repository's own settings; 13.6 decoded with the same ones. */
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    /** The weekdays of the week from [monday] whose night [child] sleeps at home. */
    private fun homeNights(child: CustodyChild, monday: LocalDate): Set<DayOfWeek> =
        (0L..6L).map { monday.plusDays(it) }.filter { child.sleepsHome(it) }.map { it.dayOfWeek }.toSet()

    @Test
    fun `a day with the child is a day they wake up at home`() {
        assertFalse(custody.withChildOn(day(11, 5)))
        assertFalse("the arrival day doesn't count", custody.withChildOn(day(11, 6)))
        (7..13).forEach { assertTrue("Nov $it", custody.withChildOn(day(11, it))) }
        (14..20).forEach { assertFalse("Nov $it", custody.withChildOn(day(11, it))) }
        assertTrue(custody.withChildOn(day(11, 21)))
    }

    @Test
    fun `the rhythm goes on every other week through a 53-week year`() {
        // Week 53 of 2026 and week 1 of 2027 are both odd; the alternation doesn't care.
        (28..31).forEach { assertFalse("Dec $it", custody.withChildOn(day(12, it))) }
        assertFalse(custody.withChildOn(day(1, 1, 2027)))
        assertTrue(custody.withChildOn(day(1, 2, 2027)))
        (4..8).forEach { assertTrue("Jan $it", custody.withChildOn(day(1, it, 2027))) }
        assertFalse(custody.withChildOn(day(1, 9, 2027)))
    }

    @Test
    fun `on a handover day the evening follows the new week`() {
        assertTrue(custody.withChildAt(day(11, 13).atTime(7, 0), handover))
        assertTrue(custody.withChildAt(day(11, 13).atTime(17, 59), handover))
        assertFalse(custody.withChildAt(day(11, 13).atTime(18, 0), handover))
        assertFalse(custody.withChildAt(day(11, 20).atTime(17, 59), handover))
        assertTrue(custody.withChildAt(day(11, 20).atTime(18, 0), handover))
        assertTrue(custody.withChildAt(day(11, 21).atTime(10, 0), handover))
        assertFalse(custody.withChildAt(day(11, 16).atTime(20, 0), handover))
        assertTrue(custody.withChildAt(day(11, 9).atTime(20, 0), handover))
    }

    @Test
    fun `an exception wins over the rhythm for its whole days, the later start over an earlier one`() {
        val holidays = CustodySchedule.everyOtherWeek(
            name = "Kid",
            arrival = "2026-11-06",
            exceptions = listOf(
                CustodyException("2026-12-19", "2026-12-26", withChild = true, label = "Christmas, first half"),
                CustodyException("2026-12-24", "2026-12-26", withChild = false)
            )
        )
        assertTrue(holidays.withChildOn(day(12, 19)))
        assertTrue(holidays.withChildOn(day(12, 23)))
        assertFalse(holidays.withChildOn(day(12, 25)))
        assertFalse(holidays.withChildOn(day(12, 26)))
        assertFalse("back to the rhythm", holidays.withChildOn(day(12, 27)))
        assertTrue(holidays.withChildAt(day(12, 19).atTime(23, 0), handover))
        assertFalse(holidays.withChildAt(day(12, 24).atTime(8, 0), handover))
    }

    @Test
    fun `off or without a rhythm it is inactive`() {
        assertFalse(custody.copy(enabled = false).isActive)
        assertFalse(CustodySchedule.everyOtherWeek().isActive)
        assertFalse(CustodySchedule.everyOtherWeek().withChildOn(day(11, 9)))
        assertNull(CustodySchedule.everyOtherWeek().children.single().arrivesInWeekOf(day(11, 13)))
        assertFalse(CustodySchedule(enabled = true).isActive)
        assertEquals(CustodySchedule.DEFAULT_NAME, CustodySchedule.everyOtherWeek(name = "  ").label)
        assertEquals(CustodySchedule.DEFAULT_NAME, CustodySchedule().label)
    }

    @Test
    fun `the rhythm is set from this week`() {
        val unset = CustodyChild.everyOtherWeek(id = CustodySchedule.FIRST_CHILD_ID)
        assertEquals("2026-11-06", unset.withThisWeek(day(11, 13), arrives = false).start)
        assertEquals("2026-11-20", unset.withThisWeek(day(11, 18), arrives = true).start)
        val kid = custody.children.single()
        assertEquals(false, kid.arrivesInWeekOf(day(11, 10)))
        assertEquals(true, kid.arrivesInWeekOf(day(11, 16)))
    }

    @Test
    fun `moving the handover day keeps the weeks`() {
        val saturday = custody.children.single().withHandoverDay(SATURDAY)
        assertEquals("2026-11-07", saturday.start)
        assertEquals(SATURDAY, saturday.handoverDayOfWeek)
        val unset = CustodyChild.everyOtherWeek(id = CustodySchedule.FIRST_CHILD_ID).withHandoverDay(WEDNESDAY)
        assertEquals(WEDNESDAY, unset.handoverDayOfWeek)
        assertEquals("", unset.start)
    }

    @Test
    fun `every other week starts this week on the handover day, 7 nights home, then 7 away`() {
        val child = CustodyChild(id = "0000000c").withPreset(CustodyPreset.EVERY_OTHER_WEEK, day(11, 11))
        assertEquals("2026-11-13", child.start)
        (13..19).forEach { assertTrue("Nov $it", child.sleepsHome(day(11, it))) }
        (20..26).forEach { assertFalse("Nov $it", child.sleepsHome(day(11, it))) }
        assertTrue(child.sleepsHome(day(11, 27)))
        assertEquals(CustodyPreset.EVERY_OTHER_WEEK, child.preset)
    }

    @Test
    fun `2-2-3 starts on this week's Monday, Mon Tue home, Wed Thu away, Fri to Sun home, then the mirror week`() {
        val child = CustodyChild(id = "0000000c").withPreset(CustodyPreset.TWO_TWO_THREE, day(11, 11))
        assertEquals("2026-11-09", child.start)
        assertEquals(setOf(MONDAY, TUESDAY, FRIDAY, SATURDAY, SUNDAY), homeNights(child, day(11, 9)))
        assertEquals(setOf(WEDNESDAY, THURSDAY), homeNights(child, day(11, 16)))
        assertEquals(setOf(MONDAY, TUESDAY, FRIDAY, SATURDAY, SUNDAY), homeNights(child, day(11, 23)))
        assertEquals(CustodyPreset.TWO_TWO_THREE, child.preset)
        // The preset already in place stays as it is, whatever week asks.
        assertEquals(child, child.withPreset(CustodyPreset.TWO_TWO_THREE, day(12, 2)))
    }

    @Test
    fun `2-2-5-5 is Mon Tue home, Wed Thu away, Fri to Tue home, Wed to Sun away`() {
        val child = CustodyChild(id = "0000000c").withPreset(CustodyPreset.TWO_TWO_FIVE_FIVE, day(11, 11))
        assertEquals("2026-11-09", child.start)
        assertTrue(child.sleepsHome(day(11, 9)))
        assertTrue(child.sleepsHome(day(11, 10)))
        assertFalse(child.sleepsHome(day(11, 11)))
        assertFalse(child.sleepsHome(day(11, 12)))
        (13..17).forEach { assertTrue("5 nights home, Nov $it", child.sleepsHome(day(11, it))) }
        (18..22).forEach { assertFalse("5 nights away, Nov $it", child.sleepsHome(day(11, it))) }
        assertEquals(setOf(MONDAY, TUESDAY, FRIDAY, SATURDAY, SUNDAY), homeNights(child, day(11, 23)))
        assertEquals(CustodyPreset.TWO_TWO_FIVE_FIVE, child.preset)
    }

    @Test
    fun `every other weekend is the Friday and Saturday nights of the week that starts it`() {
        val child = CustodyChild(id = "0000000c").withPreset(CustodyPreset.EVERY_OTHER_WEEKEND, day(11, 11))
        assertEquals(setOf(FRIDAY, SATURDAY), homeNights(child, day(11, 9)))
        assertEquals(emptySet<DayOfWeek>(), homeNights(child, day(11, 16)))
        assertEquals(setOf(FRIDAY, SATURDAY), homeNights(child, day(11, 23)))
        // So the child wakes up at home on the Saturday and the Sunday.
        assertEquals(listOf(day(11, 14), day(11, 15)), (9..22).map { day(11, it) }.filter { child.homeOn(it) })
    }

    @Test
    fun `a rhythm reads as its preset whatever week it starts on, else as the owner's own`() {
        // 2-2-3 from the mirror week's Monday is still 2-2-3.
        assertEquals(CustodyPreset.TWO_TWO_THREE, CustodyChild(id = "0000000c", start = "2026-11-16", nights = "00110001100111").preset)
        assertNull("a Tuesday start", CustodyChild(id = "0000000c", start = "2026-11-10", nights = CustodyPreset.TWO_TWO_THREE.nights).preset)
        assertNull("a cycle of ten", CustodyChild(id = "0000000c", start = "2026-11-09", nights = "1100111001").preset)
        // Every other week from any day of its cycle: the arrival is its first night home.
        val shifted = CustodyChild(id = "0000000c", start = "2026-11-03", nights = "00011111110000")
        assertEquals(CustodyPreset.EVERY_OTHER_WEEK, shifted.preset)
        assertEquals(day(11, 6), shifted.everyOtherWeekArrival())
        assertEquals(FRIDAY, shifted.handoverDayOfWeek)
        assertEquals(day(11, 13), CustodyChild(id = "0000000c", start = "2026-11-02", nights = "11110000000111").everyOtherWeekArrival())
        listOf("11111100000000", "11101111000000", "111111100000000").forEach {
            assertFalse(it, CustodyChild(id = "0000000c", start = "2026-11-02", nights = it).isEveryOtherWeek)
        }
    }

    @Test
    fun `the cycle runs 7 to 28 days, its nights cut or added away, each one ticked by hand`() {
        val kid = custody.children.single()
        assertEquals("1111111000", kid.withCycleDays(10).nights)
        assertEquals("1111111000000000", kid.withCycleDays(16).nights)
        assertEquals("1111111", kid.withCycleDays(3).nights)
        assertEquals(28, kid.withCycleDays(40).cycleDays)
        assertEquals("11111111000000", kid.withNight(7, home = true).nights)
        assertEquals("01111110000000", kid.withNight(0, home = false).nights)
        assertEquals(kid, kid.withNight(14, home = true))
        // A cycle of ten repeats every ten days, both ways from its start.
        val ten = kid.withCycleDays(10)
        assertEquals(0, ten.cycleDayOf(day(11, 16)))
        assertEquals(9, ten.cycleDayOf(day(11, 5)))
        assertEquals(day(11, 16), ten.cycleStartFor(day(11, 20)))
        assertFalse(ten.isEveryOtherWeek)
    }

    @Test
    fun `a child's own handover time moves the change, the workday's end otherwise`() {
        val noon = custody.children.single().withHandoverTime("12:00")
        assertEquals("12:00", noon.handover)
        assertTrue(noon.homeAt(day(11, 13).atTime(11, 59), handover))
        assertFalse(noon.homeAt(day(11, 13).atTime(12, 0), handover))
        assertTrue("no change that day", noon.homeAt(day(11, 11).atTime(23, 0), handover))
        assertEquals(LocalTime.NOON, noon.handoverTime(handover))
        assertEquals(handover, noon.withHandoverTime("").handoverTime(handover))
        assertEquals(noon, noon.withHandoverTime("noon"))
        assertEquals("09:05", noon.withHandoverTime(" 09:05 ").handover)
    }

    @Test
    fun `with several children, a child is home when any one is`() {
        assertTrue("the elder's week", siblings.withChildOn(day(11, 10)))
        assertTrue("the younger's weekend", siblings.withChildOn(day(11, 14)))
        assertTrue(siblings.withChildOn(day(11, 15)))
        assertFalse(siblings.withChildOn(day(11, 16)))
        // The younger goes back at 10:00 on Sunday; the elder left on Friday at the workday's end.
        assertTrue(siblings.withChildAt(day(11, 15).atTime(9, 59), handover))
        assertFalse(siblings.withChildAt(day(11, 15).atTime(10, 0), handover))
        assertTrue(siblings.withChildAt(day(11, 13).atTime(19, 0), handover))
    }

    @Test
    fun `each child answers for itself, by its neutral id in any case`() {
        assertEquals(false, siblings.childHomeOn("0000000a", day(11, 14)))
        assertEquals(true, siblings.childHomeOn("0000000B", day(11, 14)))
        assertNull(siblings.childHomeOn("ffffffff", day(11, 14)))
        val unsetYounger = siblings.updateChild("0000000b") { it.copy(start = "") }
        assertNull(unsetYounger.childHomeOn("0000000b", day(11, 14)))
        assertFalse("a child without a rhythm counts for nobody", unsetYounger.withChildOn(day(11, 14)))
    }

    @Test
    fun `each child's handover is a change, at its own time`() {
        assertEquals(listOf(day(11, 13).atTime(10, 0), day(11, 13).atTime(18, 0)), siblings.handoversOn(day(11, 13), handover).sorted())
        assertEquals(listOf(day(11, 15).atTime(10, 0)), siblings.handoversOn(day(11, 15), handover))
        assertEquals(emptyList<LocalDateTime>(), siblings.handoversOn(day(11, 11), handover))
    }

    @Test
    fun `the screens name the children home, else any child`() {
        assertEquals("a child", siblings.label)
        assertEquals("any child", siblings.withoutLabel)
        assertEquals("Younger", siblings.labelAt(day(11, 14).atTime(12, 0), handover))
        assertEquals("Elder", siblings.labelAt(day(11, 10).atTime(20, 0), handover))
        assertEquals("any child", siblings.labelAt(day(11, 18).atTime(20, 0), handover))
        val together = siblings.updateChild("0000000b") { it.withException(CustodyException("2026-11-21", "2026-11-21", withChild = true)) }
        assertEquals("Elder and Younger", together.labelAt(day(11, 21).atTime(12, 0), handover))
        assertEquals("A, B and C", CustodySchedule.names(listOf("A", "B", "C")))
        // One child with a rhythm is named, whatever the other.
        val one = siblings.updateChild("0000000b") { it.copy(start = "") }
        assertEquals("Elder", one.label)
        assertEquals("Elder", one.withoutLabel)
    }

    @Test
    fun `children come and go, the first one's id fixed, the others neutral`() {
        val on = CustodySchedule().switchedTo(true)
        assertTrue(on.enabled)
        assertEquals(listOf(CustodySchedule.FIRST_CHILD_ID), on.children.map { it.id })
        assertEquals(on.children, on.switchedTo(false).children)
        val two = on.withNewChild("Younger", Random(7))
        val second = two.children[1]
        assertTrue(second.id, Regex("[0-9a-f]{8}").matches(second.id))
        assertNotEquals(CustodySchedule.FIRST_CHILD_ID, second.id)
        assertEquals("Younger", second.name)
        // The same name gets another id: an id never comes from a name.
        assertNotEquals(second.id, two.withNewChild("Younger", Random(8)).children[2].id)
        assertEquals(listOf(CustodySchedule.FIRST_CHILD_ID), two.withoutChild(second.id.uppercase()).children.map { it.id })
        assertEquals("the last child stays", on, on.withoutChild(CustodySchedule.FIRST_CHILD_ID))
    }

    @Test
    fun `a fresh id is 8 lowercase hex digits that no child has`() {
        (1..200).map { CustodyIds.next(emptyList(), Random(it)) }.forEach { assertTrue(it, Regex("[0-9a-f]{8}").matches(it)) }
        val taken = CustodyIds.next(emptyList(), Random(42))
        assertNotEquals(taken, CustodyIds.next(listOf(taken.uppercase()), Random(42)))
    }

    @Test
    fun `a modes file written before the calendar still loads, and the calendar round-trips`() {
        val old = """{"workFolders":["Work"],"scheduleEnabled":true,"outsideHoursMode":"PERSONAL"}"""
        val config = json.decodeFromString(ModesConfig.serializer(), old)
        assertFalse(config.custody.isActive)
        assertEquals(emptyList<CustodyChild>(), config.custody.children)
        assertEquals(ContextMode.OFF, config.withChildMode)
        assertEquals(emptyList<String>(), config.personalProjects)
        val full = config.copy(custody = siblings, personalProjects = listOf("20_Projects/21_A"))
        assertEquals(full, json.decodeFromString(ModesConfig.serializer(), json.encodeToString(ModesConfig.serializer(), full)))
    }

    @Test
    fun `a 13_6 file reads as one child every other week, the same at every read`() {
        val written = """{"scheduleEnabled":true,"custody":{"enabled":true,"name":"Kid","handoverDay":5,"arrival":"2026-11-06",""" +
            """"exceptions":[{"start":"2026-12-19","end":"2026-12-26","withChild":true,"label":"Holidays"}]}}"""
        val config = json.decodeFromString(ModesConfig.serializer(), written)
        val child = config.custody.children.single()
        assertEquals(CustodySchedule.FIRST_CHILD_ID, child.id)
        assertEquals("Kid", child.name)
        assertEquals("2026-11-06", child.start)
        assertEquals(CustodyPreset.EVERY_OTHER_WEEK, child.preset)
        assertEquals("", child.handover)
        assertEquals(listOf(CustodyException("2026-12-19", "2026-12-26", withChild = true, label = "Holidays")), child.exceptions)
        assertTrue(config.custody.isActive)
        assertEquals("the repository compares two reads", config, json.decodeFromString(ModesConfig.serializer(), written))
        // Not set yet in 13.6: one child, the handover day kept.
        val unset = json.decodeFromString(ModesConfig.serializer(), """{"custody":{"enabled":true,"handoverDay":3}}""").custody
        assertFalse(unset.isActive)
        assertEquals(WEDNESDAY, unset.children.single().handoverDayOfWeek)
    }

    @Test
    fun `13_7 writes the first child where 13_6 reads it`() {
        val text = json.encodeToString(ModesConfig.serializer(), ModesConfig(custody = siblings))
        val written = Json.parseToJsonElement(text).jsonObject.getValue("custody").jsonObject
        assertEquals(2, written.getValue("children").jsonArray.size)
        assertEquals("Elder", written.getValue("name").jsonPrimitive.content)
        assertEquals("2026-11-06", written.getValue("arrival").jsonPrimitive.content)
        assertEquals(5, written.getValue("handoverDay").jsonPrimitive.int)
        val old = json.decodeFromString(Modes136.serializer(), text).custody
        assertEquals(Custody136(enabled = true, name = "Elder", handoverDay = 5, arrival = "2026-11-06"), old)
        (0L..90L).map { day(11, 1).plusDays(it) }.forEach { assertEquals("$it", elder.homeOn(it), old.withChildOn(it)) }
    }

    @Test
    fun `any rhythm but every other week leaves 13_6's arrival blank, so it reads custody as not set`() {
        fun readBy136(child: CustodyChild): Custody136 = json.decodeFromString(
            Modes136.serializer(),
            json.encodeToString(ModesConfig.serializer(), ModesConfig(custody = CustodySchedule(enabled = true, children = listOf(child))))
        ).custody
        val twoTwoThree = readBy136(CustodyChild(id = "0000000c", name = "Kid", start = "2026-11-09", nights = CustodyPreset.TWO_TWO_THREE.nights))
        assertEquals("", twoTwoThree.arrival)
        assertTrue(twoTwoThree.enabled)
        assertFalse(twoTwoThree.isActive)
        // Every other week from another day of its cycle: 13.6 gets the arrival, so the same weeks.
        val shifted = CustodyChild(id = "0000000c", start = "2026-11-03", nights = "00011111110000")
        val read = readBy136(shifted)
        assertEquals("2026-11-06", read.arrival)
        (0L..90L).map { day(11, 1).plusDays(it) }.forEach { assertEquals("$it", shifted.homeOn(it), read.withChildOn(it)) }
    }

    @Test
    fun `a hand-edited file's blank or repeated ids are repaired the same way at every read`() {
        val written = """{"custody":{"enabled":true,"children":[{"id":"","start":"2026-11-06"},{"id":"0000000A"},{"id":"0000000a"}]}}"""
        val read = json.decodeFromString(ModesConfig.serializer(), written).custody
        assertEquals(listOf("00000001", "0000000a", "00000002"), read.children.map { it.id })
        assertEquals(read, json.decodeFromString(ModesConfig.serializer(), written).custody)
    }
}
