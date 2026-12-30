package cloud.wafflecommons.pixelbrainreader.data.guard

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The guard's settings, in encrypted preferences on this device only. The deny-list names exactly
 * what must never reach the git remote, so it can't live in the vault.
 */
@Singleton
class GuardStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** True when the stored settings couldn't be read and the guard started again from defaults. */
    @Volatile
    var wasReset: Boolean = false
        private set

    // Keystore-backed: created on first use (off the main thread), never at injection.
    private val prefs: SharedPreferences by lazy {
        try {
            create()
        } catch (e: Exception) {
            Log.e(TAG, "Guard settings unreadable; starting again from defaults", e)
            context.deleteSharedPreferences(FILE)
            wasReset = true
            create()
        }
    }

    fun load(): GuardSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return GuardSettings()
        return try {
            json.decodeFromString(GuardSettings.serializer(), raw)
        } catch (e: Exception) {
            Log.e(TAG, "Guard settings unparseable; starting again from defaults", e)
            wasReset = true
            GuardSettings()
        }
    }

    fun save(settings: GuardSettings) {
        prefs.edit(commit = true) { putString(KEY_SETTINGS, json.encodeToString(GuardSettings.serializer(), settings)) }
    }

    /** True once this device holds the phone's list, read from its code (15.0's SD4): a second device commits only then. */
    fun hasPhoneList(): Boolean = phoneListAt() != null

    /** When this device last read its phone's list, null before the first read (15.0's SD4). */
    fun phoneListAt(): Long? = prefs.getLong(KEY_PHONE_LIST_AT, 0L).takeIf { it > 0L }

    /**
     * What this device has from its phone's list alone (15.1's GL): the next read replaces it. Empty before
     * the first read, and for a list 15.0 read, which didn't keep it: its names count as this device's own.
     */
    fun phoneGave(): GuardListCode.PhoneList {
        val raw = prefs.getString(KEY_PHONE_GAVE, null) ?: return GuardListCode.PhoneList()
        return try {
            json.decodeFromString(GuardListCode.PhoneList.serializer(), raw)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "What the phone gave is unreadable (${e.javaClass.simpleName}); its names stay as this device's own")
            GuardListCode.PhoneList()
        }
    }

    /** The settings with the phone's list in, what it alone [gave], and the moment it was read, in one write. */
    fun savePhoneList(settings: GuardSettings, gave: GuardListCode.PhoneList, atMillis: Long) {
        prefs.edit(commit = true) {
            putString(KEY_SETTINGS, json.encodeToString(GuardSettings.serializer(), settings))
            putString(KEY_PHONE_GAVE, json.encodeToString(GuardListCode.PhoneList.serializer(), gave))
            putLong(KEY_PHONE_LIST_AT, atMillis)
        }
    }

    /**
     * The phone's list is no longer this device's (another vault): the [settings] left without it, in one
     * write. What the phone [gave] of them is kept, so the next read still replaces it.
     */
    fun forgetPhoneList(settings: GuardSettings, gave: GuardListCode.PhoneList) {
        prefs.edit(commit = true) {
            putString(KEY_SETTINGS, json.encodeToString(GuardSettings.serializer(), settings))
            putString(KEY_PHONE_GAVE, json.encodeToString(GuardListCode.PhoneList.serializer(), gave))
            remove(KEY_PHONE_LIST_AT)
        }
    }

    private fun create(): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        FILE,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private companion object {
        const val TAG = "GuardStore"
        const val FILE = "confidentiality_guard"
        const val KEY_SETTINGS = "settings"
        const val KEY_PHONE_LIST_AT = "phone_list_at"
        const val KEY_PHONE_GAVE = "phone_gave"
    }
}
