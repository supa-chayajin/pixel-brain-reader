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
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The ids of the watch's actions this phone applied (v14, WO2), pure: one `id|millis` line each, in
 * the order applied, the last [MAX_IDS] of the last [MAX_AGE_MS] kept (an older action is refused).
 * The watch sends an action again until it has the phone's answer, so an answer lost on the way never
 * applies it twice. A line ends with what another action may name it by ([Entry.ref]): a check-in's
 * `|yyyy-MM-dd/<its id>`, which its details look up, a session start's `|start:<millis>`, which a
 * stop or a keep naming it looks up.
 */
object AppliedIds {

    /** About a month of a busy day's taps. */
    const val MAX_IDS = 500

    /** Longer than the watch keeps an action waiting for the phone. */
    const val MAX_AGE_MS = 14 * 24 * 3_600_000L

    /** [ref]: what the action wrote, when another action may refer to it; "" otherwise. */
    data class Entry(val id: String, val at: Long, val ref: String = "")

    /** The entries [raw] holds; a line that doesn't read is skipped. */
    fun parse(raw: String?): List<Entry> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            // The ref last and whole: a check-in id may hold a '|' (a hand-edited day file), an action id never.
            val parts = line.split('|', limit = 3)
            if (parts.size < 2) return@mapNotNull null
            val id = parts[0]
            val at = parts[1].toLongOrNull() ?: return@mapNotNull null
            Entry(id, at, parts.getOrElse(2) { "" }).takeIf { WatchActions.isValidId(id) }
        }
    }

    fun encode(entries: List<Entry>): String =
        entries.joinToString("\n") { if (it.ref.isEmpty()) "${it.id}|${it.at}" else "${it.id}|${it.at}|${it.ref}" }

    fun contains(raw: String?, id: String): Boolean = parse(raw).any { it.id == id }

    /** What the applied action [id] wrote ([Entry.ref]); null when it isn't here or wrote nothing to refer to. */
    fun refOf(raw: String?, id: String): String? = parse(raw).lastOrNull { it.id == id }?.ref?.takeIf { it.isNotEmpty() }

    /**
     * [raw] with [id] applied at [now] (having written [ref]), at its end; the entries older than
     * [MAX_AGE_MS] dropped (one stamped after [now], by a clock set back since, stays) and only the
     * last [MAX_IDS] kept. A [ref] with a line break is not kept (it would split the line).
     */
    fun add(raw: String?, id: String, now: Long, ref: String = ""): String {
        val kept = parse(raw).filter { it.id != id && it.at >= now - MAX_AGE_MS }
        val safeRef = ref.takeIf { r -> r.none { it == '\n' || it == '\r' } }.orEmpty()
        return encode((kept + Entry(id, now, safeRef)).takeLast(MAX_IDS))
    }
}

/**
 * Its own file, not `user_preferences`: it changes at every watch action, and the bridge's memory
 * has nothing to do with a setting. A file the device can't read starts over, empty.
 */
private val Context.watchBridgeStore: DataStore<Preferences> by preferencesDataStore(
    name = "watch_bridge",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** The state last sent, apart: a Preferences file is rewritten whole at each edit, the ledger with it. */
private val Context.watchBridgeSentStore: DataStore<Preferences> by preferencesDataStore(
    name = "watch_bridge_sent",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * The bridge's memory on this phone (v14, WO2), device-only, never the vault: the watch's actions
 * already applied ([AppliedIds]), the state last sent, so an unchanged one isn't sent again after
 * the app restarts, and each watch's last hello (14.1, WO7: [WatchHelloRecords]).
 */
@Singleton
class WatchBridgeStore @Inject constructor(@param:ApplicationContext private val context: Context) {

    suspend fun isApplied(id: String): Boolean = AppliedIds.contains(read(context.watchBridgeStore, KEY_APPLIED), id)

    /** What the applied action [id] wrote ([AppliedIds.refOf]), or null. */
    suspend fun refOf(id: String): String? = AppliedIds.refOf(read(context.watchBridgeStore, KEY_APPLIED), id)

    /** Throws when the disk refuses the write: the caller decides what an unrecorded action means. */
    suspend fun markApplied(id: String, now: Long, ref: String = "") {
        context.watchBridgeStore.edit { it[KEY_APPLIED] = AppliedIds.add(it[KEY_APPLIED], id, now, ref) }
    }

    /** What each watch said in its last hello (14.1, WO7). */
    suspend fun hellos(): List<WatchHelloRecord> = WatchHelloRecords.parse(read(context.watchBridgeSentStore, KEY_HELLOS))

    /** Keeps [record]; a disk that refuses keeps the last one (the watch says hello again at its next start). */
    suspend fun recordHello(record: WatchHelloRecord) {
        try {
            context.watchBridgeSentStore.edit { it[KEY_HELLOS] = WatchHelloRecords.put(it[KEY_HELLOS], record) }
        } catch (e: IOException) {
            Log.w(TAG, "A watch's hello not kept: ${e.javaClass.simpleName}")
        }
    }

    /** The signature of the state last sent ([WatchStatePublisher]), or null. */
    suspend fun lastSent(): String? = read(context.watchBridgeSentStore, KEY_LAST_SENT)

    suspend fun setLastSent(signature: String?) {
        try {
            context.watchBridgeSentStore.edit { prefs ->
                if (signature == null) prefs.remove(KEY_LAST_SENT) else prefs[KEY_LAST_SENT] = signature
            }
        } catch (e: IOException) {
            // The next start sends the state once more: harmless.
            Log.w(TAG, "The watch state's signature not saved: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun read(store: DataStore<Preferences>, key: Preferences.Key<String>): String? = store.data
        .catch { e ->
            if (e is IOException) {
                Log.w(TAG, "The watch bridge's memory unreadable: ${e.javaClass.simpleName}")
                emit(emptyPreferences())
            } else {
                throw e
            }
        }
        .map { it[key] }
        .first()

    private companion object {
        const val TAG = "WatchBridgeStore"
        val KEY_APPLIED = stringPreferencesKey("applied_ids")
        val KEY_LAST_SENT = stringPreferencesKey("last_state")
        val KEY_HELLOS = stringPreferencesKey("hellos")
    }
}
