package cloud.wafflecommons.pixelbrainreader.data.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Focus and Wrapped count as the owner's writing, and the XP total (from the weekly review, retired in 14.1). */
class WeeklyActivityTest {

    @Test
    fun `the XP total is every level's threshold below, plus the progress within`() {
        assertEquals(30, WeeklyActivity.cumulativeXp(1, 30.0))
        // 100 (level 1) + 100 × 2^1.5 (level 2) + 10
        assertEquals(393, WeeklyActivity.cumulativeXp(3, 10.0))
    }

    @Test
    fun `daily, weekly, data, system and private notes, mirrors, worklogs and hand-offs are left out`() {
        listOf(
            "10_Journal/2026-11-12.md",
            "90_Archives/91_Journal/2026/06/2026-06-07.md",
            "90_Archives/91_Journal/2025-12-30.md",
            "10_Journal/Weekly/2026-W45.md",
            "10_Journal/data/habits/2026.json",
            "99_Private/Secret.md.enc",
            "99_Private/People/Quelqu'un.md",
            "99_System/presets.md",
            "20_Projects/21_App/Worklog/2026-11-12.md",
            "20_Projects/21_App/Repo/README.md",
            "20_Projects/21_App/Claude/Memory/notes.md",
            "20_Projects/21_App/Handoff.md"
        ).forEach { assertTrue(it, WeeklyActivity.excluded(it)) }
        listOf(
            "30_Areas/Nouvelle.md",
            "40_Resources/Kotlin.md",
            "Travail/Plan.md",
            "20_Projects/21_App/TODO.md",
            // Only a dated name is a daily note, in the archive as anywhere.
            "90_Archives/91_Journal/2025/10/Notes.md",
            "90_Archives/Old project/2026-06-07.md"
        ).forEach { assertFalse(it, WeeklyActivity.excluded(it)) }
    }
}
