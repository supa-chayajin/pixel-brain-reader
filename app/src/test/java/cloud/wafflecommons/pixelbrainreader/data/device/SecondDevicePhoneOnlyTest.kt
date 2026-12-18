package cloud.wafflecommons.pixelbrainreader.data.device

import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.JsonConflictSummary
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogFormat
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth

/**
 * 15.0's SD6: what stays the phone's on a second device (the mission log, among others), and the
 * lines that name this device's role.
 */
class SecondDevicePhoneOnlyTest {

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    @Test
    fun `the lines name each role`() {
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertEquals("read-only device", VaultWriteGate.roleName)
        assertEquals("this phone", VaultWriteGate.thisDevice)
        assertEquals("Read-only device: add games on your phone.", VaultWriteGate.onYourPhone("add games on your phone."))

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertEquals("second device", VaultWriteGate.roleName)
        assertEquals("this device", VaultWriteGate.thisDevice)
        assertEquals("Add games on your phone.", VaultWriteGate.onYourPhone("add games on your phone."))
        assertEquals("PlayStation syncs on your phone.", VaultWriteGate.onYourPhone("PlayStation syncs on your phone."))
    }

    @Test
    fun `a refusal's default message names the role`() {
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertEquals("This device is read-only: it never changes the vault.", ReadOnlyDeviceException().message)

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertEquals(VaultWriteGate.SECOND_DEVICE_REFUSAL, ReadOnlyDeviceException().message)
    }

    @Test
    fun `a second device reads no mission log, the phone its month`() = runTest {
        val month = YearMonth.of(2026, 12)
        val path = MissionLogFormat.pathFor(MissionLogSettings(), month)
        val entry = LogEntry(at = LocalDateTime.of(2026, 12, 18, 9, 30), kind = LogKind.DECISION, text = "Garder la file d'attente")
        val files = mockk<FileRepository> {
            coEvery { readFile(any()) } returns null
            coEvery { readFile(path) } returns MissionLogFormat.insert("", entry)
        }
        val modes = mockk<ModesRepository> { every { config } returns MutableStateFlow(ModesConfig()) }
        val log = MissionLogRepository(mockk(relaxed = true), files, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), dagger.Lazy { modes })

        assertEquals(listOf("Garder la file d'attente"), log.entries(month).map { it.text })

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertTrue(log.entries(month).isEmpty())
        assertTrue(log.entriesBetween(month.atDay(1), month.atEndOfMonth()).isEmpty())
    }

    @Test
    fun `a sync conflict's summary calls a second device this device`() {
        assertEquals("Deleted on this phone, kept on GitHub.", JsonConflictSummary.of(null, "{}"))

        VaultWriteGate.follow(DeviceKind.SECOND)
        assertEquals("Deleted on this device, kept on GitHub.", JsonConflictSummary.of(null, "{}"))
        assertEquals("This device's copy isn't valid JSON.", JsonConflictSummary.of("{oops", "{}"))
    }
}
