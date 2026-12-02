package cloud.wafflecommons.pixelbrainreader.data.usecase

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.health.DailyHealthMetrics
import cloud.wafflecommons.pixelbrainreader.data.health.HealthConnectManager
import cloud.wafflecommons.pixelbrainreader.data.health.HealthReadRefusedException
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HealthMetricsRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/**
 * The day's health JSON (13.6, SM1): Health Connect answers a foreground app only, and a refused
 * read is never written — its zeros would erase the day's measured figures.
 */
class SyncHealthDataUseCaseTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val healthConnect = mockk<HealthConnectManager>()
    private val files = mockk<FileRepository>(relaxed = true)
    private val metrics = mockk<HealthMetricsRepository>(relaxed = true)
    private val widgets = mockk<WidgetUpdateManager>(relaxed = true)
    private val foreground = MutableStateFlow(true)
    private val clock = mockk<AppClock> { every { isInForeground } returns foreground }
    private val day = LocalDate.of(2026, 11, 20)
    private val measured = DailyHealthMetrics(date = "2026-11-20", steps = 8_421, sleepDurationMinutes = 430, averageHeartRate = 61)
    private lateinit var useCase: SyncHealthDataUseCase

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        // No legacy folder in this filesDir: the one-shot migration has nothing to move.
        val context = mockk<Context> { every { filesDir } returns temp.root }
        every { healthConnect.checkAvailability() } returns HealthConnectClient.SDK_AVAILABLE
        useCase = SyncHealthDataUseCase(healthConnect, files, metrics, widgets, context, clock)
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun assertNothingWritten() {
        coVerify(exactly = 0) { files.saveFileLocally(any(), any()) }
        verify(exactly = 0) { metrics.notifyChanged() }
    }

    @Test
    fun `from the background Health Connect isn't asked and nothing is written`() = runTest {
        foreground.value = false

        val result = useCase(day)

        assertTrue(result.exceptionOrNull() is HealthReadRefusedException)
        coVerify(exactly = 0) { healthConnect.getDailyMetrics(any()) }
        assertNothingWritten()
    }

    @Test
    fun `a refused read writes nothing`() = runTest {
        coEvery { healthConnect.getDailyMetrics(day) } throws HealthReadRefusedException()

        val result = useCase(day)

        assertTrue(result.exceptionOrNull() is HealthReadRefusedException)
        assertNothingWritten()
    }

    @Test
    fun `the app leaving the screen during the read writes nothing`() = runTest {
        coEvery { healthConnect.getDailyMetrics(day) } coAnswers {
            foreground.value = false
            measured
        }

        val result = useCase(day)

        assertTrue(result.exceptionOrNull() is HealthReadRefusedException)
        assertNothingWritten()
    }

    @Test
    fun `on screen the day's figures are written and the screens told`() = runTest {
        coEvery { healthConnect.getDailyMetrics(day) } returns measured

        val result = useCase(day)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { files.saveFileLocally("10_Journal/data/health/metrics/2026-11-20.json", any()) }
        verify(exactly = 1) { metrics.notifyChanged() }
    }
}
