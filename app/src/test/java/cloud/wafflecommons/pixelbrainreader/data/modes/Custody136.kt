package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * The custody calendar as 13.6 had it (12.16 to 13.6), copied here as the tests' oracle: 13.7's
 * rhythms must give its answers on an every-other-week rhythm, and a 13.6 device must keep reading
 * the file 13.7 writes. Never change it to make a test pass: it is what an older device runs.
 */

/** 13.6's `CustodySchedule`: one child, every other week from [arrival], a handover day it arrives. */
@Serializable
internal data class Custody136(
    val enabled: Boolean = false,
    val name: String = "",
    val handoverDay: Int = DayOfWeek.FRIDAY.value,
    val arrival: String = "",
    val exceptions: List<CustodyException> = emptyList()
) {
    fun arrivalDate(): LocalDate? = runCatching { LocalDate.parse(arrival) }.getOrNull()

    val isActive: Boolean get() = enabled && arrivalDate() != null

    val handoverDayOfWeek: DayOfWeek
        get() = arrivalDate()?.dayOfWeek ?: DayOfWeek.of(handoverDay.coerceIn(1, 7))

    fun exceptionOn(date: LocalDate): CustodyException? =
        exceptions.filter { it.contains(date) }.maxByOrNull { it.start }

    private fun cycleDay(date: LocalDate): Long? =
        arrivalDate()?.let { ChronoUnit.DAYS.between(it, date).mod(CYCLE_DAYS) }

    fun withChildOn(date: LocalDate): Boolean {
        exceptionOn(date)?.let { return it.withChild }
        val day = cycleDay(date) ?: return false
        return day in 1..WEEK
    }

    fun withChildAt(moment: LocalDateTime, handover: LocalTime): Boolean {
        val date = moment.toLocalDate()
        exceptionOn(date)?.let { return it.withChild }
        val day = cycleDay(date) ?: return false
        val handedOver = !moment.toLocalTime().isBefore(handover)
        return when (day) {
            0L -> handedOver
            WEEK -> !handedOver
            else -> day in 1 until WEEK
        }
    }

    private companion object {
        const val WEEK = 7L
        const val CYCLE_DAYS = 14L
    }
}

/** What a 13.6 device decodes of `context_modes.json`: the rest of the file doesn't matter here. */
@Serializable
internal data class Modes136(val custody: Custody136 = Custody136())

/** 13.6's resolver, with its custody calendar passed beside the config (whose own custody it ignores). */
internal object Resolver136 {

    private fun childHome(config: ModesConfig, custody: Custody136, moment: LocalDateTime): Boolean? =
        custody.takeIf { it.isActive }?.withChildAt(moment, config.endTime())

    fun resolve(config: ModesConfig, custody: Custody136, override: ModeOverride?, now: LocalDateTime, zone: ZoneId): ResolvedMode {
        val leave = ModeResolver.activeLeave(config, now.toLocalDate())
        val withChild = childHome(config, custody, now)
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
        if (override != null && override.untilMillis > nowMillis) {
            return ResolvedMode(override.mode, ModeSource.MANUAL, leave, withChild)
        }
        if (leave != null) {
            return ResolvedMode(withChild?.let { offHoursMode(config, it) } ?: ContextMode.OFF, ModeSource.LEAVE, leave, withChild)
        }
        if (!config.scheduleEnabled) return ResolvedMode(ContextMode.WORK, ModeSource.DEFAULT, withChild = withChild)
        val mode = if (ModeResolver.inWorkHours(config, now)) {
            ContextMode.WORK
        } else {
            childHome(config, custody, now)?.let { offHoursMode(config, it) } ?: config.outsideHoursMode
        }
        return ResolvedMode(mode, ModeSource.SCHEDULE, withChild = withChild)
    }

    private fun offHoursMode(config: ModesConfig, withChild: Boolean): ContextMode =
        if (withChild) config.withChildMode else config.outsideHoursMode

    fun nextBoundary(config: ModesConfig, custody: Custody136, now: LocalDateTime): LocalDateTime? {
        if (!config.scheduleEnabled) return null
        val handoverDay = custody.takeIf { it.isActive }?.handoverDayOfWeek
        for (offset in 0..7L) {
            val day = now.toLocalDate().plusDays(offset)
            val moments = buildList {
                if (DayOfWeek.from(day).value in config.workDays) {
                    add(day.atTime(config.startTime()))
                    add(day.atTime(config.endTime()))
                }
                if (day.dayOfWeek == handoverDay) add(day.atTime(config.endTime()))
            }
            moments.filter { it.isAfter(now) }.minOrNull()?.let { return it }
        }
        return null
    }

    fun nextChange(config: ModesConfig, custody: Custody136, override: ModeOverride?, now: LocalDateTime, zone: ZoneId): LocalDateTime? {
        val today = now.toLocalDate()
        val active = custody.takeIf { it.isActive }
        val candidates = buildList {
            nextBoundary(config, custody, now)?.let(::add)
            override?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.untilMillis), zone) }?.let(::add)
            val ranges = config.leavePeriods.map { it.start to it.end } + active?.exceptions.orEmpty().map { it.start to it.end }
            ranges.flatMap { (start, end) -> dayEdges(start, end) }
                .filter { it.isAfter(today) }
                .minOrNull()
                ?.let { add(it.atStartOfDay()) }
            if (!config.scheduleEnabled && active != null) {
                (0..7L).map { today.plusDays(it) }
                    .filter { it.dayOfWeek == active.handoverDayOfWeek && ModeResolver.activeLeave(config, it) != null }
                    .map { it.atTime(config.endTime()) }
                    .firstOrNull { it.isAfter(now) }
                    ?.let(::add)
            }
        }
        return candidates.filter { it.isAfter(now) }.minOrNull()
    }

    private fun dayEdges(start: String, end: String): List<LocalDate> = listOfNotNull(
        runCatching { LocalDate.parse(start) }.getOrNull(),
        runCatching { LocalDate.parse(end).plusDays(1) }.getOrNull()
    )
}

/** 13.6's habit "Days" check: it knows WITH and WITHOUT, and reads anything else as any day. */
internal fun matchesCustody136(choice: String, custody: Custody136?, date: LocalDate): Boolean {
    if (custody == null || !custody.isActive) return true
    return when (choice.trim().uppercase()) {
        "WITH" -> custody.withChildOn(date)
        "WITHOUT" -> !custody.withChildOn(date)
        else -> true
    }
}
