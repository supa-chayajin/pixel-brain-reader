package cloud.wafflecommons.pixelbrainreader.domain.lifeos

import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Single source of truth for "is this habit due on a given date?", shared by the dashboard,
 * the stats screen, the reminder worker and the health-automation use case so the four can
 * never drift (previously the day-of-week logic was copy-pasted in all of them).
 *
 * Modes:
 *  - WEEKLY:   [HabitConfig.frequency] = weekday keys (MON..SUN). Empty = every day.
 *  - BIWEEKLY: [HabitConfig.frequency] = 2-week slots, e.g. "W1-MON", "W2-FRI". Empty = every day.
 *  - INTERVAL: due once [HabitConfig.intervalCount] [HabitConfig.intervalUnit]s have elapsed
 *              since the last completion (like chores), regardless of weekday.
 *
 * On top of any mode, [HabitConfig.custody] keeps a habit to the days a child wakes up at home
 * ([WITH_CHILD]), the days no child does ([WITHOUT_CHILD]), or one child's days (`CHILD:<id>`,
 * 13.7), from the Modes custody calendar. With the calendar off the choice is ignored, so a habit
 * never vanishes because of it; an unknown choice, or a child that is gone, reads as any day (and a
 * 13.6 device reads `CHILD:<id>` as any day too: it knows WITH and WITHOUT only).
 */
object HabitScheduler {

    /** A fixed Monday used as the biweekly cycle reference so all biweekly habits share phase. */
    private val EPOCH_MONDAY: LocalDate = LocalDate.of(2024, 1, 1)

    val WEEK_DAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

    const val WITH_CHILD = "WITH"
    const val WITHOUT_CHILD = "WITHOUT"
    /** A habit kept to one child: `CHILD:<id>`, the child's neutral id (13.7, A12). */
    const val CHILD_PREFIX = "CHILD:"

    /** The choice that keeps a habit to the child [id]. */
    fun childChoice(id: String): String = CHILD_PREFIX + id.trim().lowercase()

    /** The child a `CHILD:<id>` choice names (any case), lowercased; null for any other choice. */
    fun childIdOf(choice: String): String? {
        val trimmed = choice.trim()
        if (!trimmed.startsWith(CHILD_PREFIX, ignoreCase = true)) return null
        return trimmed.substring(CHILD_PREFIX.length).trim().lowercase().takeIf { it.isNotEmpty() }
    }

    fun dayKey(dow: DayOfWeek): String = WEEK_DAYS[dow.value - 1]

    /** Which half of the rolling 2-week cycle [date] falls in: 1 or 2. */
    fun biweeklyWeekOf(date: LocalDate): Int {
        val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
        val weeks = ChronoUnit.WEEKS.between(EPOCH_MONDAY, monday)
        return if (weeks.mod(2L) == 0L) 1 else 2
    }

    /**
     * @param lastCompleted the most recent date this habit was completed (COMPLETED status),
     *   or null if never — only consulted for INTERVAL mode: completed on [date] itself, the habit
     *   stays on that day's list, ticked, as a weekly one does.
     */
    fun isScheduledOn(habit: HabitConfig, date: LocalDate, lastCompleted: LocalDate?, custody: CustodySchedule?): Boolean =
        isScheduledOn(habit.scheduleMode, habit.frequency, habit.intervalCount, habit.intervalUnit, date, lastCompleted, habit.custody, custody)

    /** Primitive overload so raw entities (reminder worker) and domain models share one impl. */
    fun isScheduledOn(
        scheduleMode: String,
        frequency: List<String>,
        intervalCount: Int,
        intervalUnit: String,
        date: LocalDate,
        lastCompleted: LocalDate?,
        custodyChoice: String,
        custody: CustodySchedule?
    ): Boolean =
        onSchedule(scheduleMode, frequency, intervalCount, intervalUnit, date, lastCompleted) &&
            matchesCustody(custodyChoice, custody, date)

    /**
     * The habit's custody "Days" choice on [date]; any day passes while the calendar is off. Read
     * in any case (a 13.6 editor upper-cased the choice it saved).
     */
    fun matchesCustody(choice: String, custody: CustodySchedule?, date: LocalDate): Boolean {
        if (custody == null || !custody.isActive) return true
        childIdOf(choice)?.let { id -> return custody.childHomeOn(id, date) ?: true }
        return when (choice.trim().uppercase()) {
            WITH_CHILD -> custody.withChildOn(date)
            WITHOUT_CHILD -> !custody.withChildOn(date)
            else -> true
        }
    }

    /**
     * The habit editor's "Days" choices, as (choice, label): with one child, "Any day", "With
     * <name>", "Without <name>"; with several, "Any day", "With a child", "Without any child", then
     * one "With <name>" per child. Only the children whose rhythm is set count.
     */
    fun daysChoices(custody: CustodySchedule): List<Pair<String, String>> {
        val children = custody.activeChildren
        val general = listOf(
            "" to "Any day",
            WITH_CHILD to "With ${custody.label}",
            WITHOUT_CHILD to "Without ${custody.withoutLabel}"
        )
        return if (children.size <= 1) general else general + children.map { childChoice(it.id) to "With ${it.label}" }
    }

    /**
     * Which of [daysChoices] a saved [choice] shows as: WITH and WITHOUT in any case; a child's own
     * choice (with one child, "With <name>"); "Any day" for anything else, which is how it reads.
     */
    fun shownDaysChoice(choice: String, custody: CustodySchedule): String {
        val children = custody.activeChildren
        childIdOf(choice)?.let { id ->
            val child = children.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: return ""
            return if (children.size == 1) WITH_CHILD else childChoice(child.id)
        }
        return when (val upper = choice.trim().uppercase()) {
            WITH_CHILD, WITHOUT_CHILD -> upper
            else -> ""
        }
    }

    private fun onSchedule(
        scheduleMode: String,
        frequency: List<String>,
        intervalCount: Int,
        intervalUnit: String,
        date: LocalDate,
        lastCompleted: LocalDate?
    ): Boolean {
        return when (scheduleMode.uppercase()) {
            "INTERVAL" -> {
                if (intervalCount <= 0) return true
                val anchor = lastCompleted ?: return true // never completed → due now
                if (anchor == date) return true // done today: ticked, not gone (15.0, the owner's answer)
                val elapsed = when (intervalUnit.uppercase()) {
                    "WEEK" -> ChronoUnit.WEEKS.between(anchor, date)
                    "MONTH" -> ChronoUnit.MONTHS.between(anchor, date)
                    else -> ChronoUnit.DAYS.between(anchor, date)
                }
                elapsed >= intervalCount
            }
            "BIWEEKLY" -> {
                val freq = frequency.map { it.trim().uppercase() }
                if (freq.isEmpty()) return true
                freq.contains("W${biweeklyWeekOf(date)}-${dayKey(date.dayOfWeek)}")
            }
            else -> { // WEEKLY (default)
                val freq = frequency.map { it.trim().uppercase() }
                freq.isEmpty() || freq.contains(dayKey(date.dayOfWeek))
            }
        }
    }

    /**
     * Human-readable summary of a habit's schedule, for cards/editor previews; with the custody
     * calendar on, its "Days" too (" · with <name>", " · without any child"…).
     */
    fun describe(habit: HabitConfig, custody: CustodySchedule? = null): String = describeSchedule(habit) + daysSuffix(habit.custody, custody)

    private fun daysSuffix(choice: String, custody: CustodySchedule?): String {
        if (custody == null || !custody.isActive) return ""
        childIdOf(choice)?.let { id -> return custody.child(id)?.takeIf { it.isSet }?.let { " · with ${it.label}" }.orEmpty() }
        return when (choice.trim().uppercase()) {
            WITH_CHILD -> " · with ${custody.label}"
            WITHOUT_CHILD -> " · without ${custody.withoutLabel}"
            else -> ""
        }
    }

    private fun describeSchedule(habit: HabitConfig): String = when (habit.scheduleMode.uppercase()) {
        "INTERVAL" -> {
            val unit = when (habit.intervalUnit.uppercase()) {
                "WEEK" -> if (habit.intervalCount > 1) "weeks" else "week"
                "MONTH" -> if (habit.intervalCount > 1) "months" else "month"
                else -> if (habit.intervalCount > 1) "days" else "day"
            }
            "Every ${habit.intervalCount} $unit"
        }
        "BIWEEKLY" -> "Over 2 weeks (${habit.frequency.size} days)"
        else -> if (habit.frequency.isEmpty()) "Every day" else habit.frequency.joinToString(", ")
    }
}
