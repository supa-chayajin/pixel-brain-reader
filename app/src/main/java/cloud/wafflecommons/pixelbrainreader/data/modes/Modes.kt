package cloud.wafflecommons.pixelbrainreader.data.modes

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What the phone is for right now. */
@Serializable
enum class ContextMode { WORK, PERSONAL, OFF }

/** How the user calls a mode: a [label] and an [icon] key (`ui/modes/ModeIcons`). Blank = the default. */
@Serializable
data class ModeStyle(val label: String = "", val icon: String = "")

/** The names and icons the user gave the modes and the toolkit (Modes settings). */
data class ModeAppearance(
    val styles: Map<ContextMode, ModeStyle> = emptyMap(),
    val toolkit: String = ""
) {
    fun label(mode: ContextMode): String = styles[mode]?.label?.trim()?.takeIf { it.isNotEmpty() } ?: defaultLabel(mode)
    fun iconKey(mode: ContextMode): String = styles[mode]?.icon?.trim()?.takeIf { it.isNotEmpty() } ?: defaultIcon(mode)
    val toolkitName: String get() = toolkit.trim().ifEmpty { DEFAULT_TOOLKIT }

    companion object {
        const val DEFAULT_TOOLKIT = "Toolkit"
        /** Long enough for a word or two, short enough for a chip and a Quick Settings tile. */
        const val MAX_LABEL = 20

        fun defaultLabel(mode: ContextMode): String = when (mode) {
            ContextMode.WORK -> "Work"
            ContextMode.PERSONAL -> "Personal"
            ContextMode.OFF -> "Off"
        }

        fun defaultIcon(mode: ContextMode): String = when (mode) {
            ContextMode.WORK -> "work"
            ContextMode.PERSONAL -> "home"
            ContextMode.OFF -> "bedtime"
        }
    }
}

/**
 * A leave: the mode is Off for every day from [start] to [end] (ISO dates, inclusive). One the
 * calendar made (E3, 12.21) carries [source] `calendar` and its event's id, and follows its event.
 */
@Serializable
data class LeavePeriod(
    val start: String,
    val end: String,
    val label: String = "",
    val source: String = "",
    val eventId: String = ""
) {
    val fromCalendar: Boolean get() = source == CalendarLeaves.SOURCE

    fun contains(date: LocalDate): Boolean = runCatching {
        !date.isBefore(LocalDate.parse(start)) && !date.isAfter(LocalDate.parse(end))
    }.getOrDefault(false)
}

/** A date worth a countdown (a deadline, a leave, an event). Work dates hide outside Work mode. */
@Serializable
data class KeyDate(val date: String, val label: String, val work: Boolean = true) {
    fun localDate(): LocalDate? = runCatching { LocalDate.parse(date) }.getOrNull()
}

/**
 * The modes configuration, kept in the vault (`10_Journal/system/context_modes.json`) so it syncs
 * and survives a reinstall. Every field has a default: older or partial files still load.
 */
@Serializable
data class ModesConfig(
    /** Vault folders that hold work content (hidden outside Work mode). */
    val workFolders: List<String> = emptyList(),
    val scheduleEnabled: Boolean = false,
    /** ISO days of week (1 = Monday). */
    val workDays: List<Int> = listOf(1, 2, 3, 4, 5),
    val workStart: String = "09:00",
    val workEnd: String = "18:00",
    val outsideHoursMode: ContextMode = ContextMode.OFF,
    val leavePeriods: List<LeavePeriod> = emptyList(),
    val keyDates: List<KeyDate> = emptyList(),
    /** The user's names and icons for the modes. */
    val modeStyles: Map<ContextMode, ModeStyle> = emptyMap(),
    /** The name of the tools hub (the Daily screen chip); blank = "Toolkit". */
    val toolkitName: String = "",
    /** Shared custody: who is home outside work hours, and which days habits can follow. */
    val custody: CustodySchedule = CustodySchedule(),
    /** Outside work hours with a child home (custody on); [outsideHoursMode] is the mode without. */
    val withChildMode: ContextMode = ContextMode.OFF,
    /** The personal projects Perso shows (project roots); empty = every one of them. */
    val personalProjects: List<String> = emptyList(),
    /** The tabs each mode hides (E1, 12.21): [ModeTabs] keys. */
    val hiddenTabs: Map<ContextMode, List<String>> = emptyMap(),
    /** The widgets each mode hides (13.6, WM2): [ModeWidgets] keys. */
    val hiddenWidgets: Map<ContextMode, List<String>> = emptyMap(),
    /** The Daily blocks and Focus each mode hides (13.7, OH): [ModeBlocks] keys. */
    val hiddenBlocks: Map<ContextMode, List<String>> = emptyMap(),
    /** The [ModeDefaults] this file has had: 0 = none yet, applied each time it is read until it is written. */
    val modeDefaults: Int = 0
) {
    fun appearance(): ModeAppearance = ModeAppearance(modeStyles, toolkitName)

    fun startTime(): LocalTime = parseTime(workStart, LocalTime.of(9, 0))
    fun endTime(): LocalTime = parseTime(workEnd, LocalTime.of(18, 0))

    private fun parseTime(raw: String, fallback: LocalTime): LocalTime =
        runCatching { LocalTime.parse(raw) }.getOrDefault(fallback)
}

/** A manual choice. It lasts until [untilMillis] (the next schedule change or midnight). */
data class ModeOverride(val mode: ContextMode, val untilMillis: Long)

/** Why the mode is what it is (shown under the mode chip). */
enum class ModeSource { MANUAL, LEAVE, SCHEDULE, DEFAULT }

/** [withChild]: whether a child is home (the custody calendar), null when it is off. */
data class ResolvedMode(val mode: ContextMode, val source: ModeSource, val leave: LeavePeriod? = null, val withChild: Boolean? = null)

/**
 * What each surface may show. One policy for the file list, search, AI search, resurfaced notes,
 * widgets and notifications — so "Personal" means the same thing everywhere.
 */
data class Visibility(
    val mode: ContextMode = ContextMode.WORK,
    val source: ModeSource = ModeSource.DEFAULT,
    val screenShareSafe: Boolean = false,
    val workFolders: List<String> = emptyList(),
    val leave: LeavePeriod? = null,
    val appearance: ModeAppearance = ModeAppearance(),
    /** A child is home (custody calendar), or null when it is off. */
    val withChild: Boolean? = null,
    /** Who the mode's line names after "with" or "without": the children home now, else [CustodySchedule.withoutLabel]. */
    val childLabel: String = CustodySchedule.DEFAULT_NAME,
    /** The project roots Perso shows; empty = every personal project. */
    val personalProjects: List<String> = emptyList(),
    /** The tabs this mode hides (E1): [ModeTabs] keys. */
    val hiddenTabs: Set<String> = emptySet(),
    /** The widgets this mode hides (13.6, WM2): [ModeWidgets] keys. */
    val hiddenWidgets: Set<String> = emptySet(),
    /** The Daily blocks and Focus this mode hides (13.7, OH): [ModeBlocks] keys. */
    val hiddenBlocks: Set<String> = emptySet()
) {
    fun label(mode: ContextMode = this.mode): String = appearance.label(mode)
    /** The user's name for Work mode, for "hidden outside … mode" hints. */
    val workLabel: String get() = appearance.label(ContextMode.WORK)

    /** Work is out of the picture: any mode but Work, or the screen is being shared. */
    val workContextHidden: Boolean get() = mode != ContextMode.WORK || screenShareSafe
    /** Work folders are hidden outside Work mode, and always while sharing the screen. */
    val hideWork: Boolean get() = workContextHidden && workFolders.isNotEmpty()
    val hidePrivate: Boolean get() = screenShareSafe
    val hideHealth: Boolean get() = screenShareSafe
    /** Work notifications (meeting prep, follow-ups, objective nudges) only in Work mode. */
    val muteWorkNotifications: Boolean get() = mode != ContextMode.WORK

    fun isWorkPath(path: String): Boolean = workFolders.any { folder -> path == folder || path.startsWith("$folder/") }

    /**
     * The project screens (the Projects tab, Daily's block, the widget, Due today): Work shows every
     * project, Perso the ones ticked in Modes settings (all when none is), Off none.
     */
    fun showsProject(root: String): Boolean = isVisible(root) && when (mode) {
        ContextMode.WORK -> true
        ContextMode.PERSONAL -> personalProjects.isEmpty() || root in personalProjects
        ContextMode.OFF -> false
    }

    fun isVisible(path: String): Boolean {
        if (hidePrivate && (path == PRIVATE_FOLDER || path.startsWith("$PRIVATE_FOLDER/"))) return false
        if (hideWork && isWorkPath(path)) return false
        return true
    }

    companion object {
        const val PRIVATE_FOLDER = "99_Private"
        val ALL = Visibility()
    }
}

/**
 * The mode rules: a manual choice beats a leave, which beats the schedule. With the custody calendar
 * on, outside work hours (and on leave) the mode follows who is home: [ModesConfig.withChildMode]
 * while at least one child is, [ModesConfig.outsideHoursMode] without any.
 */
object ModeResolver {

    /**
     * How far ahead the custody handovers are looked for: a whole cycle of the longest rhythm
     * (28 days, 13.7) and its first day again. The work hours always come within the first week.
     */
    private const val HANDOVER_LOOKAHEAD_DAYS = 28L

    fun resolve(config: ModesConfig, override: ModeOverride?, now: LocalDateTime, zone: ZoneId): ResolvedMode {
        val leave = activeLeave(config, now.toLocalDate())
        val withChild = childHome(config, now)
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
        if (override != null && override.untilMillis > nowMillis) {
            return ResolvedMode(override.mode, ModeSource.MANUAL, leave, withChild)
        }
        // A leave only takes Work away; without the custody calendar it is Off, as before.
        if (leave != null) {
            return ResolvedMode(withChild?.let { offHoursMode(config, it) } ?: ContextMode.OFF, ModeSource.LEAVE, leave, withChild)
        }
        if (!config.scheduleEnabled) return ResolvedMode(ContextMode.WORK, ModeSource.DEFAULT, withChild = withChild)
        val mode = if (inWorkHours(config, now)) ContextMode.WORK else outsideHoursModeAt(config, now)
        return ResolvedMode(mode, ModeSource.SCHEDULE, withChild = withChild)
    }

    /**
     * Whether a child is home at [moment], or null when the calendar is off. A handover happens at
     * the child's handover time, the workday's end unless the owner set one.
     */
    fun childHome(config: ModesConfig, moment: LocalDateTime): Boolean? =
        config.custody.takeIf { it.isActive }?.withChildAt(moment, config.endTime())

    /** The mode outside work hours at [moment]: the evening the shutdown offers, the schedule's off hours. */
    fun outsideHoursModeAt(config: ModesConfig, moment: LocalDateTime): ContextMode =
        childHome(config, moment)?.let { offHoursMode(config, it) } ?: config.outsideHoursMode

    private fun offHoursMode(config: ModesConfig, withChild: Boolean): ContextMode =
        if (withChild) config.withChildMode else config.outsideHoursMode

    fun activeLeave(config: ModesConfig, date: LocalDate): LeavePeriod? = config.leavePeriods.firstOrNull { it.contains(date) }

    fun inWorkHours(config: ModesConfig, now: LocalDateTime): Boolean {
        if (now.dayOfWeek.value !in config.workDays) return false
        val time = now.toLocalTime()
        return !time.isBefore(config.startTime()) && time.isBefore(config.endTime())
    }

    /**
     * The next moment the schedule changes the mode, or null without a schedule. A custody handover
     * (a day a child's night changes, at that child's handover time) is one too, work day or not.
     */
    fun nextBoundary(config: ModesConfig, now: LocalDateTime): LocalDateTime? {
        if (!config.scheduleEnabled) return null
        val custody = config.custody.takeIf { it.isActive }
        for (offset in 0..HANDOVER_LOOKAHEAD_DAYS) {
            val day = now.toLocalDate().plusDays(offset)
            val moments = buildList {
                if (DayOfWeek.from(day).value in config.workDays) {
                    add(day.atTime(config.startTime()))
                    add(day.atTime(config.endTime()))
                }
                custody?.handoversOn(day, config.endTime())?.let { addAll(it) }
            }
            moments.filter { it.isAfter(now) }.minOrNull()?.let { return it }
        }
        return null
    }

    /** A manual choice ends at the next schedule change, and at midnight at the latest. */
    fun overrideUntil(config: ModesConfig, now: LocalDateTime): LocalDateTime {
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay()
        val boundary = nextBoundary(config, now)
        return if (boundary != null && boundary.isBefore(midnight)) boundary else midnight
    }

    /**
     * The next moment the mode may change on its own (13.6, WM2: the widgets look at the mode
     * again then): the schedule's next boundary, a manual choice's end, the first midnight ahead at
     * which a leave or a child's custody exception (whole days, both) starts or ends, and, without a
     * schedule, the next handover during a leave (the mode then follows who is home). Only moments
     * after [now]: never a job pinned at once again. Null when nothing ahead changes it.
     */
    fun nextChange(config: ModesConfig, override: ModeOverride?, now: LocalDateTime, zone: ZoneId): LocalDateTime? {
        val today = now.toLocalDate()
        val custody = config.custody.takeIf { it.isActive }
        val candidates = buildList {
            nextBoundary(config, now)?.let(::add)
            override?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.untilMillis), zone) }?.let(::add)
            val exceptions = custody?.activeChildren.orEmpty().flatMap { it.exceptions }
            val ranges = config.leavePeriods.map { it.start to it.end } + exceptions.map { it.start to it.end }
            ranges.flatMap { (start, end) -> dayEdges(start, end) }
                .filter { it.isAfter(today) }
                .minOrNull()
                ?.let { add(it.atStartOfDay()) }
            if (!config.scheduleEnabled && custody != null) {
                // Day by day: the first day of leave with a handover still ahead, its earliest one.
                (0..HANDOVER_LOOKAHEAD_DAYS).asSequence()
                    .map { today.plusDays(it) }
                    .filter { activeLeave(config, it) != null }
                    .mapNotNull { day -> custody.handoversOn(day, config.endTime()).filter { it.isAfter(now) }.minOrNull() }
                    .firstOrNull()
                    ?.let(::add)
            }
        }
        return candidates.filter { it.isAfter(now) }.minOrNull()
    }

    /** The midnights a stretch of whole days changes things: its first day and the day after its last. */
    private fun dayEdges(start: String, end: String): List<LocalDate> = listOfNotNull(
        runCatching { LocalDate.parse(start) }.getOrNull(),
        runCatching { LocalDate.parse(end).plusDays(1) }.getOrNull()
    )

    /** Upcoming key dates (today included), nearest first; work dates only when they are visible. */
    fun upcomingKeyDates(config: ModesConfig, today: LocalDate, visibility: Visibility, limit: Int = 3): List<Pair<KeyDate, Long>> =
        config.keyDates
            .filter { !it.work || !visibility.workContextHidden }
            .mapNotNull { key -> key.localDate()?.let { date -> key to java.time.temporal.ChronoUnit.DAYS.between(today, date) } }
            .filter { (_, days) -> days >= 0 }
            .sortedBy { (_, days) -> days }
            .take(limit)
}
