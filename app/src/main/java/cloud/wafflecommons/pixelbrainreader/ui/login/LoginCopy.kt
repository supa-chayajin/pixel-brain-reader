package cloud.wafflecommons.pixelbrainreader.ui.login

import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind

/** The login's words for the device's role (15.0's SD1). */
object LoginCopy {

    /** The role's name on its button. */
    fun roleName(kind: DeviceKind): String = when (kind) {
        DeviceKind.PHONE -> "This phone"
        DeviceKind.SECOND -> "Second device"
        DeviceKind.READ_ONLY -> "Read-only"
    }

    /** What the chosen role does, under the buttons. */
    fun roleLine(kind: DeviceKind): String = when (kind) {
        DeviceKind.PHONE ->
            "Writes the whole vault: today's board, health, moods, habits and the app's settings."
        DeviceKind.SECOND ->
            "Writes notes and inbox captures, and its own habit ticks and chore completions; " +
                "the rest stays your phone's. Use a token that can write to this repository."
        DeviceKind.READ_ONLY ->
            "Reads the vault and never changes it; the AI is off. Use a fine-grained token with " +
                "read-only access to this repository only."
    }
}
