package cloud.wafflecommons.pixelbrainreader.data.device

import java.io.IOException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Thrown when a read-only device is asked to change the vault. An [IOException], so the code that
 * already handles a failed write handles this one too.
 */
class ReadOnlyDeviceException(
    message: String = "This device is read-only: it never changes the vault."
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

    /**
     * For writers that report failures by exception: throws [ReadOnlyDeviceException] on a
     * read-only device (and tells the screens). The last line, behind [refuses].
     */
    fun check() {
        if (readOnly) {
            _refusals.tryEmit(Unit)
            throw ReadOnlyDeviceException()
        }
    }

    /**
     * For a user action that would write: true on a read-only device, which then tells the
     * screens to say so. The caller returns without touching anything, Room included.
     */
    fun refuses(): Boolean {
        if (readOnly) _refusals.tryEmit(Unit)
        return readOnly
    }

    /** True when [throwable] (or one of its causes) is a refused write. */
    fun isRefusal(throwable: Throwable): Boolean =
        generateSequence(throwable) { it.cause }.take(MAX_CAUSES).any { it is ReadOnlyDeviceException }

    private const val MAX_CAUSES = 16
}
