package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncDigestK3Test {

    private val lenient = Json { ignoreUnknownKeys = true }

    private val digest = SyncDigest(
        atMillis = 1_000L,
        added = listOf("Inbox/new.md"),
        modified = listOf("20_Projects/plan.md"),
        deleted = listOf("old.md"),
        beforeHead = "aaa",
        afterHead = "bbb"
    )

    @Test
    fun `the notes a sync brought or changed are marked, not the deleted ones`() {
        assertEquals(setOf("Inbox/new.md", "20_Projects/plan.md"), digest.brought)
    }

    @Test
    fun `a note's change carries both heads, and whether the sync added it`() {
        assertEquals(SyncChange("aaa", "bbb", 1_000L, isNew = false), digest.changeFor("20_Projects/plan.md"))
        assertEquals(SyncChange("aaa", "bbb", 1_000L, isNew = true), digest.changeFor("Inbox/new.md"))
        assertNull(digest.changeFor("old.md"))
        assertNull(digest.changeFor("untouched.md"))
    }

    @Test
    fun `a digest saved before 12_20 has no heads, so no note opens on it`() {
        assertNull(digest.copy(beforeHead = null).changeFor("20_Projects/plan.md"))
    }

    @Test
    fun `a moved note is marked, and its history opens on the path it had`() {
        val moved = SyncDigest.of(
            listOf(
                ChangedPath("30_Areas/Plan.md", "rename", "00_Inbox/Plan.md"),
                ChangedPath("Inbox/new.md", "add"),
                ChangedPath("data/x.json", "rename", "data/y.json")
            ),
            atMillis = 1_000L
        ).copy(beforeHead = "aaa", afterHead = "bbb")

        assertEquals(listOf(MovedNote("00_Inbox/Plan.md", "30_Areas/Plan.md")), moved.moved)
        assertEquals(listOf("Inbox/new.md"), moved.added)
        assertEquals(2, moved.total)
        assertEquals(setOf("Inbox/new.md", "30_Areas/Plan.md"), moved.brought)
        assertEquals(
            SyncChange("aaa", "bbb", 1_000L, isNew = false, beforePath = "00_Inbox/Plan.md"),
            moved.changeFor("30_Areas/Plan.md")
        )
        assertNull(moved.changeFor("00_Inbox/Plan.md"))
        assertEquals(listOf("Inbox" to 1, "30_Areas" to 1), moved.folders()) // a tie keeps the order of the lists
    }

    @Test
    fun `a digest saved before 15_0 reads with no moves`() {
        val old = lenient.decodeFromString(
            SyncDigest.serializer(), """{"atMillis":1,"added":["a.md"],"modified":[],"deleted":[]}"""
        )
        assertEquals(emptyList<MovedNote>(), old.moved)
        assertEquals(1, old.total)
    }
}
