package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.health.connect.client.HealthConnectClient
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings › Health Connect's Older history row (13.6, SM1): on every writing device, saying why it can't act. */
class OlderHistoryLineTest {

    private val available = HealthConnectClient.SDK_AVAILABLE

    @Test
    fun `the row says why it can't act, else what it allows`() {
        assertEquals("Checking…", olderHistoryLine(HealthStatus()))
        assertEquals("Connect Health Connect first", olderHistoryLine(HealthStatus(sdk = available)))
        assertEquals(
            "This phone's Health Connect doesn't offer it",
            olderHistoryLine(HealthStatus(sdk = available, granted = true, historyAvailable = false))
        )
        assertEquals(
            "Health Connect shares nothing older than 30 days before you first connected",
            olderHistoryLine(HealthStatus(sdk = available, granted = true, historyAvailable = true))
        )
        assertEquals(
            "Life Stats, Wrapped and experiments can read your whole health history",
            olderHistoryLine(HealthStatus(sdk = available, granted = true, historyAvailable = true, historyGranted = true))
        )
    }
}
