package cloud.wafflecommons.pixelbrainreader.data.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/**
 * A day's read (13.6, SM1): a read Health Connect refuses — the app left the screen, no grant left —
 * is a [HealthReadRefusedException], never a day of zeros the sync would write over the measured one.
 */
class HealthConnectManagerTest {

    private val permissions = mockk<PermissionController>()
    private val client = mockk<HealthConnectClient> { every { permissionController } returns this@HealthConnectManagerTest.permissions }
    private val manager = spyk(HealthConnectManager(mockk(relaxed = true))).also {
        every { it.healthConnectClient } returns client
    }
    private val day = LocalDate.of(2026, 11, 20)
    private val steps = HealthPermission.getReadPermission(StepsRecord::class)

    private suspend fun assertRefused() {
        try {
            manager.getDailyMetrics(day)
            fail("expected a refusal")
        } catch (expected: HealthReadRefusedException) {
            // The caller writes nothing.
        }
    }

    @Test
    fun `a permission query that fails is a refusal`() = runTest {
        coEvery { permissions.getGrantedPermissions() } throws SecurityException("not on screen")

        assertRefused()
    }

    @Test
    fun `no grant left is a refusal, not a day of zeros`() = runTest {
        coEvery { permissions.getGrantedPermissions() } returns emptySet()

        assertRefused()
    }

    @Test
    fun `a read Health Connect refuses makes the whole day a refusal`() = runTest {
        coEvery { permissions.getGrantedPermissions() } returns setOf(steps)
        coEvery { client.aggregate(any()) } throws SecurityException("not on screen")

        assertRefused()
    }

    @Test
    fun `any other failure leaves that figure at 0 and returns the day`() = runTest {
        coEvery { permissions.getGrantedPermissions() } returns setOf(steps)
        coEvery { client.aggregate(any()) } throws IOException("one record type unreadable")

        val metrics = manager.getDailyMetrics(day)

        assertEquals("2026-11-20", metrics.date)
        assertEquals(0L, metrics.steps)
    }

    @Test
    fun `a granted read gives its figure`() = runTest {
        val result = mockk<AggregationResult> { every { get(StepsRecord.COUNT_TOTAL) } returns 8_421L }
        coEvery { permissions.getGrantedPermissions() } returns setOf(steps)
        coEvery { client.aggregate(any()) } returns result

        assertEquals(8_421L, manager.getDailyMetrics(day).steps)
    }
}
