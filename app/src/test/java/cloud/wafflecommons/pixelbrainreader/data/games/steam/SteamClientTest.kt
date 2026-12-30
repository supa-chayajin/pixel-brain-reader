package cloud.wafflecommons.pixelbrainreader.data.games.steam

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** Steam's answers, in the shapes it gave on 30 December 2026 with invented games: no real key, profile or game here. */
class SteamClientTest {

    private val key = "0123456789ABCDEF".repeat(2)
    private val profile = "76561190000000001"
    private val access = SteamAccess(key, profile)

    private class Call(val url: String, val headers: Map<String, String>)

    /** Answers by the method's name; every call is kept. */
    private class FakeSteam(private val answer: (method: String, url: String) -> SteamHttpResponse) : SteamTransport {
        val calls = mutableListOf<Call>()
        override suspend fun get(url: String, headers: Map<String, String>): SteamHttpResponse {
            calls += Call(url, headers)
            return answer(url.substringBefore('?').split('/').dropLast(2).last(), url)
        }
    }

    private fun answering(body: String, code: Int = 200) = FakeSteam { _, _ -> SteamHttpResponse(code, body) }

    private suspend fun refused(block: suspend () -> Unit): SteamException = try {
        block()
        throw AssertionError("nothing was refused")
    } catch (e: SteamException) {
        e
    }

    private val library = """
        {"response":{"game_count":3,"games":[
          {"appid":1001,"name":"Ring of Ash","playtime_forever":1220,"img_icon_url":"0a1b","has_community_visible_stats":true,
           "playtime_windows_forever":1200,"playtime_deck_forever":20,"rtime_last_played":1766261625,
           "capsule_filename":"library_600x900.jpg","has_dlc":true,"playtime_disconnected":0},
          {"appid":1002,"name":"Glass Tower","playtime_forever":0,"rtime_last_played":0,"capsule_filename":"0a1b2c/library_capsule.jpg"},
          {"appid":1002,"name":"Glass Tower","playtime_forever":0}
        ]}}
    """.trimIndent()

    @Test
    fun `the library lists every game, never opened ones too, each once`() = runTest {
        val steam = answering(library)

        val games = SteamClient(steam).games(access)

        assertEquals(listOf(1001L, 1002L), games.map { it.appid })
        assertEquals(1220L, games[0].minutes)
        assertEquals(Instant.parse("2025-12-20T20:13:45Z"), SteamTimes.instant(games[0].lastPlayed))
        assertTrue(games[0].hasAchievements)
        assertEquals("library_600x900.jpg", games[0].cover)
        assertEquals(0L, games[1].minutes)
        assertNull(SteamTimes.instant(games[1].lastPlayed))
        assertFalse(games[1].hasAchievements)
        val asked = steam.calls.single().url
        listOf("steamid=$profile", "include_appinfo=1", "include_played_free_games=1").forEach { assertTrue(it, asked.contains(it)) }
    }

    @Test
    fun `the key goes in a header to one host, never in an address`() = runTest {
        val steam = FakeSteam { method, _ ->
            SteamHttpResponse(
                200,
                when (method) {
                    "ResolveVanityURL" -> """{"response":{"steamid":"$profile","success":1}}"""
                    "GetOwnedGames" -> library
                    else -> """{"playerstats":{"steamID":"$profile","gameName":"Ring of Ash","success":true}}"""
                }
            )
        }
        val client = SteamClient(steam)

        client.profileOf(key, "https://steamcommunity.com/id/ashwalker")
        client.games(access)
        client.achievements(access, "1001")

        assertEquals(3, steam.calls.size)
        steam.calls.forEach { call ->
            assertTrue(call.url, call.url.startsWith("https://api.steampowered.com/"))
            assertFalse("the key is in an address", call.url.contains(key, ignoreCase = true))
            assertEquals(key, call.headers["x-webapi-key"])
        }
    }

    @Test
    fun `what isn't a key never leaves the phone`() = runTest {
        val steam = answering(library)
        listOf("", "0123", "Z".repeat(32), key + "0", "$key\r\nHost: elsewhere", key.dropLast(1) + "é").forEach { typed ->
            val refusal = refused { SteamClient(steam).games(SteamAccess(typed, profile)) }
            assertEquals(SteamException.Kind.KEY_REFUSED, refusal.kind)
            assertEquals(SteamClient.KEY_SHAPE_MESSAGE, refusal.message)
        }
        assertTrue(steam.calls.isEmpty())
    }

    @Test
    fun `the key is read out of what was pasted`() {
        assertEquals(key, SteamAccess.keyIn(key))
        assertEquals(key, SteamAccess.keyIn("  $key\n"))
        // Steam's page: the words around it came along.
        assertEquals(key, SteamAccess.keyIn("Key: $key\nDomain Name: localhost"))
        assertEquals(key, SteamAccess.keyIn("$key $key"))
        assertNull(SteamAccess.keyIn(""))
        assertNull(SteamAccess.keyIn(key + "0"))
        // Two of them: which one isn't guessed.
        assertNull(SteamAccess.keyIn(key + " " + "FEDCBA9876543210".repeat(2)))
    }

    @Test
    fun `a hidden profile, an empty library and another account's key are told apart`() = runTest {
        val hidden = refused { SteamClient(answering("""{"response":{}}""")).games(access) }
        assertEquals(SteamException.Kind.PROFILE_HIDDEN, hidden.kind)
        // Nothing bought yet: nothing wrong.
        assertTrue(SteamClient(answering("""{"response":{"game_count":0}}""")).games(access).isEmpty())
        // Steam leaves out when a game was played for any account but the key's own.
        val another = """{"response":{"game_count":2,"games":[{"appid":1001,"name":"Ring of Ash","playtime_forever":1220},{"appid":1002,"name":"Glass Tower"}]}}"""
        assertEquals(SteamException.Kind.OTHER_ACCOUNT, refused { SteamClient(answering(another)).games(access) }.kind)
        // A library nobody has played yet says nothing of whose key it is.
        val unplayed = """{"response":{"game_count":1,"games":[{"appid":1002,"name":"Glass Tower"}]}}"""
        assertEquals(1, SteamClient(answering(unplayed)).games(access).size)
    }

    @Test
    fun `each refusal says what to do about it`() = runTest {
        val page = "<html><head><title>Unauthorized</title></head><body>Access is denied. Verify your <pre>key=</pre> parameter.</body></html>"
        suspend fun kindOf(code: Int, body: String) = refused { SteamClient(answering(body, code)).games(access) }.kind
        assertEquals(SteamException.Kind.KEY_REFUSED, kindOf(401, page))
        assertEquals(SteamException.Kind.KEY_REFUSED, kindOf(403, page))
        assertEquals(SteamException.Kind.RATE_LIMITED, kindOf(429, ""))
        assertEquals(SteamException.Kind.API, kindOf(500, page))
        assertEquals(SteamException.Kind.API, kindOf(302, ""))
        // An answer that isn't one: a web page, or nothing.
        assertEquals(SteamException.Kind.API, kindOf(200, page))
        assertEquals(SteamException.Kind.API, kindOf(200, ""))
        val offline = FakeSteam { _, _ -> throw IOException("timeout") }
        assertEquals(SteamException.Kind.NETWORK, refused { SteamClient(offline).games(access) }.kind)
    }

    @Test
    fun `achievements come with their names and their days, earned or not`() = runTest {
        val steam = answering(
            """
            {"playerstats":{"steamID":"$profile","gameName":"Ring of Ash","achievements":[
              {"apiname":"ACH_FIRST_FLAME","achieved":1,"unlocktime":1766261625,"name":"First Flame","description":"Light a fire."},
              {"apiname":"ACH_LAST_FLAME","achieved":0,"unlocktime":0,"name":"Last Flame","description":""},
              {"apiname":"ACH_LOST_DAY","achieved":1,"unlocktime":0,"name":"Lost Day"},
              {"apiname":"","achieved":1,"unlocktime":1766261625,"name":"Nameless"}
            ],"success":true}}
            """.trimIndent()
        )

        val read = SteamClient(steam).achievements(access, "1001")

        assertEquals(listOf("ACH_FIRST_FLAME", "ACH_LAST_FLAME", "ACH_LOST_DAY"), read.map { it.id })
        assertEquals("First Flame", read[0].name)
        assertEquals("Light a fire.", read[0].description)
        assertTrue(read[0].earned)
        assertEquals(Instant.parse("2025-12-20T20:13:45Z"), read[0].unlockedAt)
        assertFalse(read[1].earned)
        assertNull(read[1].unlockedAt)
        // Earned before Steam kept the day: earned all the same.
        assertTrue(read[2].earned)
        assertNull(read[2].unlockedAt)
        assertTrue(read.all { it.gamerscore == 0 && !it.secret })
        val asked = steam.calls.single().url
        listOf("steamid=$profile", "appid=1001", "l=english").forEach { assertTrue(it, asked.contains(it)) }
    }

    @Test
    fun `a game without achievements has none, and hidden ones aren't mistaken for that`() = runTest {
        // Both shapes Steam gives.
        assertTrue(SteamClient(answering("""{"playerstats":{"error":"Requested app has no stats","success":false}}""", 400)).achievements(access, "1003").isEmpty())
        assertTrue(SteamClient(answering("""{"playerstats":{"steamID":"$profile","gameName":"Tin Orchard","success":true}}""")).achievements(access, "1003").isEmpty())
        val hidden = refused {
            SteamClient(answering("""{"playerstats":{"error":"Profile is not public","success":false}}""", 403)).achievements(access, "1001")
        }
        assertEquals(SteamException.Kind.PROFILE_HIDDEN, hidden.kind)
        // Another reason is a failure of this game's, and a refused key the key's.
        assertEquals(
            SteamException.Kind.API,
            refused { SteamClient(answering("""{"playerstats":{"error":"Internal","success":false}}""", 400)).achievements(access, "1001") }.kind
        )
        assertEquals(SteamException.Kind.KEY_REFUSED, refused { SteamClient(answering("<html>", 401)).achievements(access, "1001") }.kind)
    }

    @Test
    fun `a profile is read from its address, or alone`() {
        val number = SteamProfile.Number(profile)
        listOf(
            profile, " $profile ", "https://steamcommunity.com/profiles/$profile", "https://steamcommunity.com/profiles/$profile/",
            "http://www.steamcommunity.com/profiles/$profile/games/?tab=all", "steamcommunity.com/profiles/$profile#top"
        ).forEach { assertEquals(it, number, SteamProfile.read(it)) }
        val name = SteamProfile.Name("ashwalker")
        listOf("ashwalker", "https://steamcommunity.com/id/ashwalker", "https://steamcommunity.com/id/ashwalker/home", "STEAMCOMMUNITY.com/id/ashwalker/")
            .forEach { assertEquals(it, name, SteamProfile.read(it)) }
        // A name made of digits is still a name where the address says so.
        assertEquals(SteamProfile.Name(profile), SteamProfile.read("https://steamcommunity.com/id/$profile"))
        listOf(
            "", "a", "two words", "me@example.com", "https://steamcommunity.com/my", "https://steamcommunity.com/profiles/ashwalker",
            "https://example.com/id/ashwalker", "https://steamcommunity.com.example.com/id/ashwalker", "https://steamcommunity.com/id/",
            // A key in the wrong field is no name.
            key, " $key\n", key.lowercase(), "https://steamcommunity.com/id/$key"
        ).forEach { assertNull(it, SteamProfile.read(it)) }
    }

    @Test
    fun `a named profile is asked to Steam, a number isn't`() = runTest {
        val steam = answering("""{"response":{"steamid":"$profile","success":1}}""")
        assertEquals(profile, SteamClient(steam).profileOf(key, "https://steamcommunity.com/id/ashwalker"))
        assertTrue(steam.calls.single().url.endsWith("?vanityurl=ashwalker"))
        assertEquals(profile, SteamClient(steam).profileOf(key, "https://steamcommunity.com/profiles/$profile"))
        assertEquals(1, steam.calls.size)

        val nobody = refused { SteamClient(answering("""{"response":{"success":42,"message":"No match"}}""")).profileOf(key, "nobodyatall") }
        assertEquals(SteamException.Kind.NO_PROFILE, nobody.kind)
        assertEquals("Steam knows no profile named nobodyatall.", nobody.message)
        assertEquals(SteamException.Kind.NO_PROFILE, refused { SteamClient(steam).profileOf(key, "me@example.com") }.kind)
        // The key pasted as the profile too: not asked to Steam in an address, not shown back.
        val wrongField = refused { SteamClient(steam).profileOf(key, key) }
        assertEquals(SteamException.Kind.NO_PROFILE, wrongField.kind)
        assertFalse(wrongField.message.orEmpty().contains(key))
        assertEquals(1, steam.calls.size)
    }

    @Test
    fun `a time from before Steam opened is no date`() {
        assertNull(SteamTimes.instant(0))
        assertNull(SteamTimes.instant(86_400))
        assertNull(SteamTimes.instant(-5))
        assertEquals(Instant.parse("2003-09-12T00:00:00Z"), SteamTimes.instant(1_063_324_800))
        assertNull(SteamTimes.instant(Long.MAX_VALUE))
    }

    @Test
    fun `nothing prints the key, the profile or the library`() {
        val shown = listOf(access.toString(), SteamHttpResponse(200, library).toString())
        shown.forEach { line ->
            assertFalse(line, line.contains(key))
            assertFalse(line, line.contains(profile))
            assertFalse(line, line.contains("Ring of Ash"))
        }
    }
}
