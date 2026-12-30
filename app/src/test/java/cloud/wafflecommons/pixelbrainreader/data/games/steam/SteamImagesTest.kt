package cloud.wafflecommons.pixelbrainreader.data.games.steam

import cloud.wafflecommons.pixelbrainreader.data.games.GamePictures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a Steam game's cover is (15.1): the file Steam names, on its one host, and the same twice as large. */
class SteamImagesTest {

    private val folder = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1002/"

    @Test
    fun `the cover is the file Steam names, else the usual one`() {
        assertEquals(folder + "library_600x900.jpg", SteamImages.cover("1002", "library_600x900.jpg"))
        // A cover changed since is in a folder of its own.
        assertEquals(folder + "0a1b2c3d4e5f/library_capsule.jpg", SteamImages.cover("1002", " 0a1b2c3d4e5f/library_capsule.jpg "))
        assertEquals(folder + "library_600x900.jpg", SteamImages.cover("1002", null))
        assertEquals(folder + "library_600x900.jpg", SteamImages.cover("1002", ""))
    }

    @Test
    fun `a name that is no picture's never makes an address`() {
        listOf("../../../secrets.jpg", "https://images.example.com/a.jpg", "//images.example.com/a.jpg", "a.png", "a.jpg?x=1", "a/b/c.jpg", "a b.jpg", ".jpg")
            .forEach { assertEquals(it, folder + "library_600x900.jpg", SteamImages.cover("1002", it)) }
    }

    @Test
    fun `the large one is beside it, and the loader takes both`() {
        val cover = SteamImages.cover("1002", "0a1b2c3d4e5f/library_capsule.jpg")
        assertEquals(folder + "0a1b2c3d4e5f/library_capsule_2x.jpg", SteamImages.large(cover))
        assertEquals(SteamImages.large(cover), SteamImages.large(SteamImages.large(cover)))
        assertTrue(GamePictures.allowed(cover))
        assertTrue(GamePictures.allowed(SteamImages.large(cover)))
    }
}
