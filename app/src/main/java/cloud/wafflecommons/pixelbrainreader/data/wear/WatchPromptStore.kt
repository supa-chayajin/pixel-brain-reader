package cloud.wafflecommons.pixelbrainreader.data.wear

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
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

/** Its own file: the prompts change with each reminder and answer, which no setting does. A file that can't be read starts over, empty. */
private val Context.watchPromptStore: DataStore<Preferences> by preferencesDataStore(
    name = "watch_prompts",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * The prompts this phone keeps for the watch (14.1, WO7; [WatchPromptList]), device-only, never the
 * vault: the posters write them as they post, move on or cancel their notification; the state reads
 * them ([prompts]); an answer from the watch reads one ([get]).
 */
@Singleton
class WatchPromptStore @Inject constructor(@param:ApplicationContext private val context: Context) {

    val prompts: Flow<List<KeptPrompt>> = context.watchPromptStore.data
        .catch { e ->
            if (e is IOException) {
                Log.w(TAG, "The watch's prompts unreadable: ${e.javaClass.simpleName}")
                emit(emptyPreferences())
            } else {
                throw e
            }
        }
        .map { WatchPromptList.decode(it[KEY]) }
        .distinctUntilChanged()

    suspend fun get(id: String): KeptPrompt? = prompts.first().firstOrNull { it.prompt.id == id }

    /** Throws when the disk refuses: the caller decides what an unkept prompt means. */
    suspend fun put(kept: KeptPrompt, now: Long = System.currentTimeMillis()) = edit { WatchPromptList.put(it, kept, now) }

    suspend fun remove(id: String) = edit { WatchPromptList.remove(it, id) }

    suspend fun removeKind(kind: String) = edit { WatchPromptList.removeKind(it, kind) }

    private suspend fun edit(change: (List<KeptPrompt>) -> List<KeptPrompt>) {
        context.watchPromptStore.edit { prefs ->
            val before = WatchPromptList.decode(prefs[KEY])
            val after = change(before)
            if (after != before) prefs[KEY] = WatchPromptList.encode(after)
        }
    }

    private companion object {
        const val TAG = "WatchPromptStore"
        val KEY = stringPreferencesKey("prompts")
    }
}
