package cloud.wafflecommons.pixelbrainreader.wear.bridge

import android.content.Context
import androidx.core.content.edit

/** [GrantMemory] in the watch's preferences (14.1, WO7): what the last hello the phone got said of the grant. */
class PrefsGrantMemory(private val context: Context) : GrantMemory {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun last(): Boolean? = if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else null

    override fun remember(allowed: Boolean) {
        prefs.edit { putBoolean(KEY, allowed) }
    }

    private companion object {
        const val PREFS = "watch_link"
        const val KEY = "hello_grant"
    }
}
