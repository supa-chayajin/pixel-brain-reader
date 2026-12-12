package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** What a new state changed: the state kept [before] it (null: none yet) and the one kept now. */
data class StateChange(val before: WatchState?, val after: WatchState)

/**
 * The last state the phone sent (v14, WO3), kept on the watch as the message it came in, so the
 * tiles, the complications and the app show it with the phone away. The app follows [states]; a tile
 * or a complication reads [current].
 */
class StateStore(private val file: File) {

    private val lock = Mutex()
    private val state = MutableStateFlow<WatchState?>(null)

    @Volatile
    private var loaded = false

    /** The last state, null before the phone ever sent one: read from disk once [load] ran. */
    val states: StateFlow<WatchState?> = state.asStateFlow()

    /** The last state now, read from disk the first time. */
    suspend fun current(): WatchState? {
        load()
        return state.value
    }

    suspend fun load() {
        if (loaded) return
        lock.withLock { loadLocked() }
    }

    /**
     * Keeps [received], the state the phone just sent (the last one received wins: one phone sends
     * them in order). The change when what it shows changed, its moment aside (null otherwise): the
     * tile and the complications are asked to update only then, each complication only when its own
     * content changed.
     */
    suspend fun save(received: WatchState): StateChange? = lock.withLock {
        loadLocked()
        val before = state.value
        withContext(Dispatchers.IO) { AtomicFiles.write(file, BridgeCodec.encode(received)) }
        state.value = received
        if (before?.copy(publishedAt = 0L) == received.copy(publishedAt = 0L)) null else StateChange(before, received)
    }

    private suspend fun loadLocked() {
        if (loaded) return
        state.value = withContext(Dispatchers.IO) {
            val bytes = AtomicFiles.read(file) ?: return@withContext null
            val decoded = BridgeCodec.decodeState(bytes)
            if (decoded == null) AtomicFiles.setAside(file)
            decoded
        }
        loaded = true
    }
}
