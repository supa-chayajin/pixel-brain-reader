package cloud.wafflecommons.pixelbrainreader.data.games.steam

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Steam account (15.1): the key and the profile tried, then kept; whose play is counted from now; forgotten. */
class SteamAccountTest {

    // Invented values: no real key or profile ever appears in a test.
    private val key = "0123456789ABCDEF".repeat(2)
    private val another = "FEDCBA9876543210".repeat(2)
    private val profile = "76561190000000001"
    private val address = "https://steamcommunity.com/id/ashwalker"

    private var kept: SteamAccess? = null
    private var pending = false
    private var line: String? = "ok|1"
    private val secrets: SecretManager = mockk {
        every { getSteamAccess() } answers { kept }
        every { saveSteamAccess(any()) } answers { kept = firstArg() }
        every { clearSteamAccess() } answers { kept = null }
    }
    private val preferences: UserPreferencesRepository = mockk {
        every { steamStatus } returns flow { emit(line) }
        every { steamBaselinePending } returns flow { emit(pending) }
        coEvery { setSteamStatus(any()) } answers { line = firstArg() }
        coEvery { setSteamBaselinePending(any()) } answers { pending = firstArg() }
    }
    private val client: SteamClient = mockk {
        coEvery { profileOf(any(), any()) } returns profile
        coEvery { games(any()) } returns emptyList()
    }
    private val account = SteamAccount(client, secrets, preferences)

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun kindOf(result: Result<Unit>) = (result.exceptionOrNull() as SteamException).kind

    @Test
    fun `the key and the profile are tried on Steam, then kept`() = runTest {
        assertFalse(account.isConnected())

        assertTrue(account.connect(" Key: $key\n", address).isSuccess)

        coVerify { client.profileOf(key, address) }
        coVerify { client.games(match { it.key == key && it.profile == profile }) }
        assertEquals(key, kept?.key)
        assertEquals(profile, kept?.profile)
        assertTrue(account.isConnected())
        // Play counts from now on, and no line says "synced" before a sync has run.
        assertTrue(account.baselinePending())
        assertNull(account.status.first())
        account.baselineSaved()
        assertFalse(account.baselinePending())
    }

    @Test
    fun `another key over the same profile counts on, another profile starts from now`() = runTest {
        kept = SteamAccess(key, profile)

        assertTrue(account.connect(another, address).isSuccess)
        assertEquals(another, kept?.key)
        assertFalse(account.baselinePending())

        coEvery { client.profileOf(any(), any()) } returns "76561190000000002"
        assertTrue(account.connect(another, "https://steamcommunity.com/id/someoneelse").isSuccess)
        assertTrue(account.baselinePending())
    }

    @Test
    fun `what Steam refuses isn't kept, and changes nothing`() = runTest {
        kept = SteamAccess(key, profile)
        coEvery { client.games(any()) } throws SteamException(SteamException.Kind.KEY_REFUSED, "Steam refuses this key.")
        assertEquals(SteamException.Kind.KEY_REFUSED, kindOf(account.connect(another, address)))
        coEvery { client.profileOf(any(), any()) } throws SteamException(SteamException.Kind.NO_PROFILE, "Steam knows no profile named ashwalker.")
        assertEquals(SteamException.Kind.NO_PROFILE, kindOf(account.connect(another, address)))
        assertEquals(key, kept?.key)
        assertFalse(account.baselinePending())
        assertEquals("ok|1", line)
    }

    @Test
    fun `what holds no key is refused before Steam is asked`() = runTest {
        val result = account.connect("my key", address)
        assertEquals(SteamException.Kind.KEY_REFUSED, kindOf(result))
        assertEquals(SteamClient.KEY_SHAPE_MESSAGE, result.exceptionOrNull()?.message)
        coVerify(exactly = 0) { client.profileOf(any(), any()) }
        coVerify(exactly = 0) { client.games(any()) }
    }

    @Test
    fun `a read-only device connects nothing`() = runTest {
        VaultWriteGate.readOnly = true
        assertEquals(SteamException.Kind.NOT_CONNECTED, kindOf(account.connect(key, address)))
        coVerify(exactly = 0) { client.profileOf(any(), any()) }
        verify(exactly = 0) { secrets.saveSteamAccess(any()) }
    }

    @Test
    fun `disconnect forgets the key, the profile and the line`() = runTest {
        kept = SteamAccess(key, profile)
        account.disconnect()
        assertNull(kept)
        assertFalse(account.isConnected())
        assertNull(line)
    }

    @Test
    fun `the status line encodes and decodes like the consoles'`() = runTest {
        val paused = SteamStatus(false, 42L, SteamException.Kind.KEY_REFUSED, "Steam refuses this key | replace it")
        assertEquals("paused|KEY_REFUSED|42|Steam refuses this key | replace it", paused.encode())
        account.setStatus(paused)
        assertEquals(paused, account.status.first())
        assertEquals(SteamStatus(true, 7L), SteamStatus.decode("ok|7"))
        assertNull(SteamStatus.decode("garbage"))
        assertNull(SteamStatus.decode(null))
        // What another key, or a change on Steam's side, ends; the rest passes by itself.
        val owners = SteamException.Kind.entries.filter { SteamStatus(false, 1L, it).needsOwner }
        assertEquals(
            listOf(SteamException.Kind.KEY_REFUSED, SteamException.Kind.NO_PROFILE, SteamException.Kind.PROFILE_HIDDEN, SteamException.Kind.OTHER_ACCOUNT),
            owners
        )
        assertFalse(SteamStatus(true, 1L).needsOwner)
    }
}
