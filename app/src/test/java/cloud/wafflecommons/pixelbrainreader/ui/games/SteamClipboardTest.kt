package cloud.wafflecommons.pixelbrainreader.ui.games

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** After Connect (15.1), the clipboard is cleared only while it holds the Steam key typed; any other clip stays. */
class SteamClipboardTest {

    // Invented values in a key's shape: never a real one.
    private val key = "0123456789ABCDEF".repeat(2)
    private val another = "FEDCBA9876543210".repeat(2)

    @Test
    fun `a clip holding the typed key is cleared, the words around it or not`() {
        assertTrue(clipHoldsSteamKey(key, key))
        assertTrue(clipHoldsSteamKey("  $key\n", key))
        assertTrue(clipHoldsSteamKey("Key: $key\nDomain Name: localhost", key))
        assertTrue(clipHoldsSteamKey(key, "Key: $key"))
        // Pasted into the profile's field: cleared all the same.
        assertTrue(clipHoldsSteamKey(key, "steamcommunity.com/id/ashwalker", key))
    }

    @Test
    fun `a clip holding anything else is kept`() {
        assertFalse(clipHoldsSteamKey(null, key))
        assertFalse(clipHoldsSteamKey("", key))
        assertFalse(clipHoldsSteamKey("steamcommunity.com/id/ashwalker", key))
        assertFalse(clipHoldsSteamKey(another, key))
        assertFalse(clipHoldsSteamKey(another, key, "steamcommunity.com/id/ashwalker"))
        // Nothing typed that is a key: nothing to compare with.
        assertFalse(clipHoldsSteamKey(key, ""))
        assertFalse(clipHoldsSteamKey("not a key", "not a key"))
    }
}
