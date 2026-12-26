package cloud.wafflecommons.pixelbrainreader.domain.lifeos

import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.Custody136
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyException
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyPreset
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import cloud.wafflecommons.pixelbrainreader.data.modes.matchesCustody136
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * A habit's custody "Days" choice on top of its schedule. The child is home Nov 7–13 and Nov 21–27,
 * 2026. 13.7: several children, and a habit kept to one of them (`CHILD:<id>`).
 */
class HabitSchedulerCustodyTest {

    private val custody = CustodySchedule.everyOtherWeek(name = "Kid", arrival = "2026-11-06")

    /** The elder wakes up at home Nov 7–13 (every other week); the younger on Saturday 14 and Sunday 15 (every other weekend). */
    private val siblings = CustodySchedule(
        enabled = true,
        children = listOf(
            CustodyChild.everyOtherWeek(id = "0000000a", name = "Elder", arrival = "2026-11-06"),
            CustodyChild(id = "0000000b", name = "Younger", start = "2026-11-09", nights = CustodyPreset.EVERY_OTHER_WEEKEND.nights)
        )
    )
    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth)
    private fun habit(custody: String, frequency: List<String> = emptyList(), mode: String = "WEEKLY") =
        HabitConfig(id = "h", title = "Habit", frequency = frequency, scheduleMode = mode, custody = custody)

    @Test
    fun `a weekend habit kept to the weeks without the child`() {
        val weekends = habit(HabitScheduler.WITHOUT_CHILD, listOf("SAT", "SUN"))
        assertTrue(HabitScheduler.isScheduledOn(weekends, day(11, 14), null, custody))
        assertTrue(HabitScheduler.isScheduledOn(weekends, day(11, 15), null, custody))
        assertFalse(HabitScheduler.isScheduledOn(weekends, day(11, 21), null, custody))
        assertFalse(HabitScheduler.isScheduledOn(weekends, day(11, 16), null, custody))
    }

    @Test
    fun `an every-day habit kept to the days with the child`() {
        val play = habit(HabitScheduler.WITH_CHILD)
        assertTrue(HabitScheduler.isScheduledOn(play, day(11, 13), null, custody))
        assertFalse(HabitScheduler.isScheduledOn(play, day(11, 20), null, custody))
        assertTrue(HabitScheduler.isScheduledOn(play, day(11, 21), null, custody))
    }

    @Test
    fun `exceptions count, and an interval habit waits for a matching day`() {
        val holidays = CustodySchedule.everyOtherWeek(
            name = "Kid",
            arrival = "2026-11-06",
            exceptions = listOf(CustodyException("2026-12-19", "2026-12-26", withChild = true))
        )
        assertTrue(HabitScheduler.isScheduledOn(habit(HabitScheduler.WITH_CHILD), day(12, 26), null, holidays))
        val interval = habit(HabitScheduler.WITH_CHILD, mode = "INTERVAL").copy(intervalCount = 2, intervalUnit = "DAY")
        assertFalse(HabitScheduler.isScheduledOn(interval, day(11, 18), day(11, 16), custody))
        assertTrue(HabitScheduler.isScheduledOn(interval, day(11, 23), day(11, 16), custody))
        // Done that day: it stays on the list, on a day the choice allows.
        assertTrue(HabitScheduler.isScheduledOn(interval, day(11, 23), day(11, 23), custody))
        assertFalse(HabitScheduler.isScheduledOn(interval, day(11, 18), day(11, 18), custody))
    }

    @Test
    fun `without the calendar the choice is ignored`() {
        val play = habit(HabitScheduler.WITH_CHILD)
        assertTrue(HabitScheduler.isScheduledOn(play, day(11, 20), null, null))
        assertTrue(HabitScheduler.isScheduledOn(play, day(11, 20), null, custody.copy(enabled = false)))
        assertTrue(HabitScheduler.isScheduledOn(habit(""), day(11, 20), null, custody))
    }

    @Test
    fun `with several children, WITH is any child home, WITHOUT none, and a child's own days its own`() {
        val any = habit(HabitScheduler.WITH_CHILD)
        val none = habit(HabitScheduler.WITHOUT_CHILD)
        val younger = habit(HabitScheduler.childChoice("0000000b"))
        // The 10th: the elder alone. The 14th: the younger alone. The 17th: nobody.
        assertTrue(HabitScheduler.isScheduledOn(any, day(11, 10), null, siblings))
        assertTrue(HabitScheduler.isScheduledOn(any, day(11, 14), null, siblings))
        assertFalse(HabitScheduler.isScheduledOn(any, day(11, 17), null, siblings))
        assertFalse(HabitScheduler.isScheduledOn(none, day(11, 10), null, siblings))
        assertFalse(HabitScheduler.isScheduledOn(none, day(11, 14), null, siblings))
        assertTrue(HabitScheduler.isScheduledOn(none, day(11, 17), null, siblings))
        assertFalse(HabitScheduler.isScheduledOn(younger, day(11, 10), null, siblings))
        assertTrue(HabitScheduler.isScheduledOn(younger, day(11, 14), null, siblings))
        // Read in any case: a 13.6 editor upper-cases the choice it saves.
        assertTrue(HabitScheduler.isScheduledOn(habit("CHILD:0000000B"), day(11, 14), null, siblings))
        assertFalse(HabitScheduler.isScheduledOn(habit("child:0000000b"), day(11, 17), null, siblings))
    }

    @Test
    fun `a gone child or an unknown choice reads as any day, as 13_6 reads a child's own days`() {
        val older = Custody136(enabled = true, name = "Kid", arrival = "2026-11-06")
        (9..22).map { day(11, it) }.forEach { date ->
            assertTrue("$date", HabitScheduler.isScheduledOn(habit("CHILD:ffffffff"), date, null, siblings))
            assertTrue("$date", HabitScheduler.isScheduledOn(habit("SOMETIMES"), date, null, siblings))
            assertTrue("$date", HabitScheduler.isScheduledOn(habit("CHILD:0000000b"), date, null, siblings.copy(enabled = false)))
            // A 13.6 device knows WITH and WITHOUT only.
            assertTrue("$date", matchesCustody136("CHILD:0000000B", older, date))
            assertEquals("$date", HabitScheduler.isScheduledOn(habit("WITH"), date, null, custody), matchesCustody136("WITH", older, date))
        }
    }

    @Test
    fun `the editor offers each child when there are several, and reads as before with one`() {
        assertEquals(listOf("" to "Any day", "WITH" to "With Kid", "WITHOUT" to "Without Kid"), HabitScheduler.daysChoices(custody))
        assertEquals(
            listOf(
                "" to "Any day",
                "WITH" to "With a child",
                "WITHOUT" to "Without any child",
                "CHILD:0000000a" to "With Elder",
                "CHILD:0000000b" to "With Younger"
            ),
            HabitScheduler.daysChoices(siblings)
        )
        assertEquals("CHILD:0000000b", HabitScheduler.shownDaysChoice("child:0000000B", siblings))
        assertEquals("WITH", HabitScheduler.shownDaysChoice("with", siblings))
        assertEquals("", HabitScheduler.shownDaysChoice("CHILD:ffffffff", siblings))
        assertEquals("", HabitScheduler.shownDaysChoice("SOMETIMES", siblings))
        // One child left: a habit kept to it shows as "With <name>".
        val one = siblings.withoutChild("0000000a")
        assertEquals("WITH", HabitScheduler.shownDaysChoice("CHILD:0000000b", one))
        assertEquals(listOf("" to "Any day", "WITH" to "With Younger", "WITHOUT" to "Without Younger"), HabitScheduler.daysChoices(one))
    }

    @Test
    fun `the card names the days`() {
        assertEquals("SAT, SUN · without Kid", HabitScheduler.describe(habit(HabitScheduler.WITHOUT_CHILD, listOf("SAT", "SUN")), custody))
        assertEquals("Every day", HabitScheduler.describe(habit(HabitScheduler.WITH_CHILD), null))
        assertEquals("Every day", HabitScheduler.describe(habit(HabitScheduler.WITH_CHILD), custody.copy(enabled = false)))
        assertEquals("Every day · with a child", HabitScheduler.describe(habit(HabitScheduler.WITH_CHILD), siblings))
        assertEquals("Every day · without any child", HabitScheduler.describe(habit(HabitScheduler.WITHOUT_CHILD), siblings))
        assertEquals("Every day · with Younger", HabitScheduler.describe(habit("CHILD:0000000b"), siblings))
        assertEquals("Every day", HabitScheduler.describe(habit("CHILD:ffffffff"), siblings))
    }

    @Test
    fun `the vault file keeps the choice and older files read as any day`() {
        val gson = Gson()
        val dto = HabitRepository.HabitConfigDto(id = "h", title = "Habit", custody = "WITH")
        val json = gson.toJson(dto)
        assertTrue(json.contains("\"custody\":\"WITH\""))
        assertFalse(gson.toJson(dto.copy(custody = null)).contains("custody"))
        assertNull(gson.fromJson("""{"id":"h","title":"Habit"}""", HabitRepository.HabitConfigDto::class.java).custody)
        val child = gson.toJson(dto.copy(custody = "CHILD:0000000b"))
        assertEquals("CHILD:0000000b", gson.fromJson(child, HabitRepository.HabitConfigDto::class.java).custody)
    }
}
