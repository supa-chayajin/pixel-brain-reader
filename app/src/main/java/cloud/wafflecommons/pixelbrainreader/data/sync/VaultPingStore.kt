package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Its own file: the looks write it every 15 minutes, which no setting does. A file that can't be read starts over, empty. */
private val Context.vaultPingStore: DataStore<Preferences> by preferencesDataStore(
    name = "vault_pings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** What the vault pings keep (15.0's VP, [PingState]): on this device, never in the vault. */
@Singleton
class VaultPingStore @Inject constructor(@param:ApplicationContext private val context: Context) {

    val state: Flow<PingState> = context.vaultPingStore.data
        .catch { e ->
            if (e is IOException) {
                Log.w(TAG, "The vault pings' state unreadable: ${e.javaClass.simpleName}")
                emit(emptyPreferences())
            } else {
                throw e
            }
        }
        .map(::decode)
        .distinctUntilChanged()

    suspend fun read(): PingState = state.first()

    suspend fun update(change: (PingState) -> PingState) {
        context.vaultPingStore.edit { prefs ->
            val before = decode(prefs)
            val after = change(before)
            if (after == before) return@edit
            prefs[ANNOUNCED] = after.announced
            prefs[SIGNATURE] = after.signature
            prefs[LAST_LOOK_AT] = after.lastLookAt
            prefs[LAST_LOOK_FAILED] = after.lastLookFailed
            prefs[DELAYS] = after.delays.joinToString(",")
        }
    }

    private fun decode(prefs: Preferences) = PingState(
        announced = prefs[ANNOUNCED].orEmpty(),
        signature = prefs[SIGNATURE].orEmpty(),
        lastLookAt = prefs[LAST_LOOK_AT] ?: 0L,
        lastLookFailed = prefs[LAST_LOOK_FAILED] ?: false,
        delays = prefs[DELAYS].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }
    )

    private companion object {
        const val TAG = "VaultPingStore"
        val ANNOUNCED = stringSetPreferencesKey("announced")
        val SIGNATURE = stringPreferencesKey("signature")
        val LAST_LOOK_AT = longPreferencesKey("last_look_at")
        val LAST_LOOK_FAILED = booleanPreferencesKey("last_look_failed")
        val DELAYS = stringPreferencesKey("delays")
    }
}
