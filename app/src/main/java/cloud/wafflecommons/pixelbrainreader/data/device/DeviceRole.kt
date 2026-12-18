package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import java.util.Locale
import java.util.Random
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What this device is to the vault (15.0's SD1, settled decision #18). The [key]s are persisted:
 * never rename one.
 */
enum class DeviceKind(val key: String) {
    /** The phone: it writes the whole vault (today's board, health, moods, the app's files). */
    PHONE("phone"),

    /**
     * A second writing device: its notes, inbox captures and its own habit and chore logs; what the
     * phone owns stays read-only there.
     */
    SECOND("second"),

    /** A read-only device: it never changes the vault. */
    READ_ONLY("read_only");

    companion object {
        fun fromKey(key: String?): DeviceKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The device's role ([DeviceKind]). Chosen on the login screen and changed only by logging out and
 * back in (with a fresh clone), so it never flips under a running sync. Kept in plain preferences:
 * nothing secret. [VaultWriteGate] follows it for every writer.
 *
 * Before 15.0 the role was a boolean, `read_only`. It is still written, true for anything but the
 * phone, so an older version takes a second device for a read-only one, never for the phone.
 */
@Singleton
class DeviceRole @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** The role saved for the next start, without changing the running one (see [apply]). */
    fun saved(): DeviceKind = load(context)

    /**
     * Saves the role and switches every writer to it at once; the debug indexing switch starts off
     * (IX). A second device gets its neutral id here, once: a later login keeps it.
     */
    fun apply(kind: DeviceKind) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_DEVICE_ID, null)?.takeIf(::isDeviceId)
        prefs.edit {
            putString(KEY_KIND, kind.key)
            putBoolean(KEY_READ_ONLY, kind != DeviceKind.PHONE)
            if (kind == DeviceKind.SECOND && id == null) putString(KEY_DEVICE_ID, newDeviceId())
        }
        VaultWriteGate.follow(kind)
        ReadOnlyIndexing.apply(context, false)
    }

    /**
     * This device's neutral id, the name of a second device's own folder in the vault; null until a
     * login as a second device gives it one.
     */
    fun deviceId(): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DEVICE_ID, null)?.takeIf(::isDeviceId)

    companion object {
        private const val PREFS = "device_role"
        private const val KEY_READ_ONLY = "read_only"
        private const val KEY_KIND = "kind"
        private const val KEY_DEVICE_ID = "device_id"
        private val DEVICE_ID = Regex("[0-9a-f]{8}")

        /** The saved role. `PixelBrainApplication.onCreate` loads it into [VaultWriteGate] first. */
        fun load(context: Context): DeviceKind {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return roleOf(prefs.getString(KEY_KIND, null), prefs.getBoolean(KEY_READ_ONLY, false))
        }

        /**
         * The role the preferences hold. Without a kind (14.x), the boolean says it. A kind this
         * version doesn't know is a newer version's role and reads as read-only. A kind that the
         * boolean contradicts was left by a login in an older version, which wrote the boolean
         * alone: the boolean wins.
         */
        fun roleOf(kindKey: String?, readOnly: Boolean): DeviceKind {
            val older = if (readOnly) DeviceKind.READ_ONLY else DeviceKind.PHONE
            if (kindKey == null) return older
            val kind = DeviceKind.fromKey(kindKey) ?: DeviceKind.READ_ONLY
            return if ((kind != DeviceKind.PHONE) == readOnly) kind else older
        }

        /** A neutral id: 8 lowercase hex digits, random, never derived from a name. */
        fun newDeviceId(random: Random = SecureRandom()): String = "%08x".format(Locale.ROOT, random.nextInt())

        fun isDeviceId(id: String): Boolean = DEVICE_ID.matches(id)
    }
}
