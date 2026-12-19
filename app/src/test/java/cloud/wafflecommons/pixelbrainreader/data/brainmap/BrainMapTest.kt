package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.ai.IndexedChunk
import cloud.wafflecommons.pixelbrainreader.data.brainmap.MapLayoutTest.Companion.threeGroups
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingTableSignature
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BrainMapTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `daily notes, worklogs, private and People notes stay off the map`() {
        assertTrue(BrainMapNotes.onMap("30_Areas/Garden.md"))
        assertTrue(BrainMapNotes.onMap("20_Projects/21_App/Repo/README.md"))
        assertTrue(BrainMapNotes.onMap("Root note.MD"))
        assertFalse(BrainMapNotes.onMap("10_Journal/2026-12-18.md"))
        assertFalse(BrainMapNotes.onMap("90_Archives/91_Journal/2025/2025-03-04.md"))
        assertFalse(BrainMapNotes.onMap("20_Projects/21_App/Worklog/2026-12-18.md"))
        assertFalse(BrainMapNotes.onMap("${cloud.wafflecommons.pixelbrainreader.data.modes.Visibility.PRIVATE_FOLDER}/Thoughts.md"))
        assertFalse(BrainMapNotes.onMap("${cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema.PEOPLE_FOLDER}person-0a1b2c3d.md"))
        assertFalse(BrainMapNotes.onMap("30_Areas/Picture.png"))
        assertFalse(BrainMapNotes.onMap(".claude/commands/review.md"))
        assertFalse(BrainMapNotes.onMap("20_Projects/21_App/.github/ISSUE.md"))
    }

    @Test
    fun `a note's top folder is its first folder, the root being empty`() {
        assertEquals("20_Projects", BrainMapNotes.topFolder("20_Projects/21_App/README.md"))
        assertEquals("", BrainMapNotes.topFolder("Root note.md"))
    }

    @Test
    fun `each note's meaning is the normalised mean of its passages, private ones left out`() {
        val chunks = listOf(
            IndexedChunk("1", "b.md", false, floatArrayOf(1f, 0f)),
            IndexedChunk("2", "b.md", false, floatArrayOf(0f, 1f)),
            IndexedChunk("3", "a.md", false, floatArrayOf(0f, 2f)),
            IndexedChunk("4", "a.md", true, floatArrayOf(5f, 0f)),
            IndexedChunk("5", "skip.md", false, floatArrayOf(1f, 1f)),
            IndexedChunk("6", "c.md", false, floatArrayOf(0f, 0f)),
            IndexedChunk("7", "b.md", false, floatArrayOf(1f, 0f, 0f))
        )

        val means = BrainMapBuilder.means(chunks) { it != "skip.md" }

        assertEquals(listOf("a.md", "b.md"), means.map { it.path })
        assertArrayEquals(floatArrayOf(0f, 1f), means[0].vector, 1e-6f)
        assertArrayEquals(floatArrayOf(0.70710677f, 0.70710677f), means[1].vector, 1e-6f)
    }

    private val signature = EmbeddingTableSignature(count = 60, newest = 1_000L, total = 9_000L)

    private fun notesOf(vectors: List<FloatArray>) = vectors.mapIndexed { i, v -> NoteVector("30_Areas/Note %02d.md".format(i), v) }

    @Test
    fun `the map places every note, groups it, and lists its nearest notes`() = runTest {
        val (vectors, _) = threeGroups(perGroup = 10, seed = 12)

        val map = BrainMapBuilder.build(notesOf(vectors), signature, previous = null, workers = 3)

        assertEquals(30, map.notes.size)
        assertTrue(map.drawnFrom(signature))
        assertEquals(MapClusters.countFor(30), map.groups)
        map.notes.forEachIndexed { i, note ->
            assertTrue(note.x.isFinite() && note.y.isFinite())
            assertEquals(minOf(BrainMapBuilder.NEAR_KEPT, map.notes.size - 1), note.near.size)
            assertFalse(i in note.near)
        }
        val again = BrainMapBuilder.build(notesOf(vectors), signature, previous = null, workers = 1)
        assertEquals(map, again)
    }

    @Test
    fun `a map drawn again keeps its groups where they were`() = runTest {
        for (seed in 1L..4L) {
            val (vectors, truth) = threeGroups(perGroup = 15, seed = seed)
            val first = BrainMapBuilder.build(notesOf(vectors), signature, previous = null, workers = 2)

            val again = BrainMapBuilder.build(notesOf(vectors), signature, previous = first, workers = 2)

            val shown = FloatArray(2 * first.notes.size) { if (it % 2 == 0) first.notes[it / 2].x else first.notes[it / 2].y }
            val shownAgain = FloatArray(2 * again.notes.size) { if (it % 2 == 0) again.notes[it / 2].x else again.notes[it / 2].y }
            val all = vectors.indices.toList()
            val reach = all.maxOf { MapLayoutTest.distance(shown, it, MapLayoutTest.centre(shown, all)) }
            for (g in 0 until 3) {
                val members = truth.indices.filter { truth[it] == g }
                val before = MapLayoutTest.centre(shown, members)
                val after = MapLayoutTest.centre(shownAgain, members)
                assertTrue("seed $seed group $g", kotlin.math.hypot(before.first - after.first, before.second - after.second) < reach / 3)
            }
        }
    }

    @Test
    fun `each note keeps more nearest notes than the layout reads, so a hidden group still leaves five`() = runTest {
        val (vectors, truth) = threeGroups(perGroup = 15, seed = 5)
        val notes = notesOf(vectors)
        val map = BrainMapBuilder.build(notes, signature, previous = null, workers = 2)
        // Note 0's own group, which holds its 14 nearest notes, hidden but for note 0.
        val hidden = notes.filterIndexed { i, _ -> i != 0 && truth[i] == truth[0] }.map { it.path }.toSet()

        val shown = ShownMaps.of(map, visible = { it !in hidden }, hiddenFolders = emptySet(), recent = emptySet())

        map.notes.forEach { assertEquals(BrainMapBuilder.NEAR_KEPT, it.near.size) }
        val zero = shown.indexOf(notes[0].path)
        assertEquals(ShownMaps.NEIGHBOURS, shown.near[zero].size)
        assertTrue(shown.near[zero].none { shown.paths[it] in hidden })
        assertEquals(-1, shown.indexOf(hidden.first()))
    }

    @Test
    fun `a map that still names a moved note is drawn again, though the index's signature is the same`() {
        val map = mapOf(MapNote("00_Inbox/Idea.md", 0f, 0f, 0), MapNote("30_Areas/Plan.md", 1f, 1f, 0))
        val same = EmbeddingTableSignature(count = 2, newest = 5L, total = 7L)

        assertTrue(map.isFor(same, setOf("00_Inbox/Idea.md", "30_Areas/Plan.md", "Daily.md")))
        assertFalse(map.isFor(same, setOf("30_Areas/Idea.md", "30_Areas/Plan.md")))
        assertFalse(map.isFor(EmbeddingTableSignature(count = 3, newest = 5L, total = 7L), setOf("00_Inbox/Idea.md", "30_Areas/Plan.md")))
    }

    @Test
    fun `a map that can't be written is only logged`() {
        val cache = BrainMapCache(temp.newFile("not a folder"))

        cache.write(mapOf(MapNote("A.md", 0f, 0f, 0)))

        assertNull(cache.read())
    }

    @Test
    fun `an empty index draws an empty map that remembers the index`() = runTest {
        val empty = EmbeddingTableSignature(0, null, null)

        val map = BrainMapBuilder.build(emptyList(), empty, previous = null, workers = 4)

        assertTrue(map.notes.isEmpty())
        assertTrue(map.drawnFrom(empty))
        assertFalse(map.drawnFrom(signature))
    }

    @Test
    fun `the map as last drawn comes back from its file`() = runTest {
        val cache = BrainMapCache(temp.root)
        val (vectors, _) = threeGroups(perGroup = 4, seed = 2)
        val map = BrainMapBuilder.build(notesOf(vectors), signature, previous = null, workers = 2)

        assertNull(cache.read())
        cache.write(map)

        assertEquals(map, cache.read())
        assertFalse(File(temp.root, "${BrainMapCache.FILE_NAME}.tmp").exists())
    }

    @Test
    fun `a map file an older version drew, or one that can't be read, is drawn again`() {
        val cache = BrainMapCache(temp.root)
        val file = File(temp.root, BrainMapCache.FILE_NAME)

        file.writeText("""{"version":0,"count":3,"notes":[]}""")
        assertNull(cache.read())
        file.writeText("{not json")
        assertNull(cache.read())
    }

    private fun mapOf(vararg notes: MapNote) = BrainMap(count = notes.size, newest = 5L, total = 7L, groups = 2, notes = notes.toList())

    @Test
    fun `a screen shows the notes its mode and chips leave, and only they name the groups`() {
        val map = mapOf(
            MapNote("20_Projects/Client/Budget plan.md", 0f, 0f, 0, listOf(1, 2)),
            MapNote("20_Projects/Client/Budget review.md", 1f, 0f, 0, listOf(0, 2)),
            MapNote("30_Areas/Garden/Seed plan.md", 5f, 5f, 1, listOf(3, 0)),
            MapNote("30_Areas/Garden/Seed order.md", 6f, 5f, 1, listOf(2, 4)),
            MapNote("Inbox idea.md", 9f, 9f, 1, listOf(3))
        )

        val shown = ShownMaps.of(map, visible = { !it.startsWith("20_Projects/Client") }, hiddenFolders = emptySet(), recent = setOf("30_Areas/Garden/Seed order.md"))

        assertEquals(listOf("30_Areas/Garden/Seed plan.md", "30_Areas/Garden/Seed order.md", "Inbox idea.md"), shown.paths)
        assertEquals(listOf("Seed plan", "Seed order", "Inbox idea"), shown.titles)
        assertEquals(listOf(false, true, false), shown.recent.toList())
        assertArrayEquals(intArrayOf(1), shown.near[0])
        assertArrayEquals(intArrayOf(0, 2), shown.near[1])
        assertEquals(listOf(1), shown.labels.map { it.group })
        assertEquals("Garden · seed", shown.labels.single().name)
        assertEquals(2, shown.groupCount)
        assertEquals(listOf("30_Areas", ""), shown.folders.map { it.folder })
        assertEquals(listOf("Areas", "Vault root"), shown.folders.map { it.label })
    }

    @Test
    fun `a folder turned off leaves the map but keeps its chip`() {
        val map = mapOf(
            MapNote("30_Areas/A.md", 0f, 0f, 0, listOf(1)),
            MapNote("00_Inbox/B.md", 1f, 1f, 1, listOf(0))
        )

        val shown = ShownMaps.of(map, visible = { true }, hiddenFolders = setOf("30_Areas"), recent = emptySet())

        assertEquals(listOf("00_Inbox/B.md"), shown.paths)
        assertEquals(0, shown.near.single().size)
        assertEquals(listOf("00_Inbox" to true, "30_Areas" to false), shown.folders.map { it.folder to it.shown })
        assertEquals(listOf(1, 1), shown.folders.map { it.notes })
    }

    @Test
    fun `a held note draws lines to its five nearest shown notes at most`() {
        val notes = (0 until 9).map { i -> MapNote("30_Areas/N$i.md", i.toFloat(), 0f, 0, (0 until 9).filter { it != i }) }

        val shown = ShownMaps.of(BrainMap(count = 9, groups = 1, notes = notes), visible = { it != "30_Areas/N1.md" }, emptySet(), emptySet())

        assertArrayEquals(intArrayOf(1, 2, 3, 4, 5), shown.near[0])
    }
}
