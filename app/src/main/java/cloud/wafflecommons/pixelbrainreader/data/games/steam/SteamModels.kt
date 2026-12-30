package cloud.wafflecommons.pixelbrainreader.data.games.steam

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// --- What Steam's Web API answers (15.1, ST), read-only ------------------------------------------
// Checked on the owner's own library on 30 December 2026. Unknown fields are ignored and every field
// has a default, so one odd entry never fails a whole answer.

/** GetOwnedGames. An empty `response` is a profile whose games are hidden. */
@Serializable
data class OwnedGamesAnswer(val response: OwnedGames = OwnedGames())

@Serializable
data class OwnedGames(@SerialName("game_count") val count: Int? = null, val games: List<SteamGame> = emptyList())

/**
 * One game of the library. [minutes]: its whole play time, 0 when never opened. [lastPlayed]: when its last
 * session ended, in seconds; 0 when never opened, and left out of another account's list. [cover]: its cover's
 * file name ([SteamImages]).
 */
@Serializable
data class SteamGame(
    val appid: Long = 0,
    val name: String = "",
    @SerialName("playtime_forever") val minutes: Long = 0,
    @SerialName("rtime_last_played") val lastPlayed: Long = 0,
    @SerialName("has_community_visible_stats") val hasAchievements: Boolean = false,
    @SerialName("capsule_filename") val cover: String? = null
)

/** GetPlayerAchievements; [PlayerStats.error] says why there is none. */
@Serializable
data class PlayerStatsAnswer(val playerstats: PlayerStats? = null)

@Serializable
data class PlayerStats(val success: Boolean = false, val error: String? = null, val achievements: List<SteamAchievement> = emptyList())

/** [apiname] is its id in the game; [unlocktime] in seconds, 0 while locked, or earned on an unknown day. */
@Serializable
data class SteamAchievement(
    val apiname: String = "",
    val achieved: Int = 0,
    val unlocktime: Long = 0,
    val name: String = "",
    val description: String = ""
)

/** ResolveVanityURL: the profile's number behind the name of its address. */
@Serializable
data class VanityAnswer(val response: Vanity = Vanity())

@Serializable
data class Vanity(val success: Int = 0, val steamid: String? = null)

/** Why a Steam call failed, in words the settings page shows. Kind names are persisted (status): never rename one. */
class SteamException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind {
        /** Nothing connected, or a device that doesn't write the vault. */
        NOT_CONNECTED,

        /** The key isn't one, or Steam refuses it: revoked, or mistyped. */
        KEY_REFUSED,

        /** What was typed is no profile, or nobody has that name. */
        NO_PROFILE,

        /** The profile hides its games: its "Game details" must be public. */
        PROFILE_HIDDEN,

        /** The key was made by another account than the profile's: Steam then leaves out when each game was played. */
        OTHER_ACCOUNT,
        RATE_LIMITED,
        NETWORK,
        API,

        /** links.json can't be read: the sync kept the play, and linked, hid and created nothing (13.4's rule). */
        LINKS_UNREADABLE
    }
}
