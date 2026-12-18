package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The device's three roles (15.0's SD1): what the preferences hold, the gate, the neutral id. */
class DeviceRoleTest {

    @After
    fun restore() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        ReadOnlyIndexing.switchedOn = false
    }

    @Test
    fun `14_1's boolean alone says the role`() {
        assertEquals(DeviceKind.PHONE, DeviceRole.roleOf(null, readOnly = false))
        assertEquals(DeviceKind.READ_ONLY, DeviceRole.roleOf(null, readOnly = true))
    }

    @Test
    fun `a kind the boolean agrees with is the role`() {
        assertEquals(DeviceKind.PHONE, DeviceRole.roleOf("phone", readOnly = false))
        assertEquals(DeviceKind.SECOND, DeviceRole.roleOf("second", readOnly = true))
        assertEquals(DeviceKind.READ_ONLY, DeviceRole.roleOf("read_only", readOnly = true))
    }

    @Test
    fun `a login in an older version, which wrote the boolean alone, wins over the kind it left`() {
        assertEquals(DeviceKind.PHONE, DeviceRole.roleOf("second", readOnly = false))
        assertEquals(DeviceKind.PHONE, DeviceRole.roleOf("read_only", readOnly = false))
        assertEquals(DeviceKind.READ_ONLY, DeviceRole.roleOf("phone", readOnly = true))
    }

    @Test
    fun `a kind this version doesn't know never opens the phone's writes`() {
        assertEquals(DeviceKind.READ_ONLY, DeviceRole.roleOf("tablet", readOnly = true))
        assertEquals(DeviceKind.READ_ONLY, DeviceRole.roleOf("", readOnly = true))
    }

    @Test
    fun `the gate follows each role`() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        assertTrue(VaultWriteGate.readOnly)
        assertTrue(VaultWriteGate.secondDevice)
        assertFalse(VaultWriteGate.readOnlyDevice)
        assertTrue("what the phone owns stays refused", VaultWriteGate.refuses())

        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertTrue(VaultWriteGate.readOnly)
        assertFalse(VaultWriteGate.secondDevice)
        assertTrue(VaultWriteGate.readOnlyDevice)

        VaultWriteGate.follow(DeviceKind.PHONE)
        assertFalse(VaultWriteGate.readOnly)
        assertFalse(VaultWriteGate.secondDevice)
        assertFalse(VaultWriteGate.readOnlyDevice)
        assertFalse(VaultWriteGate.refuses())
    }

    @Test
    fun `a login saves the kind and the boolean an older version reads`() {
        val prefs = MemoryPrefs()
        val role = DeviceRole(contextWith(prefs))
        for (kind in DeviceKind.entries) {
            role.apply(kind)
            assertEquals(kind.key, prefs.values["kind"])
            assertEquals(kind != DeviceKind.PHONE, prefs.values["read_only"])
            assertEquals(kind, role.saved())
        }
    }

    @Test
    fun `a second device gets a neutral id once and keeps it at its next login`() {
        val prefs = MemoryPrefs()
        val role = DeviceRole(contextWith(prefs))
        role.apply(DeviceKind.PHONE)
        assertNull("the phone gets none", role.deviceId())

        role.apply(DeviceKind.SECOND)
        val id = role.deviceId()
        assertTrue("8 lowercase hex: $id", id != null && DeviceRole.isDeviceId(id))

        role.apply(DeviceKind.READ_ONLY)
        role.apply(DeviceKind.SECOND)
        assertEquals(id, role.deviceId())
    }

    @Test
    fun `an id is 8 lowercase hex digits whatever the draw`() {
        for (value in listOf(0, 1, -1, Int.MIN_VALUE, Int.MAX_VALUE, 0x00ABCDEF)) {
            val id = DeviceRole.newDeviceId(FixedRandom(value))
            assertTrue("$value gave $id", DeviceRole.isDeviceId(id))
        }
        assertEquals("ffffffff", DeviceRole.newDeviceId(FixedRandom(-1)))
        assertEquals("00abcdef", DeviceRole.newDeviceId(FixedRandom(0x00ABCDEF)))
        assertFalse(DeviceRole.isDeviceId("ABCDEF12"))
        assertFalse(DeviceRole.isDeviceId("abcdef1"))
        assertFalse(DeviceRole.isDeviceId("../abcde"))
    }

    private fun contextWith(prefs: SharedPreferences): Context = mockk(relaxed = true) {
        every { getSharedPreferences(any(), any()) } returns prefs
    }

    private class FixedRandom(private val value: Int) : Random() {
        override fun nextInt(): Int = value
    }

    /** SharedPreferences in memory, enough for DeviceRole. */
    private class MemoryPrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String, defValue: String?): String? = values[key] as String? ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as Boolean? ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putString(key: String, value: String?): SharedPreferences.Editor = put(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = put(key, values)
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = put(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = put(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = put(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = put(key, value)
            override fun remove(key: String): SharedPreferences.Editor = put(key, null)

            override fun clear(): SharedPreferences.Editor {
                values.clear()
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                pending.clear()
            }
        }
    }
}
