package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.wear.R

/**
 * The watch's drawable for each mode icon key (14.1, WO3b; the bridge's `WatchModeIcons.KEYS`, which
 * the phone's test holds to its own list): Material's Rounded icons, as the phone draws them.
 */
object ModeIconRes {
    fun of(key: String): Int? = when (key) {
        "work" -> R.drawable.ic_mode_work
        "business" -> R.drawable.ic_mode_business
        "laptop" -> R.drawable.ic_mode_laptop
        "code" -> R.drawable.ic_mode_code
        "school" -> R.drawable.ic_mode_school
        "book" -> R.drawable.ic_mode_book
        "home" -> R.drawable.ic_mode_home
        "family" -> R.drawable.ic_mode_family
        "favorite" -> R.drawable.ic_mode_favorite
        "weekend" -> R.drawable.ic_mode_weekend
        "coffee" -> R.drawable.ic_mode_coffee
        "pets" -> R.drawable.ic_mode_pets
        "games" -> R.drawable.ic_mode_games
        "music" -> R.drawable.ic_mode_music
        "palette" -> R.drawable.ic_mode_palette
        "fitness" -> R.drawable.ic_mode_fitness
        "zen" -> R.drawable.ic_mode_zen
        "park" -> R.drawable.ic_mode_park
        "travel" -> R.drawable.ic_mode_travel
        "beach" -> R.drawable.ic_mode_beach
        "bedtime" -> R.drawable.ic_mode_bedtime
        "night" -> R.drawable.ic_mode_night
        "dnd" -> R.drawable.ic_mode_dnd
        else -> null
    }
}
