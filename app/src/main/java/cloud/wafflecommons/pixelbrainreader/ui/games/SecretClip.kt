package cloud.wafflecommons.pixelbrainreader.ui.games

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccess

/**
 * After Connect, whatever its outcome (13.4, the audit's npsso-left-on-clipboard): the clipboard is cleared while
 * it still [holds] the secret typed, and only then, never another clip. Read at the tap, while the app has the
 * focus the system asks for. The keyboard's own clipboard history is out of the app's reach: the toast says so.
 */
internal fun clearClip(context: Context, holds: (String?) -> Boolean) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = try {
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    } catch (e: SecurityException) {
        null
    }
    if (!holds(clip)) return
    clipboard.clearPrimaryClip()
    Toast.makeText(context, "Clipboard cleared. Your keyboard's own clipboard history may still keep a copy.", Toast.LENGTH_LONG).show()
}

/** True when the clipboard's text [clip] holds the Steam key [typed] in one of the page's fields (pure, 15.1), read the way Connect reads a paste. */
internal fun clipHoldsSteamKey(clip: String?, vararg typed: String): Boolean {
    val inClip = clip?.let(SteamAccess::keyIn) ?: return false
    return typed.any { SteamAccess.keyIn(it) == inClip }
}
