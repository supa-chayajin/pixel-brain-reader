package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** IX (15.0): the read-only device's debug indexing switch. Unit tests run as a debug build. */
class ReadOnlyIndexingTest {

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        ReadOnlyIndexing.switchedOn = false
    }

    @Test
    fun `only a debug build on a read-only device with the switch on indexes under it`() {
        for (debug in listOf(false, true)) for (readOnly in listOf(false, true)) for (on in listOf(false, true)) {
            assertEquals("debug=$debug readOnly=$readOnly on=$on", debug && readOnly && on, ReadOnlyIndexing.allows(debug, readOnly, on))
        }
    }

    @Test
    fun `only a debug build on a read-only device offers the switch`() {
        assertTrue(ReadOnlyIndexing.offeredIn(debugBuild = true, readOnly = true))
        assertFalse(ReadOnlyIndexing.offeredIn(debugBuild = false, readOnly = true))
        assertFalse(ReadOnlyIndexing.offeredIn(debugBuild = true, readOnly = false))
        assertFalse(ReadOnlyIndexing.offeredIn(debugBuild = false, readOnly = false))
    }

    @Test
    fun `a login turns the switch off, whatever the role`() {
        val role = DeviceRole(mockk<Context>(relaxed = true))
        for (kind in DeviceKind.entries) {
            ReadOnlyIndexing.switchedOn = true
            role.apply(kind)
            assertFalse(ReadOnlyIndexing.switchedOn)
            assertEquals(kind != DeviceKind.PHONE, VaultWriteGate.readOnly)
        }
    }

    @Test
    fun `a writing device always indexes and is never offered the switch`() {
        assertTrue(ReadOnlyIndexing.indexes)
        assertFalse(ReadOnlyIndexing.offered)
        ReadOnlyIndexing.switchedOn = true
        assertTrue(ReadOnlyIndexing.indexes)
        assertFalse(ReadOnlyIndexing.active)
    }

    @Test
    fun `a read-only device indexes only under the switch`() {
        VaultWriteGate.readOnly = true
        assertTrue(ReadOnlyIndexing.offered)
        assertFalse(ReadOnlyIndexing.active)
        assertFalse(ReadOnlyIndexing.indexes)
        ReadOnlyIndexing.switchedOn = true
        assertTrue(ReadOnlyIndexing.active)
        assertTrue(ReadOnlyIndexing.indexes)
        // The switch never makes the device a writer.
        assertTrue(VaultWriteGate.readOnly)
    }

    @Test
    fun `private notes never enter a read-only device's index, whatever the preference says`() {
        assertTrue(ReadOnlyIndexing.privateNotesAllowed(readOnly = false, privateSwitchOn = true))
        assertFalse(ReadOnlyIndexing.privateNotesAllowed(readOnly = false, privateSwitchOn = false))
        assertFalse(ReadOnlyIndexing.privateNotesAllowed(readOnly = true, privateSwitchOn = true))
        assertFalse(ReadOnlyIndexing.privateNotesAllowed(readOnly = true, privateSwitchOn = false))
        VaultWriteGate.readOnly = true
        ReadOnlyIndexing.switchedOn = true
        assertFalse(ReadOnlyIndexing.privateNotes(privateSwitchOn = true))
    }
}
