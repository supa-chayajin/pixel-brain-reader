package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The notes beside a game's page (13.6, GV1/GV2): kinds, ideas, labels, the pin and the new notes. */
class GameGuidesTest {

    private val folder = "30_Areas/Games/Glass_Tower"
    private val page = GamePage("$folder/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null)
    private val today = LocalDate.of(2026, 12, 2)

    // --- kindOf ---------------------------------------------------------------------------------

    @Test
    fun `a note under a kind's folder is of that kind, in any case and at any depth`() {
        assertEquals(GuideKind.BUILD, GameGuides.kindOf(folder, "$folder/Builds/Ember duelist.md"))
        assertEquals(GuideKind.BUILD, GameGuides.kindOf(folder, "$folder/builds/Ember duelist.md"))
        assertEquals(GuideKind.BOSS, GameGuides.kindOf(folder, "$folder/BOSSES/Act 2/Hollow warden.md"))
        assertEquals(GuideKind.QUEST, GameGuides.kindOf(folder, "$folder/Quests/Lost bell.md"))
        assertEquals(GuideKind.GUIDE, GameGuides.kindOf(folder, "$folder/Guides/Farming.md"))
    }

    @Test
    fun `a note right in the game folder, another folder's note or a file that isn't a note is no guide`() {
        assertNull(GameGuides.kindOf(folder, "$folder/Glass_Tower.md"))
        assertNull(GameGuides.kindOf(folder, "$folder/Answers/Lore.md"))
        assertNull(GameGuides.kindOf(folder, "$folder/Builds/sheet.png"))
        assertNull(GameGuides.kindOf(folder, "30_Areas/Games/Tin_Orchard/Builds/Ember duelist.md"))
        // A hub page's folder holding another game's folder: that game's builds aren't the hub's.
        assertNull(GameGuides.kindOf("30_Areas/Games", "30_Areas/Games/Tin_Orchard/Builds/Ember duelist.md"))
        assertNull(GameGuides.kindOf("", "Builds/Ember duelist.md"))
    }

    // --- idea -----------------------------------------------------------------------------------

    @Test
    fun `the frontmatter's idea wins over the body`() {
        val note = "---\ntitle: \"Ember duelist\"\nidea: \"Bleed on every parry\"\n---\n# Ember duelist\n\nA strength build.\n"
        assertEquals("Bleed on every parry", GameGuides.idea(note))
    }

    @Test
    fun `a placeholder or an empty idea counts as none and the body speaks`() {
        assertEquals("A strength build.", GameGuides.idea("---\nidea: \"{{idea}}\"\n---\nA strength build.\n"))
        assertEquals("A strength build.", GameGuides.idea("---\nidea: ''\n---\nA strength build.\n"))
        assertEquals("A strength build.", GameGuides.idea("---\nidea: \"…!\"\n---\nA strength build.\n"))
    }

    @Test
    fun `the fallback skips headings, lists, tables, quotes, embeds, HTML, comments, code and rules`() {
        val note = """
            ---
            title: "Ember duelist"
            ---
            # ⚔️ Build: Ember duelist
            ## 📊 Stats
            - **Vigor**: 40
            * Mind: 20
            + Faith: 9
            1. First step
            2) Second step
            - [ ] Get the staff
            | Stat | Value |
            > A quote
            ![[sheet.png]]
            <div>html</div>
            %% a note to self %%
            %%
            a comment that runs
            on two lines
            %%
            ```
            code line
            ```
            ---
            ***
            #build #gaming

            Parry, then **bleed** with the `Ember staff` and [[Gear/Ring of Ash|the ring]].
            Second paragraph.
        """.trimIndent()
        assertEquals("Parry, then bleed with the Ember staff and the ring.", GameGuides.idea(note))
    }

    @Test
    fun `links become their text and the idea is one line`() {
        assertEquals("Read Hollow warden first, see the map", GameGuides.idea("Read [[Bosses/Hollow warden]] first, see [the map](https://example.com)"))
        assertEquals("Uses the Ember staff", GameGuides.idea("---\nidea: \"Uses   the [[Gear/Ember staff]]\"\n---\n"))
    }

    @Test
    fun `a long idea is cut at 120 characters with an ellipsis, never inside a surrogate pair`() {
        val long = "a".repeat(200)
        val idea = GameGuides.idea(long)!!
        assertEquals(GameGuides.IDEA_MAX, idea.length)
        assertTrue(idea.endsWith("…"))
        // An emoji (two chars) straddling the cut is dropped whole.
        val withEmoji = "b".repeat(118) + "🎮" + "c".repeat(10)
        val cut = GameGuides.idea(withEmoji)!!
        assertEquals("b".repeat(118) + "…", cut)
    }

    @Test
    fun `no idea at all gives null`() {
        assertNull(GameGuides.idea("---\ntitle: \"Ember duelist\"\n---\n# Ember duelist\n\n## Stats\n- Vigor: 40\n"))
        assertNull(GameGuides.idea(""))
    }

    // --- label ----------------------------------------------------------------------------------

    @Test
    fun `the label drops the leading emoji and the kind's prefix`() {
        assertEquals("Ember duelist", GameGuides.label("⚔️ Build: Ember duelist", GuideKind.BUILD))
        assertEquals("X", GameGuides.label("Quête : X", GuideKind.QUEST))
        assertEquals("Lost bell", GameGuides.label("🧭 quest: Lost bell", GuideKind.QUEST))
        assertEquals("Hollow warden", GameGuides.label("Hollow warden", GuideKind.BOSS))
        assertEquals("Builder's path", GameGuides.label("Builder's path", GuideKind.BUILD))
        assertEquals("⚔️🛡️", GameGuides.label("⚔️🛡️", GuideKind.BUILD))
    }

    @Test
    fun `the title comes from the frontmatter, then the heading, then the file name`() {
        assertEquals("Ember duelist", GameGuides.titleOf("$folder/Builds/x.md", "---\ntitle: \"Ember duelist\"\n---\n# Other\n"))
        assertEquals("Hollow warden", GameGuides.titleOf("$folder/Bosses/x.md", "# Hollow warden\n"))
        assertEquals("Lost bell", GameGuides.titleOf("$folder/Quests/Lost_bell.md", "Text only\n"))
    }

    // --- view -----------------------------------------------------------------------------------

    @Test
    fun `the view groups the kinds in order, the pinned build first, then A to Z`() {
        val notes = listOf(
            "$folder/Guides/Farming.md" to "# Farming\n",
            "$folder/Builds/Zealot.md" to "# Zealot\n",
            "$folder/Builds/archer.md" to "# archer\n",
            "$folder/Builds/Ember duelist.md" to "# ⚔️ Build: Ember duelist\n",
            "$folder/Bosses/Hollow warden.md" to "# Hollow warden\n"
        )
        val pinnedPage = page.copy(build = "[[$folder/Builds/Zealot]]")
        val view = GameGuides.view(pinnedPage, notes, listOf("$folder/Notes/b.md", "$folder/Notes/a.md"))
        assertEquals(listOf(GuideKind.BUILD, GuideKind.BOSS, GuideKind.GUIDE), view.groups.keys.toList())
        assertEquals(listOf("Zealot", "archer", "Ember duelist"), view.groups.getValue(GuideKind.BUILD).map { it.label })
        assertEquals("$folder/Builds/Zealot.md", view.pinned?.path)
        assertEquals(listOf("$folder/Notes/a.md", "$folder/Notes/b.md"), view.otherNotes)
        assertFalse(view.isEmpty)
        assertTrue(GameGuides.view(page, emptyList(), emptyList()).isEmpty)
        assertNull(GameGuides.view(page, notes, emptyList()).pinned)
    }

    // --- The pin --------------------------------------------------------------------------------

    @Test
    fun `the pin resolves by exact path, case, ending and file name`() {
        val builds = listOf("$folder/Builds/Ember duelist.md", "$folder/Builds/Old/Zealot.md")
        assertEquals(builds[0], GameGuides.pinnedPath("[[$folder/Builds/Ember duelist]]", builds))
        assertEquals(builds[0], GameGuides.pinnedPath("[[${folder.lowercase()}/builds/ember duelist]]", builds))
        assertEquals(builds[1], GameGuides.pinnedPath("[[Old/Zealot|my zealot]]", builds))
        assertEquals(builds[1], GameGuides.pinnedPath("Zealot", builds))
        assertEquals(builds[0], GameGuides.pinnedPath("![[Ember duelist#Stats]]", builds))
        assertNull(GameGuides.pinnedPath("[[Archer]]", builds))
        assertNull(GameGuides.pinnedPath("", builds))
        assertNull(GameGuides.pinnedPath(null, builds))
    }

    @Test
    fun `two builds with the target's name give no pin`() {
        val builds = listOf("$folder/Builds/A/Zealot.md", "$folder/Builds/B/Zealot.md")
        assertNull(GameGuides.pinnedPath("[[Zealot]]", builds))
    }

    @Test
    fun `the pin's value round-trips through its target, the plain form included`() {
        listOf("$folder/Builds/Ember duelist.md", "$folder/Builds/Duelist #2.md", "$folder/Builds/A [b].md").forEach { path ->
            val content = FrontmatterLines.set("---\ntitle: \"Glass Tower\"\n---\n", GamePages.BUILD_KEY, GameGuides.pinValue(path))
            assertEquals(path.removeSuffix(".md"), GameGuides.pinTarget(FrontmatterLines.get(content, GamePages.BUILD_KEY)))
        }
        assertEquals("\"[[$folder/Builds/Ember duelist]]\"", GameGuides.pinValue("$folder/Builds/Ember duelist.md"))
        assertEquals("\"$folder/Builds/Duelist #2\"", GameGuides.pinValue("$folder/Builds/Duelist #2.md"))
    }

    // --- New notes ------------------------------------------------------------------------------

    @Test
    fun `a new note goes into the folder as it is spelled, else the kind's own name`() {
        assertEquals("$folder/builds", GameGuides.folderFor(folder, GuideKind.BUILD, listOf("builds", "Bosses")))
        assertEquals("$folder/Bosses", GameGuides.folderFor(folder, GuideKind.BOSS, listOf("builds", "Bosses")))
        assertEquals("$folder/Quests", GameGuides.folderFor(folder, GuideKind.QUEST, listOf("builds")))
    }

    @Test
    fun `candidate paths number the copies and an empty name gives none`() {
        val paths = GameGuides.candidatePaths("$folder/Builds", "  Ember: duelist ")
        assertEquals("$folder/Builds/Ember duelist.md", paths[0])
        assertEquals("$folder/Builds/Ember duelist (2).md", paths[1])
        assertEquals("$folder/Builds/Ember duelist (3).md", paths[2])
        assertEquals(99, paths.size)
        assertTrue(GameGuides.candidatePaths("$folder/Builds", " :/? ").isEmpty())
    }

    @Test
    fun `a wiki link cleans its alias and refuses a path a link can't hold`() {
        assertEquals("[[$folder/Glass_Tower|Glass Tower]]", GameGuides.wikiLink("$folder/Glass_Tower.md", "Glass Tower"))
        assertEquals("[[$folder/Glass_Tower|Glass Tower II]]", GameGuides.wikiLink("$folder/Glass_Tower.md", "Glass [Tower] | II"))
        assertEquals("[[$folder/Glass_Tower]]", GameGuides.wikiLink("$folder/Glass_Tower.md", "[|]"))
        assertNull(GameGuides.wikiLink("$folder/Tower #2.md", "Tower"))
    }

    @Test
    fun `the form asks for the idea first, then the template's own fields`() {
        assertEquals(listOf("idea"), GameGuides.formFields(null))
        val template = "---\ntitle: \"{{title}}\"\ngame: \"{{game}}\"\n---\n# {{title}}\n{{level}} {{idea}} {{level}} {{weapon}} {{date}}\n"
        assertEquals(listOf("idea", "level", "weapon"), GameGuides.formFields(template))
    }

    private val template = """
        ---
        title: "{{title}}"
        date_created: '2026-11-16'
        date_updated: '2026-11-16'
        type: area
        status: active
        tags:
          - area
          - gaming
          - build
        aliases: []
        game: ''
        idea: ''
        ---
        # ⚔️ {{title}}

        {{idea}}

        ## 📊 Statistiques
    """.trimIndent() + "\n"

    @Test
    fun `a note from the template has its quoted title, game and idea, and today's dates`() {
        val path = "$folder/Builds/Ember duelist.md"
        val note = GameGuides.render(GuideKind.BUILD, page, path, "Ember \"duelist\"", mapOf("idea" to "Bleed\non parry"), template, today.atTime(21, 40))
        assertEquals("Ember \"duelist\"", FrontmatterLines.get(note, "title"))
        assertTrue(note.contains("title: \"Ember \\\"duelist\\\"\"\n"))
        assertTrue(note.contains("game: \"[[$folder/Glass_Tower|Glass Tower]]\"\n"))
        assertTrue(note.contains("idea: \"Bleed on parry\"\n"))
        assertTrue(note.contains("\n\nBleed on parry\n"))
        assertTrue(note.contains("date_created: '2026-12-02'"))
        assertTrue(note.contains("# ⚔️ Ember \"duelist\"\n"))
        assertNull(GamePages.parse(path, note))
    }

    @Test
    fun `in a folder several pages share, a guide is a page's only when its game key links it`() {
        val shared = GamePage("30_Areas/Games/Glass_Tower.md", "Glass Tower", emptyList(), GameTemplate.SOULS_LIKE, GameState.PLAYING, null, null)
        val other = GamePage("30_Areas/Games/Tin_Orchard.md", "Tin Orchard", emptyList(), GameTemplate.OTHER, GameState.BACKLOG, null, null)
        val ember = "---\ntitle: \"Ember\"\ngame: \"[[30_Areas/Games/Glass_Tower|Glass Tower]]\"\n---\n"
        assertTrue(GameGuides.belongsTo(shared, ember))
        assertFalse(GameGuides.belongsTo(other, ember))
        // The bare name links it too; no game key belongs to nobody there.
        assertTrue(GameGuides.belongsTo(other, "---\ngame: \"[[Tin_Orchard]]\"\n---\n"))
        assertFalse(GameGuides.belongsTo(shared, "# Ember\n"))
        // A page with its folder to itself keeps every guide in it.
        assertTrue(GameGuides.belongsTo(page, "# Ember\n"))
    }

    @Test
    fun `the idea skips a frontmatter found as the vault finds it, the legacy hollow one included`() {
        val hollow = "---\n---\ntitle: \"Warden\"\ntags: [gaming, boss]\n---\nPhase two at half health.\n"
        assertEquals("Phase two at half health.", GameGuides.idea(hollow))
        val blankFirst = "\n---\ntitle: \"Warden\"\n---\nStay behind it.\n"
        assertEquals("Stay behind it.", GameGuides.idea(blankFirst))
    }

    @Test
    fun `a template's time is the moment the note is written, never midnight`() {
        val noted = "---\ntitle: x\n---\nNoted on {{date}} at {{time}}\n"
        val note = GameGuides.render(GuideKind.BOSS, page, "$folder/Bosses/Warden.md", "Warden", emptyMap(), noted, today.atTime(21, 40))
        assertTrue(note, note.contains("Noted on 2026-12-02 at 21:40"))
    }

    @Test
    fun `a blank idea is written empty, and a template's game key never makes the note a game page`() {
        val withGameKey = template.replace("aliases: []\n", "aliases: []\ngame_template: other\n")
        val note = GameGuides.render(GuideKind.BUILD, page, "$folder/Builds/Ember.md", "Ember", emptyMap(), withGameKey, today.atTime(21, 40))
        assertTrue(note.contains("idea: ''\n"))
        assertNull(FrontmatterLines.get(note, GamePages.TEMPLATE_KEY))
    }

    @Test
    fun `without a template the note has the vault's frontmatter, its heading and the kind's tags`() {
        val path = "$folder/Bosses/Hollow warden.md"
        val note = GameGuides.render(GuideKind.BOSS, page, path, "Hollow warden", mapOf("idea" to "Stay behind it"), null, today.atTime(21, 40))
        assertTrue(note.startsWith("---\ntitle: \"Hollow warden\"\ndate_created: '2026-12-02'\n"))
        assertEquals(listOf("gaming", "boss"), FrontmatterLines.getList(note, "tags"))
        assertEquals("[[$folder/Glass_Tower|Glass Tower]]", FrontmatterLines.get(note, "game"))
        assertEquals("Stay behind it", FrontmatterLines.get(note, "idea"))
        assertTrue(note.endsWith("---\n\n# Hollow warden\n"))
        assertEquals("Stay behind it", GameGuides.idea(note))
        assertNull(GamePages.parse(path, note))
    }
}
