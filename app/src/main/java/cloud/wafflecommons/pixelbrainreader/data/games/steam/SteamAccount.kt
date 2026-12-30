package cloud.wafflecommons.pixelbrainreader.data.games.steam

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.StatusLine
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The last Steam sync's outcome, shown on the Games tab and the settings page (pure), kept as a [StatusLine]. */
data class SteamStatus(val ok: Boolean, val atMillis: Long, val kind: SteamException.Kind? = null, val message: String = "") {

    /** A paused sync only another key or a change on Steam's side ends. */
    val needsOwner: Boolean get() = !ok && kind in OWNER_KINDS

    fun encode(): String = StatusLine.encode(ok, atMillis, kind, message)

    companion object {
        private val OWNER_KINDS = setOf(
            SteamException.Kind.KEY_REFUSED,
            SteamException.Kind.NO_PROFILE,
            SteamException.Kind.PROFILE_HIDDEN,
            SteamException.Kind.OTHER_ACCOUNT
        )

        fun decode(raw: String?): SteamStatus? = StatusLine.decode(raw, SteamException.Kind.entries, ::SteamStatus)
    }
}

/**
 * The owner's Steam account as the phone knows it (15.1, ST): the key they made and the number of their profile,
 * in encrypted storage ([SecretManager]) and nowhere else. The key opens no session, but Steam lets one do more
 * than read (trade offers): it's kept like a password. Never on a device that doesn't write the vault:
 * everything Steam brings goes there.
 */
@Singleton
class SteamAccount @Inject constructor(
    private val client: SteamClient,
    private val secrets: SecretManager,
    private val preferences: UserPreferencesRepository
) {
    private val lock = Mutex()

    val status: Flow<SteamStatus?> = preferences.steamStatus.map(SteamStatus::decode)

    suspend fun access(): SteamAccess? = withContext(Dispatchers.IO) { secrets.getSteamAccess() }

    suspend fun isConnected(): Boolean = access() != null

    /**
     * Connect: the key and the profile are tried on Steam, then kept. Another key over the same profile (one
     * replaced on Steam) goes on where the last sync stopped; a profile not connected before starts from now
     * ([baselinePending]).
     */
    suspend fun connect(key: String, profile: String): Result<Unit> {
        if (VaultWriteGate.refuses()) return Result.failure(readOnly())
        return try {
            val read = SteamAccess.keyIn(key) ?: throw SteamException(SteamException.Kind.KEY_REFUSED, SteamClient.KEY_SHAPE_MESSAGE)
            val access = SteamAccess(read, client.profileOf(read, profile))
            client.games(access)
            lock.withLock {
                // Marked before the key is kept: no sync ever sees the new account without it.
                if (access()?.profile != access.profile) preferences.setSteamBaselinePending(true)
                withContext(Dispatchers.IO) { secrets.saveSteamAccess(access) }
                // No ok line before a sync has run (13.4): the pages say "Syncing…" meanwhile.
                preferences.setSteamStatus(null)
            }
            Log.i(TAG, "Steam connect: done")
            Result.success(Unit)
        } catch (e: SteamException) {
            Log.i(TAG, "Steam connect refused: ${e.kind}")
            Result.failure(e)
        }
    }

    /** Forgets the key, the profile and the status line. */
    suspend fun disconnect() {
        lock.withLock { withContext(Dispatchers.IO) { secrets.clearSteamAccess() } }
        preferences.setSteamStatus(null)
    }

    suspend fun setStatus(status: SteamStatus) = preferences.setSteamStatus(status.encode())

    /** A new account whose first sync isn't saved yet: every sync until then is a baseline, as on the consoles. */
    suspend fun baselinePending(): Boolean = preferences.steamBaselinePending.first()

    /** The baseline's snapshot is saved: from the next sync on, the play since counts. */
    suspend fun baselineSaved() = preferences.setSteamBaselinePending(false)

    private fun readOnly() = SteamException(SteamException.Kind.NOT_CONNECTED, VaultWriteGate.onYourPhone("connect Steam on your phone."))

    private companion object {
        const val TAG = "SteamAccount"
    }
}
