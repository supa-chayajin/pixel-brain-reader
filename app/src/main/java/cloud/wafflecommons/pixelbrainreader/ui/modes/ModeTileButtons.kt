package cloud.wafflecommons.pixelbrainreader.ui.modes

import androidx.annotation.DrawableRes
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility

/**
 * The Mode tile's icon in its button (15.1's QT, the owner's word of 2026-12-30: a tile that acts at a tap has
 * a button, as Wi-Fi's), one drawable for each icon a mode can wear. A drawable and not a drawn picture
 * ([TileIcons]): the button is larger than the room Android gives a tile's icon, and only a drawable can go
 * past it. `ModeTileButtonsTest` holds each one against the vector the app shows.
 */
object ModeTileButtons {

    val byKey: Map<String, Int> = mapOf(
        "work" to R.drawable.ic_tile_mode_work,
        "business" to R.drawable.ic_tile_mode_business,
        "laptop" to R.drawable.ic_tile_mode_laptop,
        "code" to R.drawable.ic_tile_mode_code,
        "school" to R.drawable.ic_tile_mode_school,
        "book" to R.drawable.ic_tile_mode_book,
        "home" to R.drawable.ic_tile_mode_home,
        "family" to R.drawable.ic_tile_mode_family,
        "favorite" to R.drawable.ic_tile_mode_favorite,
        "weekend" to R.drawable.ic_tile_mode_weekend,
        "coffee" to R.drawable.ic_tile_mode_coffee,
        "pets" to R.drawable.ic_tile_mode_pets,
        "games" to R.drawable.ic_tile_mode_games,
        "music" to R.drawable.ic_tile_mode_music,
        "palette" to R.drawable.ic_tile_mode_palette,
        "fitness" to R.drawable.ic_tile_mode_fitness,
        "zen" to R.drawable.ic_tile_mode_zen,
        "park" to R.drawable.ic_tile_mode_park,
        "travel" to R.drawable.ic_tile_mode_travel,
        "beach" to R.drawable.ic_tile_mode_beach,
        "bedtime" to R.drawable.ic_tile_mode_bedtime,
        "night" to R.drawable.ic_tile_mode_night,
        "dnd" to R.drawable.ic_tile_mode_dnd
    )

    /** As [ModeIcons.of]: an unknown key (an older or hand-edited file) falls back to the mode's default icon. */
    @DrawableRes
    fun of(visibility: Visibility): Int =
        byKey[visibility.appearance.iconKey(visibility.mode)] ?: byKey.getValue(ModeAppearance.defaultIcon(visibility.mode))
}
