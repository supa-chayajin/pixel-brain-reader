package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** A stretch of whole days (both ends included) that leaves the rhythm: school holidays, a swapped weekend. */
@Serializable
data class CustodyException(val start: String, val end: String, val withChild: Boolean, val label: String = "") {
    fun contains(date: LocalDate): Boolean = runCatching {
        !date.isBefore(LocalDate.parse(start)) && !date.isAfter(LocalDate.parse(end))
    }.getOrDefault(false)
}

/**
 * The rhythms the custody page offers (13.7, A11). Each is 14 nights (`1` = the child sleeps at
 * home) from a start it picks: every other week from the handover day the child arrives, the
 * others from the Monday of the week that begins "on". Only the nights are kept: the owner can
 * change any of them afterwards.
 */
enum class CustodyPreset(val label: String, val nights: String) {
    /** From the handover day the child arrives: 7 nights home, then 7 away. */
    EVERY_OTHER_WEEK("Every other week", "11111110000000"),

    /** Mon Tue home, Wed Thu away, Fri Sat Sun home; then the mirror week (Wed Thu home only). */
    TWO_TWO_THREE("2-2-3", "11001110011000"),

    /** Mon Tue home, Wed Thu away, Fri to Tue home (5 nights), Wed to Sun away (5 nights). */
    TWO_TWO_FIVE_FIVE("2-2-5-5", "11001111100000"),

    /** Only the "on" week's Friday and Saturday nights. */
    EVERY_OTHER_WEEKEND("Every other weekend", "00001100000000");

    /** Whether it starts on a Monday (every preset but every other week, which starts on its handover day). */
    val startsOnMonday: Boolean get() = this != EVERY_OTHER_WEEK
}

/**
 * One child of the custody calendar (13.7, A11 and A12): a rhythm of 7 to 28 nights from [start],
 * a handover time and the days that leave the rhythm. [name] is typed by the owner and kept in the
 * vault, never in this repository; [id] is neutral (8 lowercase hex digits, never derived from the
 * name), so a habit kept to this child (`CHILD:<id>`) says nothing about who it is.
 *
 * One rule, read two ways: a night is ticked when the child sleeps at home.
 * - [homeOn], for habits: the child wakes up at home on a day, so the night before was ticked (the
 *   departure day counts, the arrival day doesn't).
 * - [homeAt], for the modes: before the handover time the night before still holds; from it on,
 *   the coming night does. On a day whose night doesn't change, the time doesn't matter.
 *
 * An [exceptions] range overrides both for its whole days; when two overlap, the later start wins.
 */
@Serializable
data class CustodyChild(
    val id: String = "",
    val name: String = "",
    /** The cycle's first day (ISO date); blank until the owner sets the rhythm. */
    val start: String = "",
    /** One mark per day of the cycle (7 to 28 days) from [start]: `1` when the child sleeps at home that night. */
    val nights: String = CustodyPreset.EVERY_OTHER_WEEK.nights,
    /** When a handover happens: "HH:mm", or blank for the workday's end. */
    val handover: String = "",
    /** ISO day of week (5 = Friday) of an every-other-week handover, kept while no rhythm is set. */
    val handoverDay: Int = DayOfWeek.FRIDAY.value,
    val exceptions: List<CustodyException> = emptyList()
) {
    fun startDate(): LocalDate? = runCatching { LocalDate.parse(start) }.getOrNull()

    /** Its rhythm is set (it has a start): the only state in which this child counts. */
    val isSet: Boolean get() = startDate() != null

    /** How the screens call this child: "With <label>". */
    val label: String get() = name.trim().ifEmpty { CustodySchedule.DEFAULT_NAME }

    /** The cycle's length: [nights] cut to 28 days, a shorter one counting its missing nights as away. */
    val cycleDays: Int get() = nights.length.coerceIn(MIN_CYCLE_DAYS, MAX_CYCLE_DAYS)

    /** Whether the night of cycle day [index] is at home. */
    fun nightHome(index: Int): Boolean = index in 0 until cycleDays && nights.getOrNull(index) == '1'

    /** The day of the cycle [date] falls on, 0 until [cycleDays] (the rhythm repeats both ways); null without a rhythm. */
    fun cycleDayOf(date: LocalDate): Int? =
        startDate()?.let { ChronoUnit.DAYS.between(it, date).mod(cycleDays.toLong()).toInt() }

    /** The first day of the cycle [date] falls in; null without a rhythm. */
    fun cycleStartFor(date: LocalDate): LocalDate? = cycleDayOf(date)?.let { date.minusDays(it.toLong()) }

    /** Whether the child sleeps at home the night that starts on [date]; false without a rhythm. */
    fun sleepsHome(date: LocalDate): Boolean = cycleDayOf(date)?.let(::nightHome) ?: false

    fun exceptionOn(date: LocalDate): CustodyException? =
        exceptions.filter { it.contains(date) }.maxByOrNull { it.start }

    /** Whether the child wakes up at home on [date] (habits): the night before was at home. */
    fun homeOn(date: LocalDate): Boolean {
        exceptionOn(date)?.let { return it.withChild }
        return sleepsHome(date.minusDays(1))
    }

    /** The handover time: this child's own, else [workEnd]. */
    fun handoverTime(workEnd: LocalTime): LocalTime =
        handover.trim().takeIf { it.isNotEmpty() }?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: workEnd

    /** Whether the child is home at [moment] (modes): the night before until the handover time, then the coming night. */
    fun homeAt(moment: LocalDateTime, workEnd: LocalTime): Boolean {
        val date = moment.toLocalDate()
        exceptionOn(date)?.let { return it.withChild }
        val handedOver = !moment.toLocalTime().isBefore(handoverTime(workEnd))
        return sleepsHome(if (handedOver) date else date.minusDays(1))
    }

    /** Whether [date] is a handover day: its night differs from the night before (exceptions aside, as their edges are midnights). */
    fun handsOverOn(date: LocalDate): Boolean = isSet && sleepsHome(date) != sleepsHome(date.minusDays(1))

    /**
     * The cycle day the run of home nights starts on when the rhythm is exactly every other week:
     * 14 days, 7 nights home in a row (round the cycle's end too). Null for any other rhythm.
     */
    private fun everyOtherWeekRun(): Int? {
        if (nights.length != EVERY_OTHER_WEEK_DAYS) return null
        val home = (0 until EVERY_OTHER_WEEK_DAYS).map { nightHome(it) }
        if (home.count { it } != WEEK_DAYS) return null
        val starts = home.indices.filter { home[it] && !home[(it + EVERY_OTHER_WEEK_DAYS - 1) % EVERY_OTHER_WEEK_DAYS] }
        return starts.singleOrNull()
    }

    /** The rhythm is every other week (whatever its start): the "This week" shortcut and a 13.6 device read it. */
    val isEveryOtherWeek: Boolean get() = everyOtherWeekRun() != null

    /** An every-other-week rhythm's arrival: the first night of its run of 7. Null for any other rhythm, or without a start. */
    fun everyOtherWeekArrival(): LocalDate? {
        val run = everyOtherWeekRun() ?: return null
        return startDate()?.plusDays(run.toLong())
    }

    /** The preset these nights are, from this start (a Monday preset's other week "on" too); null for the owner's own. */
    val preset: CustodyPreset?
        get() = when {
            isEveryOtherWeek -> CustodyPreset.EVERY_OTHER_WEEK
            startDate()?.dayOfWeek != DayOfWeek.MONDAY -> null
            else -> CustodyPreset.entries.firstOrNull { it.startsOnMonday && (nights == it.nights || nights == it.nights.otherWeekOn()) }
        }

    /** The weekday of an every-other-week handover: its arrival's, else the one kept while no rhythm is set. */
    val handoverDayOfWeek: DayOfWeek
        get() = everyOtherWeekArrival()?.dayOfWeek ?: DayOfWeek.of(handoverDay.coerceIn(1, 7))

    /** Every other week: true when the child arrives on its handover day in the week of [date], false when it leaves; null otherwise. */
    fun arrivesInWeekOf(date: LocalDate): Boolean? {
        val arrival = everyOtherWeekArrival() ?: return null
        val handover = date.with(ChronoField.DAY_OF_WEEK, arrival.dayOfWeek.value.toLong())
        return ChronoUnit.DAYS.between(arrival, handover).mod(EVERY_OTHER_WEEK_DAYS.toLong()) == 0L
    }

    /** Every other week from the week of [today]: the child [arrives] on its handover day, or leaves on it. */
    fun withThisWeek(today: LocalDate, arrives: Boolean): CustodyChild {
        val day = handoverDayOfWeek
        val handover = today.with(ChronoField.DAY_OF_WEEK, day.value.toLong())
        val arrival = if (arrives) handover else handover.minusDays(WEEK_DAYS.toLong())
        return copy(start = arrival.toString(), nights = CustodyPreset.EVERY_OTHER_WEEK.nights, handoverDay = day.value)
    }

    /** Moves an every-other-week handover to [day] of the same weeks; without that rhythm, only the day kept for it. */
    fun withHandoverDay(day: DayOfWeek): CustodyChild {
        val arrival = everyOtherWeekArrival() ?: return copy(handoverDay = day.value)
        val moved = arrival.with(ChronoField.DAY_OF_WEEK, day.value.toLong())
        return copy(handoverDay = day.value, start = moved.toString(), nights = CustodyPreset.EVERY_OTHER_WEEK.nights)
    }

    /**
     * [preset] from the week of [today], that week "on": every other week, the child arrives on its
     * handover day this week; the others from this week's Monday. The preset already in place stays as it is.
     */
    fun withPreset(preset: CustodyPreset, today: LocalDate): CustodyChild = when {
        isSet && this.preset == preset -> this
        preset == CustodyPreset.EVERY_OTHER_WEEK -> withThisWeek(today, arrives = true)
        else -> copy(start = today.with(DayOfWeek.MONDAY).toString(), nights = preset.nights)
    }

    /** A cycle of [days] (7 to 28): nights cut at its end, or added away. */
    fun withCycleDays(days: Int): CustodyChild = copy(nights = marks(days.coerceIn(MIN_CYCLE_DAYS, MAX_CYCLE_DAYS)))

    /** The night of cycle day [index] at home or away. */
    fun withNight(index: Int, home: Boolean): CustodyChild {
        if (index !in 0 until cycleDays) return this
        val marks = marks(cycleDays).toCharArray()
        marks[index] = if (home) '1' else '0'
        return copy(nights = String(marks))
    }

    fun withStart(date: LocalDate): CustodyChild = copy(start = date.toString())

    /** [time] "HH:mm", or blank for the workday's end; anything else keeps the current one. */
    fun withHandoverTime(time: String): CustodyChild {
        val trimmed = time.trim()
        if (trimmed.isEmpty()) return copy(handover = "")
        val parsed = runCatching { LocalTime.parse(trimmed) }.getOrNull() ?: return this
        return copy(handover = parsed.toString())
    }

    fun withException(exception: CustodyException): CustodyChild = copy(exceptions = (exceptions + exception).sortedBy { it.start })

    fun withoutException(exception: CustodyException): CustodyChild = copy(exceptions = exceptions - exception)

    /** The nights as marks, `1` or `0`, for a cycle of [days]. */
    private fun marks(days: Int): String = (0 until days).joinToString("") { if (nightHome(it)) "1" else "0" }

    companion object {
        const val MIN_CYCLE_DAYS = 7
        const val MAX_CYCLE_DAYS = 28
        private const val WEEK_DAYS = 7
        private const val EVERY_OTHER_WEEK_DAYS = 14

        /** A child every other week from [arrival], a handover day it arrives (blank: not set yet): what a 13.6 file holds. */
        fun everyOtherWeek(
            id: String,
            name: String = "",
            arrival: String = "",
            exceptions: List<CustodyException> = emptyList(),
            handoverDay: Int = DayOfWeek.FRIDAY.value
        ): CustodyChild = CustodyChild(
            id = id,
            name = name,
            start = arrival,
            nights = CustodyPreset.EVERY_OTHER_WEEK.nights,
            handoverDay = handoverDay,
            exceptions = exceptions
        )

        /** A 14-night preset with its two weeks swapped. */
        private fun String.otherWeekOn(): String = substring(WEEK_DAYS) + substring(0, WEEK_DAYS)
    }
}

/**
 * Shared custody (12.16, owner feedback 2026-11-13; rhythms and several children in 13.7, A11 and
 * A12): who is home outside work hours, and which days habits can follow. Kept in the vault with
 * the rest of Modes. [enabled] is the calendar's one switch; each of [children] has its rhythm.
 *
 * "A child is home" means any child whose rhythm is set says so: [withChildOn] for habits (wakes up
 * at home), [withChildAt] for the modes (the handover happens at each child's handover time).
 * [childHomeOn] answers for one child: a habit kept to that child.
 */
@Serializable(with = CustodyScheduleSerializer::class)
data class CustodySchedule(
    val enabled: Boolean = false,
    val children: List<CustodyChild> = emptyList()
) {
    /** The children whose rhythm is set: the only ones the calendar reads. */
    val activeChildren: List<CustodyChild> get() = children.filter { it.isSet }

    /** On, with at least one child's rhythm set: the only state in which it changes anything. */
    val isActive: Boolean get() = enabled && children.any { it.isSet }

    /** Whether a child wakes up at home on [date] (habits "with a child"). */
    fun withChildOn(date: LocalDate): Boolean = children.any { it.isSet && it.homeOn(date) }

    /** Whether a child is home at [moment] (the modes); [workEnd] is the handover time of a child without its own. */
    fun withChildAt(moment: LocalDateTime, workEnd: LocalTime): Boolean = children.any { it.isSet && it.homeAt(moment, workEnd) }

    /** The child with [id] (any case), its rhythm set or not. */
    fun child(id: String): CustodyChild? = id.trim().let { wanted -> children.firstOrNull { it.id.equals(wanted, ignoreCase = true) } }

    /** Whether the child [id] wakes up at home on [date]; null when no child with a rhythm has that id. */
    fun childHomeOn(id: String, date: LocalDate): Boolean? = child(id)?.takeIf { it.isSet }?.homeOn(date)

    /** The handovers on [date]: each child whose night changes that day, at its handover time. */
    fun handoversOn(date: LocalDate, workEnd: LocalTime): List<LocalDateTime> =
        activeChildren.filter { it.handsOverOn(date) }.map { date.atTime(it.handoverTime(workEnd)) }

    /** After "with": the child's name, or "a child" when several have a rhythm. */
    val label: String
        get() {
            val active = activeChildren
            return when {
                active.size > 1 -> ANY_CHILD_AFTER_WITH
                active.size == 1 -> active.single().label
                else -> children.firstOrNull()?.label ?: DEFAULT_NAME
            }
        }

    /** After "without": the child's name, or "any child" when several have a rhythm. */
    val withoutLabel: String get() = if (activeChildren.size > 1) ANY_CHILD_AFTER_WITHOUT else label

    /** For the mode's line: the children home at [moment] by name ("A", "A and B"), or, when none is, [withoutLabel]. */
    fun labelAt(moment: LocalDateTime, workEnd: LocalTime): String {
        val home = activeChildren.filter { it.homeAt(moment, workEnd) }
        return if (home.isEmpty()) withoutLabel else names(home.map { it.label })
    }

    /** [transform] applied to the child [id]; nothing changes when no child has it. */
    fun updateChild(id: String, transform: (CustodyChild) -> CustodyChild): CustodySchedule =
        copy(children = children.map { if (it.id.equals(id.trim(), ignoreCase = true)) transform(it) else it })

    /** A new child named [name], with a fresh neutral id; the first child of a calendar takes [FIRST_CHILD_ID]. */
    fun withNewChild(name: String, random: Random = Random.Default): CustodySchedule {
        val id = if (children.isEmpty()) FIRST_CHILD_ID else CustodyIds.next(children.map { it.id }, random)
        return copy(children = children + CustodyChild(id = id, name = name.trim()))
    }

    /** Removes the child [id]; the last child stays (the switch turns the calendar off). */
    fun withoutChild(id: String): CustodySchedule =
        if (children.size <= 1) this else copy(children = children.filterNot { it.id.equals(id.trim(), ignoreCase = true) })

    /** The switch; turned on with no child yet, the calendar gets its first one, so the page has a child to fill in. */
    fun switchedTo(on: Boolean): CustodySchedule {
        val switched = copy(enabled = on)
        return if (on && switched.children.isEmpty()) switched.withNewChild("") else switched
    }

    companion object {
        const val DEFAULT_NAME = "your child"
        private const val ANY_CHILD_AFTER_WITH = "a child"
        private const val ANY_CHILD_AFTER_WITHOUT = "any child"

        /**
         * The id of the child a 13.6 file's fields become, and of a new calendar's first child: the
         * same at every read, so the page and the habits find that child again.
         */
        const val FIRST_CHILD_ID = "00000001"

        /** One child every other week from [arrival] (a handover day it arrives; blank: not set yet), as a 13.6 file holds it. */
        fun everyOtherWeek(
            name: String = "",
            arrival: String = "",
            exceptions: List<CustodyException> = emptyList(),
            enabled: Boolean = true,
            handoverDay: Int = DayOfWeek.FRIDAY.value
        ): CustodySchedule = CustodySchedule(enabled, listOf(CustodyChild.everyOtherWeek(FIRST_CHILD_ID, name, arrival, exceptions, handoverDay)))

        /** "A", "A and B", "A, B and C". */
        fun names(labels: List<String>): String = when (labels.size) {
            0 -> ""
            1 -> labels.single()
            else -> labels.dropLast(1).joinToString(", ") + " and " + labels.last()
        }
    }
}

/** The children's neutral ids (13.7, A12): 8 lowercase hex digits, random, never derived from a name. */
object CustodyIds {

    /** A fresh id that none of [taken] has (nor [CustodySchedule.FIRST_CHILD_ID]). */
    fun next(taken: Collection<String>, random: Random = Random.Default): String {
        val used = taken.map { it.trim().lowercase() }.toSet() + CustodySchedule.FIRST_CHILD_ID
        while (true) {
            val id = random.nextInt().toUInt().toString(HEX).padStart(ID_LENGTH, '0')
            if (id !in used) return id
        }
    }

    /**
     * Ids as the calendar compares them (trimmed, lowercase); a blank or repeated one (a file edited
     * by hand) gets the first free "0000000N". The same at every read.
     */
    fun repaired(children: List<CustodyChild>): List<CustodyChild> {
        val taken = children.map { it.id.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val seen = mutableSetOf<String>()
        var counter = 1
        return children.map { child ->
            val id = child.id.trim().lowercase()
            if (id.isNotEmpty() && seen.add(id)) {
                if (id == child.id) child else child.copy(id = id)
            } else {
                var candidate: String
                do {
                    candidate = (counter++).toString(HEX).padStart(ID_LENGTH, '0')
                } while (candidate in taken || candidate in seen)
                seen += candidate
                child.copy(id = candidate)
            }
        }
    }

    private const val HEX = 16
    private const val ID_LENGTH = 8
}

/**
 * How the calendar sits in the vault's `context_modes.json` (13.7). A 13.6 file has no [children]:
 * its fields are one child every other week. 13.7 writes [children] and, for a 13.6 device (whose
 * decoder ignores unknown keys), keeps the old fields, written from the first child: its name,
 * handover day and exceptions, and [arrival] only when its rhythm is exactly every other week (14
 * days, one run of 7 nights). Any other rhythm leaves [arrival] blank: 13.6 switches the calendar on
 * only with an arrival, so it reads custody as not set yet rather than in the wrong weeks. [enabled]
 * is the one switch of both versions.
 */
@Serializable
private class CustodyFile(
    val enabled: Boolean = false,
    val name: String = "",
    val handoverDay: Int = DayOfWeek.FRIDAY.value,
    val arrival: String = "",
    val exceptions: List<CustodyException> = emptyList(),
    val children: List<CustodyChild>? = null
)

/** [CustodySchedule] through [CustodyFile]: the children, and the fields a 13.6 device reads. */
object CustodyScheduleSerializer : KSerializer<CustodySchedule> {
    private val file = CustodyFile.serializer()

    override val descriptor: SerialDescriptor = file.descriptor

    override fun serialize(encoder: Encoder, value: CustodySchedule) {
        val first = value.children.firstOrNull()
        encoder.encodeSerializableValue(
            file,
            CustodyFile(
                enabled = value.enabled,
                name = first?.name.orEmpty(),
                handoverDay = first?.handoverDayOfWeek?.value ?: DayOfWeek.FRIDAY.value,
                arrival = first?.everyOtherWeekArrival()?.toString().orEmpty(),
                exceptions = first?.exceptions.orEmpty(),
                children = value.children
            )
        )
    }

    override fun deserialize(decoder: Decoder): CustodySchedule {
        val read = decoder.decodeSerializableValue(file)
        val children = read.children?.let(CustodyIds::repaired)
            ?: listOf(CustodyChild.everyOtherWeek(CustodySchedule.FIRST_CHILD_ID, read.name, read.arrival, read.exceptions, read.handoverDay))
        return CustodySchedule(read.enabled, children)
    }
}
