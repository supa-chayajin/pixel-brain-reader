package cloud.wafflecommons.pixelbrainreader.data.device

import java.io.IOException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Thrown when a read-only device is asked to change the vault, or a second device what stays the
 * phone's (15.0's SD6: the default message says which). An [IOException], so the code that already
 * handles a failed write handles this one too.
 */
class ReadOnlyDeviceException(
    message: String =
        if (VaultWriteGate.secondDevice) VaultWriteGate.SECOND_DEVICE_REFUSAL
        else "This device is read-only: it never changes the vault."
) : IOException(message)

/**
 * The one switch that every vault writer checks: files ([check]), git (JGitProvider) and the
 * background writers (sync cycle, push scheduler, foreground refresh, workers, widgets).
 *
 * On a read-only device ([DeviceRole], chosen on the login screen) nothing may change the vault.
 * The switch is set from the saved role first thing in `PixelBrainApplication.onCreate`, before
 * any component can write, and again at login ([follow]).
 *
 * A second writing device (15.0's SD) starts from the same refusals: [readOnly] is true there too,
 * so every writer of what the phone owns refuses as on a read-only device. Only what the second
 * device may write (its notes, captures and its own logs) asks the narrower [secondDevice].
 */
object VaultWriteGate {

    /** True on a read-only device AND on a second writing device: what the phone owns is refused on both. */
    @Volatile
    var readOnly: Boolean = false

    /** True on a second writing device alone (see the object's own description). */
    @Volatile
    var secondDevice: Boolean = false

    /** True on the read-only device alone: it never writes, git included, while a second device commits and pushes. */
    val readOnlyDevice: Boolean
        get() = readOnly && !secondDevice

    /**
     * The gate for [kind]. [readOnly] is set first, so a writer racing a login meets refusals, never
     * an open gate the new role doesn't have.
     */
    fun follow(kind: DeviceKind) {
        readOnly = true
        secondDevice = kind == DeviceKind.SECOND
        readOnly = kind != DeviceKind.PHONE
    }

    private val _refusals = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** A user action was refused: the screens show "read-only device" once per emission. */
    val refusals: SharedFlow<Unit> = _refusals.asSharedFlow()

    /** What the screens say when a write is refused. */
    const val REFUSAL_MESSAGE = "Read-only device: nothing was changed."

    /** What a second device says when a write is refused (15.0's SD6): it writes, only not this. */
    const val SECOND_DEVICE_REFUSAL = "Change this on your phone: nothing was changed."

    /** What the screens say when a write is refused, for this device's role. */
    val refusalMessage: String
        get() = if (secondDevice) SECOND_DEVICE_REFUSAL else REFUSAL_MESSAGE

    /**
     * A line for what this device leaves to the phone (15.0's SD6): "Read-only device: [line]" on the
     * read-only device, [line] with a capital on a second device, which writes, only not this.
     */
    fun onYourPhone(line: String): String =
        if (secondDevice) line.replaceFirstChar { it.uppercaseChar() } else "Read-only device: $line"

    /** This device's role in a line both kinds read (15.0's SD6): "second device", else "read-only device". */
    val roleName: String
        get() = if (secondDevice) "second device" else "read-only device"

    /** What a line calls the device the app runs on, where a second device reads it too (15.0's SD6). */
    val thisDevice: String
        get() = if (secondDevice) "this device" else "this phone"

    /**
     * For writers that report failures by exception: throws [ReadOnlyDeviceException] on a
     * read-only device (and tells the screens). The last line, behind [refuses]. Closed on a second
     * device too: its writes go through the path-aware checks below.
     */
    fun check() {
        if (readOnly) {
            _refusals.tryEmit(Unit)
            throw ReadOnlyDeviceException()
        }
    }

    /**
     * For git's own writes (a conflict's marker and its resolution, 15.0's SD3): closed on the
     * read-only device alone, since a second device commits, pulls and pushes like the phone.
     */
    fun checkGit() {
        if (readOnlyDevice) {
            _refusals.tryEmit(Unit)
            throw ReadOnlyDeviceException()
        }
    }

    /**
     * [checkGit] for a user action (Changed files' Push now): true on the read-only device alone, which
     * then tells the screens to say so. [refuses] there kept a second device's Push now from doing
     * anything (15.0's SD8 check).
     */
    fun refusesGit(): Boolean {
        if (readOnlyDevice) _refusals.tryEmit(Unit)
        return readOnlyDevice
    }

    /**
     * Where a second device may write (15.0's SD2): `PixelBrainApplication` installs the device's
     * [SecondDevicePolicy] at start; until then, and everywhere else, nothing.
     */
    @Volatile
    var places: SecondDevicePlaces = SecondDevicePlaces.NONE

    /**
     * [check] for writing the file at [path] (vault-relative): the phone passes, a read-only device
     * never does, and a second device only inside [SecondDeviceWrites.permitted] where its [places]
     * allow.
     */
    fun check(path: String) {
        if (refusesChange(files = listOf(path))) throw ReadOnlyDeviceException()
    }

    /** [check] for an (empty) folder's own place: its creation or deletion. */
    fun checkFolder(folder: String) {
        if (refusesChange(files = emptyList(), folders = listOf(folder))) throw ReadOnlyDeviceException()
    }

    /**
     * The path-less first half of [check] (path), for a writer that learns its path later: passes on
     * the phone and on a second device inside its permit.
     */
    fun checkOpenable() {
        if (refusesChange(files = emptyList())) throw ReadOnlyDeviceException()
    }

    /**
     * [refuses] for a change touching [files] and [folders] (a move names both ends, a folder's every
     * file): false on the phone, and on a second device inside its permit when every one of them is
     * where it may write.
     */
    fun refusesChange(files: List<String>, folders: List<String> = emptyList()): Boolean {
        if (!readOnly) return false
        val places = places
        if (secondDevice && SecondDeviceWrites.active && files.all(places::allows) && folders.all(places::allowsFolder)) {
            return false
        }
        _refusals.tryEmit(Unit)
        return true
    }

    /**
     * For a user action that would write: true on a read-only device, which then tells the
     * screens to say so. The caller returns without touching anything, Room included.
     */
    fun refuses(): Boolean {
        if (readOnly) _refusals.tryEmit(Unit)
        return readOnly
    }

    /**
     * [refuses] for a habit tick or a chore completion (15.0's SD5): true on the read-only device
     * alone, since a second device keeps them in its own logs.
     */
    fun refusesLog(): Boolean {
        if (readOnlyDevice) _refusals.tryEmit(Unit)
        return readOnlyDevice
    }

    /**
     * [check] (path) as a question that tells the screens nothing, for a writer that falls back
     * quietly: true on the phone, and on a second device inside its permit where it may write.
     */
    fun permits(path: String): Boolean = !readOnly || (secondDevice && SecondDeviceWrites.active && places.allows(path))

    /** [permits] for a folder's own place (an empty folder that moves, 15.0's SD6). */
    fun permitsFolder(folder: String): Boolean =
        !readOnly || (secondDevice && SecondDeviceWrites.active && places.allowsFolder(folder))

    /**
     * Whether this device may change the note or attachment at [path] (15.0's SD6), for a screen
     * deciding what to offer: true on the phone, never on the read-only device, and on a second device
     * where its [places] offer it (no disk read); a null [path] is a note not named yet. The write
     * itself runs inside [SecondDeviceWrites.permitted], where the lowest writers check again.
     */
    fun allowsNote(path: String?): Boolean = !readOnly || (secondDevice && (path == null || places.offers(path)))

    /** [allowsNote] for a new note in [folder] (the vault's root when blank), for the folders a screen offers. */
    fun allowsNoteIn(folder: String): Boolean = allowsNote(folder.trim('/').let { if (it.isEmpty()) NEW_NOTE else "$it/$NEW_NOTE" })

    /** [allowsNote] for a user action: true when refused, and then the screens say so. */
    fun refusesNote(path: String?): Boolean {
        val refused = !allowsNote(path)
        if (refused) _refusals.tryEmit(Unit)
        return refused
    }

    /** True when [throwable] (or one of its causes) is a refused write. */
    fun isRefusal(throwable: Throwable): Boolean =
        generateSequence(throwable) { it.cause }.take(MAX_CAUSES).any { it is ReadOnlyDeviceException }

    private const val MAX_CAUSES = 16

    /** A name none of the phone's places takes: only its folder decides ([allowsNoteIn]). */
    private const val NEW_NOTE = "New note.md"
}
