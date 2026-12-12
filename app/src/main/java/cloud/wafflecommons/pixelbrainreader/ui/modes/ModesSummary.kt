package cloud.wafflecommons.pixelbrainreader.ui.modes

import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The Modes hub's rows (13.4, S2): each says what its page holds now, in a few words. Pure. The
 * modes are called by the owner's names for them, never by fixed ones.
 */
object ModesSummary {

    /** "Work · Personal · Off · Toolkit": the three modes and the toolkit, as named. */
    fun names(appearance: ModeAppearance): String =
        (ContextMode.entries.map { appearance.label(it) } + appearance.toolkitName).joinToString(" · ")

    /** How many folders count as work: "3 folders", or "No folder yet". */
    fun work(config: ModesConfig): String = when (val count = config.workFolders.size) {
        0 -> "No folder yet"
        1 -> "1 folder"
        else -> "$count folders"
    }

    /** What the Personal mode shows on the project screens: "Every <Personal> project", or "4 projects". */
    fun projects(config: ModesConfig, appearance: ModeAppearance): String = when (val count = config.personalProjects.size) {
        0 -> "Every ${appearance.label(ContextMode.PERSONAL)} project"
        1 -> "1 project"
        else -> "$count projects"
    }

    /**
     * "Off" without a schedule, else its days and hours and the mode the rest of the time:
     * "Mon–Fri, 09:00–18:00, then Off". With the custody calendar on and two different modes, both:
     * "…, then Off with <child>, Personal without" ("with a child" when there are several).
     */
    fun schedule(config: ModesConfig, appearance: ModeAppearance): String {
        if (!config.scheduleEnabled) return "Off"
        val days = days(config.workDays)
        val hours = "${config.workStart}–${config.workEnd}"
        val outside = appearance.label(config.outsideHoursMode)
        val custody = config.custody
        val then = if (custody.isActive && config.withChildMode != config.outsideHoursMode) {
            "${appearance.label(config.withChildMode)} with ${custody.label}, $outside without"
        } else {
            outside
        }
        return "$days, $hours, then $then"
    }

    /**
     * "Off" while the custody calendar is off; else, for one child, its rhythm and now: "Every other
     * Friday · with <label> this week" ("· say how this week goes" until the rhythm is set), or
     * "2-2-3 · without <label> today"; for several, "2 children · with <A> today".
     */
    fun custody(config: ModesConfig, today: LocalDate): String {
        val custody = config.custody
        if (!custody.enabled) return "Off"
        val children = custody.children
        children.singleOrNull()?.let { return child(it, today) }
        if (children.isEmpty()) return "Add a child"
        val count = "${children.size} children"
        val active = custody.activeChildren
        if (active.isEmpty()) return "$count · no rhythm set yet"
        val home = active.filter { it.homeOn(today) }
        return if (home.isEmpty()) "$count · none home today" else "$count · with ${CustodySchedule.names(home.map { it.label })} today"
    }

    /** One child's rhythm and now: every other week by the week, any other rhythm by the day. */
    private fun child(child: CustodyChild, today: LocalDate): String {
        if (!child.isSet || child.isEveryOtherWeek) {
            val day = child.handoverDayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            val week = when {
                !child.isSet -> "say how this week goes"
                child.homeOn(today) -> "with ${child.label} this week"
                else -> "without ${child.label} this week"
            }
            return "Every other $day · $week"
        }
        val rhythm = child.preset?.label ?: rhythmOf(child.cycleDays)
        val now = if (child.homeOn(today)) "with ${child.label} today" else "without ${child.label} today"
        return "$rhythm · $now"
    }

    /** A rhythm of the owner's own: "A 10-day rhythm". */
    fun rhythmOf(cycleDays: Int): String = "A $cycleDays-day rhythm"

    /** "2 leaves · 3 key dates", one of the two alone, or "Nothing planned". */
    fun dates(config: ModesConfig): String {
        val parts = listOfNotNull(
            config.leavePeriods.size.takeIf { it > 0 }?.let { if (it == 1) "1 leave" else "$it leaves" },
            config.keyDates.size.takeIf { it > 0 }?.let { if (it == 1) "1 key date" else "$it key dates" }
        )
        return if (parts.isEmpty()) "Nothing planned" else parts.joinToString(" · ")
    }

    /**
     * ISO days (1 = Monday) as the week reads: a run of three days or more as "Mon–Fri", shorter
     * runs day by day ("Sat, Sun"); "No work day" for none.
     */
    internal fun days(isoDays: List<Int>): String {
        val sorted = isoDays.filter { it in 1..7 }.distinct().sorted()
        if (sorted.isEmpty()) return "No work day"
        val runs = mutableListOf<MutableList<Int>>()
        sorted.forEach { day ->
            val last = runs.lastOrNull()
            if (last != null && last.last() == day - 1) last += day else runs += mutableListOf(day)
        }
        return runs.joinToString(", ") { run ->
            if (run.size >= 3) "${short(run.first())}–${short(run.last())}" else run.joinToString(", ") { short(it) }
        }
    }

    private fun short(isoDay: Int): String = DayOfWeek.of(isoDay).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
}
