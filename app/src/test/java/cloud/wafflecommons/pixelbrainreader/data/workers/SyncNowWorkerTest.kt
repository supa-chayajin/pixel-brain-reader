package cloud.wafflecommons.pixelbrainreader.data.workers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Sync tile's job (15.1's QT): the owner's gesture, so it never runs long after it (settled decision #6). */
class SyncNowWorkerTest {

    @Test
    fun `a job held back for minutes doesn't sync any more`() {
        val tap = 1_800_000_000_000L
        assertFalse(SyncNowWorker.late(tap, tap))
        assertFalse(SyncNowWorker.late(tap, tap + 60_000L))
        assertTrue(SyncNowWorker.late(tap, tap + 6 * 60_000L))
        assertTrue("the clock went back: nobody knows when it was", SyncNowWorker.late(tap, tap - 1))
        assertTrue("no time given", SyncNowWorker.late(0L, tap))
    }
}
