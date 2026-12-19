package cloud.wafflecommons.pixelbrainreader.data.brainmap

import org.junit.Assert.assertEquals
import org.junit.Test

class ClusterNamesTest {

    @Test
    fun `the group lives in the deepest folder that still holds half its notes`() {
        val members = listOf(
            "20_Projects/21_Garden_Planner/Seeds.md",
            "20_Projects/21_Garden_Planner/Beds.md",
            "20_Projects/21_Garden_Planner/Notes/Soil.md",
            "20_Projects/23_Other/Thing.md",
            "30_Areas/Garden.md"
        )

        assertEquals("20_Projects/21_Garden_Planner", ClusterNames.folderOf(members))
    }

    @Test
    fun `a group inside a project is named by the project, never by its subfolder`() {
        val members = listOf(
            "20_Projects/21_Garden_Planner/Repo/docs/gateway.md",
            "20_Projects/21_Garden_Planner/Repo/docs/log.md",
            "20_Projects/21_Garden_Planner/Repo/README.md"
        )

        assertEquals("20_Projects/21_Garden_Planner", ClusterNames.folderOf(members))
        assertEquals("Garden Planner", ClusterNames.name(members, members))
    }

    @Test
    fun `outside the projects a group goes as deep as half its notes`() {
        val members = listOf("30_Areas/Health/Running/Plan.md", "30_Areas/Health/Running/Shoes.md", "30_Areas/Health/Sleep.md")

        assertEquals("30_Areas/Health/Running", ClusterNames.folderOf(members))
    }

    @Test
    fun `a group spread over a top folder's subfolders stays at that top folder`() {
        val members = listOf(
            "30_Areas/Health/A.md",
            "30_Areas/Money/B.md",
            "30_Areas/Home/C.md",
            "00_Inbox/D.md"
        )

        assertEquals("30_Areas", ClusterNames.folderOf(members))
    }

    @Test
    fun `the top folder most notes sit under names the group even short of half`() {
        val members = listOf("40_Resources/A.md", "40_Resources/B.md", "00_Inbox/C.md", "30_Areas/D.md", "20_Projects/E.md")

        assertEquals("40_Resources", ClusterNames.folderOf(members))
    }

    @Test
    fun `notes at the vault's root name the group after the root`() {
        val members = listOf("Ideas.md", "Plans.md", "00_Inbox/Plan B.md")

        assertEquals("", ClusterNames.folderOf(members))
        assertEquals("Vault root · plans", ClusterNames.name(members + "Plans again.md", members + "Plans again.md"))
    }

    @Test
    fun `the name is the folder as people say it, then the titles' two best words`() {
        val members = listOf(
            "20_Projects/21_Garden_Planner/Seed order.md",
            "20_Projects/21_Garden_Planner/Seed calendar.md",
            "20_Projects/21_Garden_Planner/Raised bed layout.md",
            "20_Projects/21_Garden_Planner/Raised bed soil.md",
            "20_Projects/21_Garden_Planner/Compost.md"
        )

        assertEquals("Garden Planner · bed, raised", ClusterNames.name(members, members))
    }

    @Test
    fun `a word common all over the map weighs less than one this group alone uses`() {
        val members = listOf(
            "30_Areas/Plan seeds.md", "30_Areas/Plan beds.md", "30_Areas/Tomato seeds.md", "30_Areas/Tomato beds.md", "30_Areas/Tomato soil.md"
        )
        val elsewhere = (1..20).map { "00_Inbox/Plan $it.md" }

        val words = ClusterNames.words(members, members + elsewhere, skip = emptySet())

        assertEquals(listOf("tomato", "beds"), words)
    }

    @Test
    fun `fillers, the folder's own words and one-off words never name a group`() {
        val members = listOf(
            "30_Areas/Garden/The garden seeds.md",
            "30_Areas/Garden/The garden beds.md",
            "30_Areas/Garden/README.md",
            "30_Areas/Garden/Readme copy.md",
            "30_Areas/Garden/Tomatoes.md"
        )

        assertEquals("Garden", ClusterNames.name(members, members))
    }

    @Test
    fun `accents and case don't split a word, which keeps its most used spelling`() {
        val members = listOf("A/Réunion budget.md", "A/réunion équipe.md", "A/Reunion bilan.md")

        assertEquals(listOf("réunion"), ClusterNames.words(members, members, skip = emptySet()))
    }

    @Test
    fun `words need three letters, numbers and short codes don't count`() {
        assertEquals(
            listOf("next", "actions", "atelier", "été"),
            ClusterNames.tokens("Q4 v14 Next_Actions l'atelier 2026-05-01 Été")
        )
    }

    @Test
    fun `a name given twice is numbered`() {
        val first = listOf("30_Areas/A.md", "30_Areas/B.md")
        val second = listOf("30_Areas/C.md", "30_Areas/D.md")

        assertEquals(listOf("Areas", "Areas 2"), ClusterNames.names(listOf(first, second), first + second))
    }

    @Test
    fun `a title is the file's name without its extension`() {
        assertEquals("Note", ClusterNames.title("a/b/Note.md"))
        assertEquals("Note", ClusterNames.title("Note.MD"))
        assertEquals("archive.tar", ClusterNames.title("x/archive.tar"))
    }

    @Test
    fun `folding drops accents and case`() {
        assertEquals("reunion d'equipe", ClusterNames.fold("Réunion d'Équipe"))
    }
}
