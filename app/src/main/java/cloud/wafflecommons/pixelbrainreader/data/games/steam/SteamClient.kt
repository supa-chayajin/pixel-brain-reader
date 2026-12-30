package cloud.wafflecommons.pixelbrainreader.data.games.steam

import cloud.wafflecommons.pixelbrainreader.data.games.FetchedAchievement
import cloud.wafflecommons.pixelbrainreader.data.privacy.NetPurpose
import cloud.wafflecommons.pixelbrainreader.data.privacy.PrivacyLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

/** One answer of Steam, as the client needs it. toString() leaves the body out: it is the owner's library. */
data class SteamHttpResponse(val code: Int, val body: String) {
    override fun toString(): String = "SteamHttpResponse(code=$code, body=${body.length} chars)"
}

/** The HTTP side of [SteamClient], faked in the tests. Redirects are never followed: the key goes with each request. */
interface SteamTransport {
    suspend fun get(url: String, headers: Map<String, String>): SteamHttpResponse
}

/** Its own OkHttp client: no logging interceptor (a debug build logs headers there, and these carry the key), and the privacy ledger. */
class OkHttpSteamTransport : SteamTransport {

    private val client = OkHttpClient.Builder()
        // The privacy ledger (13.0, X3): the host and the bytes only, never the key nor the profile.
        .eventListenerFactory(PrivacyLedger.events(NetPurpose.STEAM))
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun get(url: String, headers: Map<String, String>): SteamHttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        client.newCall(request).execute().use { SteamHttpResponse(it.code, it.body?.string().orEmpty()) }
    }
}

/** The key the owner made at steamcommunity.com/dev/apikey, and the number of their profile. toString() shows neither. */
class SteamAccess(val key: String, val profile: String) {
    override fun toString(): String = "SteamAccess"

    companion object {
        /** A key is 32 hexadecimal digits: anything else never leaves the phone. */
        private val KEY = Regex("(?<![0-9A-Za-z])[0-9A-Fa-f]{32}(?![0-9A-Za-z])")

        fun isKey(text: String): Boolean = KEY.matches(text)

        /** The key in what was pasted: alone, or with the words around it on Steam's page; null for none, or several. */
        fun keyIn(pasted: String): String? = KEY.findAll(pasted).map { it.value }.distinct().toList().singleOrNull()
    }
}

/** What the owner typed for their profile (pure): its number, or the name its address ends with. */
sealed interface SteamProfile {
    data class Number(val id: String) : SteamProfile
    data class Name(val name: String) : SteamProfile

    companion object {
        private val NUMBER = Regex("^7656119[0-9]{10}$")
        private val NAME = Regex("^[A-Za-z0-9_-]{2,32}$")
        private val ADDRESS = Regex("^(?:https?://)?(?:www\\.)?steamcommunity\\.com/(id|profiles)/([^/?#]+)(?:[/?#].*)?$", RegexOption.IGNORE_CASE)

        /**
         * `https://steamcommunity.com/id/<name>` or `…/profiles/<number>`, whatever follows, or either alone; null for
         * anything else. A key pasted here by mistake is no name: a name is asked to Steam in an address, and shown back.
         */
        fun read(typed: String): SteamProfile? {
            val text = typed.trim()
            val address = ADDRESS.matchEntire(text)
            val last = address?.groupValues?.get(2) ?: text
            return when {
                SteamAccess.isKey(last) -> null
                address?.groupValues?.get(1)?.equals("id", ignoreCase = true) != true && NUMBER.matches(last) -> Number(last)
                address?.groupValues?.get(1)?.equals("profiles", ignoreCase = true) == true -> null
                NAME.matches(last) -> Name(last)
                else -> null
            }
        }
    }
}

/**
 * Steam's Web API, read-only (15.1, ST): the owner's key, in a header and never in an address, on one host, for
 * three reads: a profile's number, its games, one game's achievements.
 */
class SteamClient(private val transport: SteamTransport) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** The number of the profile the owner [typed]; its address's name is asked to Steam. */
    suspend fun profileOf(key: String, typed: String): String = when (val profile = SteamProfile.read(typed)) {
        is SteamProfile.Number -> profile.id
        is SteamProfile.Name -> {
            val answer = decode(read(PROFILE, key, "vanityurl" to profile.name), VanityAnswer.serializer()).response
            answer.steamid?.takeIf { SteamProfile.read(it) is SteamProfile.Number }
                ?: throw SteamException(SteamException.Kind.NO_PROFILE, "Steam knows no profile named ${profile.name}.")
        }
        null -> throw SteamException(
            SteamException.Kind.NO_PROFILE,
            "That isn't a Steam profile's address. It looks like steamcommunity.com/id/yourname or steamcommunity.com/profiles/7656119…"
        )
    }

    /** Every game the profile has, played or not. Refused when they are hidden, or when the key is another account's. */
    suspend fun games(access: SteamAccess): List<SteamGame> {
        val response = read(
            GAMES, access.key,
            "steamid" to access.profile, "include_appinfo" to "1", "include_played_free_games" to "1", "include_extended_appinfo" to "1"
        )
        val answer = decode(response, OwnedGamesAnswer.serializer()).response
        if (answer.count == null && answer.games.isEmpty()) {
            throw SteamException(
                SteamException.Kind.PROFILE_HIDDEN,
                "Steam shows no game of this profile: set its Game details to Public in Steam's privacy settings."
            )
        }
        val games = answer.games.filter { it.appid > 0 }.distinctBy { it.appid }
        // Steam says when a game was played to the key's own account only: without it no play has a day.
        if (games.any { it.minutes > 0 } && games.none { it.lastPlayed > 0 }) {
            throw SteamException(SteamException.Kind.OTHER_ACCOUNT, "This key was made by another Steam account than this profile's.")
        }
        return games
    }

    /** The achievements of [appId], earned or not, named in English; none for a game that has none. */
    suspend fun achievements(access: SteamAccess, appId: String): List<FetchedAchievement> {
        val response = read(ACHIEVEMENTS, access.key, "steamid" to access.profile, "appid" to appId, "l" to "english")
        // A game without any answers HTTP 400 with its reason; a hidden profile answers 403 the same way.
        val stats = decodeOrNull(PlayerStatsAnswer.serializer(), response.body)?.playerstats
        if (stats?.error != null) {
            if (stats.error.contains("no stats", ignoreCase = true)) return emptyList()
            if (response.code == 403) throw SteamException(SteamException.Kind.PROFILE_HIDDEN, "Steam hides this profile's achievements.")
        }
        return decode(response, PlayerStatsAnswer.serializer()).playerstats?.achievements.orEmpty()
            .filter { it.apiname.isNotBlank() }
            .map { a ->
                FetchedAchievement(
                    id = a.apiname,
                    name = a.name,
                    description = a.description,
                    gamerscore = 0,
                    secret = false,
                    earned = a.achieved != 0,
                    unlockedAt = SteamTimes.instant(a.unlocktime)
                )
            }
    }

    private suspend fun read(method: String, key: String, vararg query: Pair<String, String>): SteamHttpResponse {
        // OkHttp names a header's value when it holds a character it refuses: the shape is checked first.
        if (!SteamAccess.isKey(key)) throw SteamException(SteamException.Kind.KEY_REFUSED, KEY_SHAPE_MESSAGE)
        val url = ROOT + method + query.joinToString("&", prefix = "?") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        return try {
            transport.get(url, mapOf(KEY_HEADER to key, "Accept" to "application/json"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw SteamException(SteamException.Kind.NETWORK, "No connection to Steam.")
        }
    }

    private fun <T> decode(response: SteamHttpResponse, serializer: KSerializer<T>): T = when (response.code) {
        200 -> decodeOrNull(serializer, response.body)
            ?: throw SteamException(SteamException.Kind.API, "Steam answered in an unexpected shape.")
        401, 403 -> throw SteamException(SteamException.Kind.KEY_REFUSED, "Steam refuses this key: it may have been replaced or revoked.")
        429 -> throw SteamException(SteamException.Kind.RATE_LIMITED, "Steam asks to wait (too many requests).")
        else -> throw SteamException(SteamException.Kind.API, "Steam answered HTTP ${response.code}.")
    }

    private fun <T> decodeOrNull(serializer: KSerializer<T>, body: String): T? = if (body.isBlank()) null else try {
        json.decodeFromString(serializer, body)
    } catch (e: IllegalArgumentException) {
        // kotlinx.serialization's errors are IllegalArgumentExceptions; Steam's refusals are web pages.
        null
    }

    companion object {
        /** Where the owner makes and revokes their key, signed in to Steam. */
        const val KEY_PAGE = "https://steamcommunity.com/dev/apikey"

        /** Leads to the profile of whoever is signed in: its address is the one to copy. */
        const val PROFILE_PAGE = "https://steamcommunity.com/my"
        const val KEY_SHAPE_MESSAGE = "A Steam key is 32 digits and letters from A to F."

        private const val KEY_HEADER = "x-webapi-key"
        private const val ROOT = "https://api.steampowered.com/"
        private const val PROFILE = "ISteamUser/ResolveVanityURL/v1/"
        private const val GAMES = "IPlayerService/GetOwnedGames/v1/"
        private const val ACHIEVEMENTS = "ISteamUserStats/GetPlayerAchievements/v1/"
    }
}

/** Steam's times, in seconds (pure). */
object SteamTimes {
    /** Steam opened on 12 September 2003: an earlier time (0, or the 86400 of a game played before Steam kept any) is no date. */
    private const val OPENED = 1_063_324_800L

    fun instant(seconds: Long): Instant? = seconds.takeIf { it >= OPENED }?.let { runCatching { Instant.ofEpochSecond(it) }.getOrNull() }
}
