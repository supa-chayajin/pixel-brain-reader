package cloud.wafflecommons.pixelbrainreader.data.modes

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * 13.7's rhythms (a cycle of nights, A11) on today's every-other-week rhythm give exactly 13.6's
 * answers ([Custody136], [Resolver136]): for habits, for the modes, for the next schedule change
 * and the next moment the widgets look again — every day of three years, at the moments that
 * matter, with exceptions and leaves, from arrivals on different weekdays.
 */
class CustodyRhythmEquivalenceTest {

    private val zone = ZoneOffset.UTC
    private val first = LocalDate.of(2025, 1, 1)
    private val last = LocalDate.of(2027, 12, 31)

    /** A Friday, a Wednesday and a Sunday the child arrives. */
    private val arrivals = listOf("2026-11-06", "2025-03-05", "2027-01-03")

    private val exceptionSets = listOf(
        emptyList(),
        listOf(
            CustodyException("2026-12-19", "2026-12-26", withChild = true, label = "Holidays, first half"),
            CustodyException("2026-12-24", "2026-12-26", withChild = false),
            CustodyException("2027-07-01", "2027-07-31", withChild = false),
            CustodyException("2025-08-10", "2025-08-12", withChild = true)
        )
    )

    private val weekdays = ModesConfig(
        scheduleEnabled = true,
        workDays = listOf(1, 2, 3, 4, 5),
        workStart = "08:00",
        workEnd = "18:00",
        outsideHoursMode = ContextMode.PERSONAL,
        withChildMode = ContextMode.OFF
    )

    /** A Friday arrival's handovers fall on a day off here. */
    private val fourDays = weekdays.copy(workDays = listOf(1, 2, 3, 4), workStart = "09:00", workEnd = "16:30")

    /** No schedule: the custody calendar only speaks during a leave. */
    private val noSchedule = ModesConfig(
        outsideHoursMode = ContextMode.PERSONAL,
        withChildMode = ContextMode.OFF,
        leavePeriods = listOf(LeavePeriod("2026-12-21", "2027-01-03", "Christmas"), LeavePeriod("2025-04-14", "2025-05-02"))
    )

    private fun days(): Sequence<LocalDate> = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }

    /** Midnight, the morning, around the handover time, the end of the day. */
    private fun moments(handover: LocalTime): List<LocalTime> =
        listOf(LocalTime.MIDNIGHT, LocalTime.of(7, 30), handover.minusMinutes(1), handover, handover.plusMinutes(1), LocalTime.of(23, 59))

    @Test
    fun `habits and modes read every other week as 13_6 did`() {
        val handovers = listOf(LocalTime.of(18, 0), LocalTime.of(16, 30))
        for (arrival in arrivals) for (exceptions in exceptionSets) {
            val old = Custody136(enabled = true, name = "Kid", arrival = arrival, exceptions = exceptions)
            val new = CustodySchedule.everyOtherWeek(name = "Kid", arrival = arrival, exceptions = exceptions)
            days().forEach { date ->
                assertEquals("wakes up at home, $arrival, $date", old.withChildOn(date), new.withChildOn(date))
                handovers.forEach { handover ->
                    moments(handover).forEach { time ->
                        val moment = date.atTime(time)
                        assertEquals("home, $arrival, $moment", old.withChildAt(moment, handover), new.withChildAt(moment, handover))
                    }
                }
            }
        }
    }

    @Test
    fun `the resolver, its boundaries and the next changes are 13_6's`() {
        val arrivalsHere = arrivals.take(2)
        for (arrival in arrivalsHere) for (exceptions in exceptionSets) for (base in listOf(weekdays, fourDays, noSchedule)) {
            val old = Custody136(enabled = true, name = "Kid", arrival = arrival, exceptions = exceptions)
            val config = base.copy(custody = CustodySchedule.everyOtherWeek(name = "Kid", arrival = arrival, exceptions = exceptions))
            val times = listOf(LocalTime.of(7, 59), config.endTime(), LocalTime.of(22, 0))
            days().forEach { date ->
                times.forEach { time ->
                    val now = date.atTime(time)
                    val where = "$arrival, ${base.workDays}, schedule ${base.scheduleEnabled}, $now"
                    assertEquals("resolve, $where", Resolver136.resolve(base, old, null, now, zone), ModeResolver.resolve(config, null, now, zone))
                    assertEquals("next boundary, $where", Resolver136.nextBoundary(base, old, now), ModeResolver.nextBoundary(config, now))
                    assertEquals("next change, $where", Resolver136.nextChange(base, old, null, now, zone), ModeResolver.nextChange(config, null, now, zone))
                }
            }
        }
    }

    @Test
    fun `a manual choice ends where 13_6 ended it`() {
        val arrival = arrivals.first()
        val old = Custody136(enabled = true, arrival = arrival)
        val config = fourDays.copy(custody = CustodySchedule.everyOtherWeek(arrival = arrival))
        days().take(60).forEach { date ->
            listOf(LocalTime.of(10, 0), LocalTime.of(20, 0)).forEach { time ->
                val now = date.atTime(time)
                val midnight = date.plusDays(1).atStartOfDay()
                val oldBoundary = Resolver136.nextBoundary(fourDays, old, now)
                val oldUntil = if (oldBoundary != null && oldBoundary.isBefore(midnight)) oldBoundary else midnight
                assertEquals("override until, $now", oldUntil, ModeResolver.overrideUntil(config, now))
            }
        }
    }

    @Test
    fun `a calendar switched off or never set changes nothing, as in 13_6`() {
        val unset = Custody136(enabled = true)
        val off = Custody136(enabled = false, arrival = arrivals.first())
        listOf(
            unset to CustodySchedule.everyOtherWeek(),
            off to CustodySchedule.everyOtherWeek(arrival = arrivals.first(), enabled = false),
            Custody136() to CustodySchedule()
        ).forEach { (old, new) ->
            val config = weekdays.copy(custody = new)
            days().take(30).forEach { date ->
                val now: LocalDateTime = date.atTime(19, 0)
                assertEquals(old.isActive, new.isActive)
                assertEquals(Resolver136.resolve(weekdays, old, null, now, zone), ModeResolver.resolve(config, null, now, zone))
                assertEquals(Resolver136.nextBoundary(weekdays, old, now), ModeResolver.nextBoundary(config, now))
            }
        }
    }
}
