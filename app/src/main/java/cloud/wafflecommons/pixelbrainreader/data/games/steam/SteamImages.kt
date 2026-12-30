package cloud.wafflecommons.pixelbrainreader.data.games.steam

/** Where Steam keeps a game's cover, the portrait one of its library (15.1, pure): one https host. */
object SteamImages {

    const val HOST = "shared.akamai.steamstatic.com"

    /** The file most games have; a cover changed since is in a folder of its own, named in the answer. */
    private const val USUAL = "library_600x900.jpg"
    private val FILE = Regex("^(?:[0-9a-f]{1,64}/)?[A-Za-z0-9_]{1,64}\\.jpg$")

    /** The cover of [appId], [file] being the name Steam gave (the usual one when it gave none). */
    fun cover(appId: String, file: String?): String =
        "https://$HOST/store_item_assets/steam/apps/$appId/" + (file?.trim()?.takeIf { FILE.matches(it) } ?: USUAL)

    /** The same cover twice as large, 600 by 900, beside the other. */
    fun large(url: String): String = if (url.endsWith(".jpg") && !url.endsWith("_2x.jpg")) url.removeSuffix(".jpg") + "_2x.jpg" else url
}
