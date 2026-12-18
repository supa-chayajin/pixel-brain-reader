package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import androidx.core.content.edit
import cloud.wafflecommons.pixelbrainreader.BuildConfig

/**
 * IX (15.0, the owner's R17): on a read-only device, in a debug build only, a device-only switch lets
 * the device embed the notes and the days into its OWN Room database, never the vault, so Days like
 * this and the brain map are tuned on real notes before a signed build. Gemini Nano, Chat, Coach, the
 * private notes and every vault write stay off (settled decision #18): this switch never touches
 * [VaultWriteGate.readOnly]. A release build neither offers it nor honours a stale value.
 *
 * Kept in plain preferences and read synchronously, like [DeviceRole], so a worker started in a fresh
 * process sees it at once. `PixelBrainApplication.onCreate` loads it right after the role; a login
 * turns it off ([DeviceRole.apply]).
 */
object ReadOnlyIndexing {

    /** The saved switch, as loaded at start or set since. */
    @Volatile
    var switchedOn: Boolean = false

    /** The rule: a debug build, a read-only device and the switch. */
    fun allows(debugBuild: Boolean, readOnly: Boolean, on: Boolean): Boolean = debugBuild && readOnly && on

    /** The switch applies now: a read-only device in a debug build, the switch on. */
    val active: Boolean
        get() = allows(BuildConfig.DEBUG, VaultWriteGate.readOnly, switchedOn)

    /** This device embeds notes and days: every writing device, a read-only one only under the switch. */
    val indexes: Boolean
        get() = !VaultWriteGate.readOnly || active

    /** The switch is offered: a debug build on a read-only device. */
    val offered: Boolean
        get() = offeredIn(BuildConfig.DEBUG, VaultWriteGate.readOnly)

    /** The rule behind [offered], pure: a release build never offers the switch. */
    fun offeredIn(debugBuild: Boolean, readOnly: Boolean): Boolean = debugBuild && readOnly

    /**
     * Private notes may enter the index or the days (#20: the owner's switch), never on a read-only
     * device: its debug switch indexes the public notes only, whatever a stale preference says.
     */
    fun privateNotesAllowed(readOnly: Boolean, privateSwitchOn: Boolean): Boolean = !readOnly && privateSwitchOn

    /** [privateNotesAllowed] for this device. */
    fun privateNotes(privateSwitchOn: Boolean): Boolean = privateNotesAllowed(VaultWriteGate.readOnly, privateSwitchOn)

    /** The saved switch; always off in a release build. */
    fun load(context: Context): Boolean =
        BuildConfig.DEBUG && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Saves the switch and applies it at once. */
    fun apply(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, on) }
        switchedOn = on
    }

    private const val PREFS = "debug_indexing"
    private const val KEY = "read_only_indexing"
}
