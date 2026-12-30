package cloud.wafflecommons.pixelbrainreader.data.games

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Which pages the dialog names before they go with their console (15.1, PL): those holding something the owner added. */
class OwnWorkTest {

    private val template = """
        ---
        title: "{{title}}"
        date_created: '2026-11-16'
        type: area
        tags:
          - gaming
        aliases: []
        game_template: other
        game_state: backlog
        started: ''
        finished: ''
        played_before: ''
        game_maps: []
        ---
        # 🎮 {{title}}

        ## 🎯 Progression

        *Where am I?*

        ## 📝 Notes
    """.trimIndent() + "\n"

    private val path = "30_Areas/Games/Ring/Ring.md"

    /** What a sync writes for a played game, then its trophies and its achievements. */
    private val synced: String = run {
        val plan = PagePlan(path, "Ring of Ash", emptyList(), listOf("22"), GameConsole.XBOX)
        val created = GamePageCreation.render(plan, template, started = LocalDate.of(2025, 3, 2), today = LocalDate.of(2026, 12, 1)).content
        val trophies = TrophySection.apply(created, listOf("*1 of 12 trophies · 8 %*", "", "- 🥉 First Steps — 2025-03-02"))
        AchievementSection.apply(trophies, listOf("*2 of 40 achievements · 25 of 1000 G · 5 %*", "", "- ${AchievementSection.ICON} Hello — 2025-03-02 · 10 G", "- ${AchievementSection.ICON} Again — 2025-03-05 · 15 G"))
    }

    private fun own(content: String, template: String? = this.template): Boolean = OwnWork.isOn(GamePages.parse(path, content)!!, content, template)

    @Test
    fun `what a sync and the template wrote isn't the owner's`() {
        assertFalse(own(synced))
        // The same without the vault's template: the built-in shape has nothing of its own but a title.
        val plan = PagePlan(path, "Ring of Ash", emptyList(), listOf("22"), GameConsole.XBOX)
        val bare = GamePageCreation.render(plan, null, started = null, today = LocalDate.of(2026, 12, 1)).content
        assertFalse(own(bare, template = null))
        // Notepad's line endings change nothing.
        assertFalse(own(synced.replace("\n", "\r\n"), template.replace("\n", "\r\n")))
    }

    @Test
    fun `a word in the page is`() {
        assertTrue(own(synced.replace("## 📝 Notes\n", "## 📝 Notes\n\nBeat the wolf with the long spear.\n")))
        assertTrue(own(synced + "\n- [ ] Find the last bell\n"))
        // In the achievements' own section too: a line the sync didn't write.
        assertTrue(own(synced.replace("- ${AchievementSection.ICON} Hello", "Only the hard ones left.\n- ${AchievementSection.ICON} Hello")))
    }

    @Test
    fun `so is what the page's buttons set`() {
        val today = LocalDate.of(2026, 12, 20)
        assertTrue("a state", own(synced.replace("game_state: backlog", "game_state: playing")))
        assertTrue("a favorite", own(GamePages.withFavorite(synced, true, today)))
        assertTrue("a picture", own(GameCovers.withCover(synced, "Ring_Cover.jpg", today)))
        assertTrue("a pinned build", own(GamePages.withBuild(synced, "30_Areas/Games/Ring/Builds/Spear.md", today)))
        assertTrue("hours played before", own(synced.replace("played_before: ''", "played_before: 40")))
        assertTrue("an end", own(synced.replace("finished: ''", "finished: '2026-12-01'")))
        assertTrue("a map", own(synced.replace("game_maps: []", "game_maps:\n  - 'Overworld | https://maps.example.org/ring'")))
    }
}
