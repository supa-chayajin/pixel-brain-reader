package cloud.wafflecommons.pixelbrainreader.data.review

import cloud.wafflecommons.pixelbrainreader.data.gamification.XpCalculator
import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectFormat
import kotlin.math.roundToInt

/**
 * What counts as the owner's own writing, and the XP earned so far: Focus's notes edited (and their
 * links) and Wrapped's. Gathered for the weekly review (12.13, D6), which went in 14.1 (Q88); the name stayed.
 */
object WeeklyActivity {

    private val EXCLUDED_PREFIXES = listOf("10_Journal/data/", "10_Journal/system/", "99_System/", "99_Private/")

    /** All the XP earned so far: every level's threshold below [level], plus the progress within it. */
    fun cumulativeXp(level: Int, currentXp: Double): Int =
        ((1 until level.coerceAtLeast(1)).sumOf { XpCalculator.getXpForNextLevel(it) } + currentXp).roundToInt()

    /**
     * Daily and weekly notes, data, system, private and People notes, mirrors, worklogs and hand-offs. A daily
     * note stays out once archived too, by its dated name (15.0's MV, the owner's R34: [DailyNotePaths]).
     */
    fun excluded(path: String): Boolean =
        VaultSchema.isDailyNote(path) ||
            DailyNotePaths.isArchived(path) ||
            ReviewWeek.isReview(path) ||
            EXCLUDED_PREFIXES.any { path.startsWith(it) } ||
            MirrorNotes.isWorklog(path) ||
            MirrorNotes.isClaudeMemory(path) ||
            (path.startsWith(ProjectFormat.PROJECTS_FOLDER + "/") && path.contains("/Repo/")) ||
            DeskHandoffFormat.isHandoff(path)

    /** A path-style link to [path]'s note (Focus's "Log it"). */
    fun link(path: String): String = "[[" + path.removeSuffix(".md") + "]]"
}
