package cloud.wafflecommons.pixelbrainreader.data.health

import androidx.health.connect.client.HealthConnectClient
import cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * Recovery history (13.6, SM1): Health Connect answers a foreground app only, so the burns, the
 * weekly review, the console syncs and the widgets read the vault's nights without asking it.
 */
class RecoveryRepositoryTest {

    private val healthConnect = mockk<HealthConnectManager>()
    private val metrics = mockk<HealthMetricsRepository>()
    private val foreground = MutableStateFlow(false)
    private val clock = mockk<AppClock> { every { isInForeground } returns foreground }
    private val repository = RecoveryRepository(healthConnect, metrics, clock)
    private val last = LocalDate.of(2026, 11, 20)

    /** The vault's night: its sleep and resting heart rate as the phone wrote them. */
    private val storedNight = RecoveryDay(date = last, restingHeartRate = 52, sleepMinutes = 420)

    @Before
    fun vault() {
        every { metrics.getMetricsHistoryFlow(last, 3) } returns flowOf(
            listOf(
                DailyHealthMetrics(
                    date = "2026-11-20",
                    steps = 0,
                    sleepDurationMinutes = 420,
                    averageHeartRate = 0,
                    restingHeartRate = 52
                )
            )
        )
    }

    @Test
    fun `in the background the vault's nights come back, and Health Connect is never asked`() = runTest {
        val history = repository.history(last, 3)

        assertEquals(listOf(storedNight), history.nights)
        assertFalse(history.needsPermission)
        verify { healthConnect wasNot Called }
    }

    @Test
    fun `on screen Health Connect's figure wins and the vault fills in`() = runTest {
        foreground.value = true
        every { healthConnect.getSdkStatus() } returns HealthConnectClient.SDK_AVAILABLE
        coEvery { healthConnect.readRecoveryNights(LocalDate.of(2026, 11, 18), last) } returns
            listOf(RecoveryDay(date = last, restingHeartRate = 50))
        coEvery { healthConnect.hasRecoveryPermissions() } returns true

        val history = repository.history(last, 3)

        assertEquals(listOf(RecoveryDay(date = last, restingHeartRate = 50, sleepMinutes = 420)), history.nights)
        assertFalse(history.needsPermission)
    }

    @Test
    fun `on screen a refused read falls back to the vault`() = runTest {
        foreground.value = true
        every { healthConnect.getSdkStatus() } returns HealthConnectClient.SDK_AVAILABLE
        coEvery { healthConnect.readRecoveryNights(any(), any()) } throws SecurityException("not on screen")
        coEvery { healthConnect.hasRecoveryPermissions() } returns false

        val history = repository.history(last, 3)

        assertEquals(listOf(storedNight), history.nights)
        assertTrue(history.needsPermission)
    }
}
