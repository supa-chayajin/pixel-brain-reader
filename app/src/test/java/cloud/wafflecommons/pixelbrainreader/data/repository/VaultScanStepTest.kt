package cloud.wafflecommons.pixelbrainreader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

/** A vault scan leaves an unchanged folder's row alone (15.0's review: ~280 folder rows were rewritten by every scan). */
class VaultScanStepTest {

    @Test
    fun `a folder keeps its row while its time stays, and only its time when it moves`() {
        assertEquals(VaultScanStep.UNCHANGED, VaultScanStep.of(isDirectory = true, storedSha = null, storedMtime = 1_000, diskMtime = 1_000))
        assertEquals(VaultScanStep.REFRESH_TIME, VaultScanStep.of(isDirectory = true, storedSha = null, storedMtime = 1_000, diskMtime = 2_000))
        assertEquals(VaultScanStep.REFRESH_TIME, VaultScanStep.of(isDirectory = true, storedSha = null, storedMtime = null, diskMtime = 2_000))
    }

    @Test
    fun `a file is compared when its time moved or it has no fingerprint`() {
        assertEquals(VaultScanStep.UNCHANGED, VaultScanStep.of(isDirectory = false, storedSha = "abc", storedMtime = 1_000, diskMtime = 1_000))
        assertEquals(VaultScanStep.FINGERPRINT, VaultScanStep.of(isDirectory = false, storedSha = "abc", storedMtime = 1_000, diskMtime = 2_000))
        assertEquals(VaultScanStep.FINGERPRINT, VaultScanStep.of(isDirectory = false, storedSha = null, storedMtime = 1_000, diskMtime = 1_000))
        // A file's row whose path is a folder now: compared, so the row becomes the folder's.
        assertEquals(VaultScanStep.FINGERPRINT, VaultScanStep.of(isDirectory = true, storedSha = "abc", storedMtime = 1_000, diskMtime = 1_000))
    }
}
