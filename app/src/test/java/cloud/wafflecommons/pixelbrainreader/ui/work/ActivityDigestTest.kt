package cloud.wafflecommons.pixelbrainreader.ui.work

import cloud.wafflecommons.pixelbrainreader.data.sync.MovedNote
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncDigest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 15.0's MV: the digest's counts and its Moved lines (the owner's R35). */
class ActivityDigestTest {

    private val digest = SyncDigest(1L, added = listOf("a.md"), modified = listOf("b.md", "c.md"), deleted = emptyList())

    @Test
    fun `the counts name the moves only when there are some`() {
        assertEquals("1 new, 2 changed, 0 removed", digestCounts(digest))
        assertEquals(
            "1 new, 2 changed, 1 moved, 0 removed",
            digestCounts(digest.copy(moved = listOf(MovedNote("x.md", "y/x.md"))))
        )
    }

    @Test
    fun `a moved note reads as its name, then the path it had`() {
        assertEquals("Plan, was 00_Inbox/Plan", movedLine(MovedNote("00_Inbox/Plan.md", "30_Areas/Plan.md")))
    }
}
