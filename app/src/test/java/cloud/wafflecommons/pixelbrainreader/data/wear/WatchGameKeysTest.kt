package cloud.wafflecommons.pixelbrainreader.data.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchGameKeysTest {

    @Test
    fun `a page's key is the same each time, 32 lowercase hex characters, and another page's differs`() {
        val key = WatchGameKeys.of("Games/Some_Game/Some_Game.md")

        assertEquals(key, WatchGameKeys.of("Games/Some_Game/Some_Game.md"))
        assertEquals(32, key.length)
        assertTrue(key.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(key, WatchGameKeys.of("Games/Other/Other.md"))
    }

    @Test
    fun `the key is the start of the path's SHA-256`() {
        // printf 'abc' | shasum -a 256 → ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad
        assertEquals("ba7816bf8f01cfea414140de5dae2223", WatchGameKeys.of("abc"))
    }
}
