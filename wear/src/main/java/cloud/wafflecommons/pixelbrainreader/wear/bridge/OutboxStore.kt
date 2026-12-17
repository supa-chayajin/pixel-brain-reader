package cloud.wafflecommons.pixelbrainreader.wear.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The outbox on the watch's own storage (v14, WO3): one small file ([OutboxFile]), read once, then
 * every change written before it counts, so an action queued survives the app's process and a reboot.
 * Never a cloud store (Q25): the file stays on the watch.
 */
class OutboxStore(private val file: File) {

    private val lock = Mutex()
    private var cached: OutboxState? = null
    private val latest = MutableStateFlow<OutboxState?>(null)

    /** The outbox as last read or changed in this process (14.1, WO3b: the tiles follow what waits); null before. */
    val changes: StateFlow<OutboxState?> = latest.asStateFlow()

    suspend fun read(): OutboxState = lock.withLock { loadLocked() }

    /** Applies [change] to the outbox and keeps the result; gives it back. */
    suspend fun update(change: (OutboxState) -> OutboxState): OutboxState = lock.withLock {
        val before = loadLocked()
        val after = change(before)
        if (after != before) {
            withContext(Dispatchers.IO) { AtomicFiles.write(file, OutboxFile.encode(after).encodeToByteArray()) }
        }
        cached = after
        latest.value = after
        after
    }

    private suspend fun loadLocked(): OutboxState {
        cached?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            val bytes = AtomicFiles.read(file) ?: return@withContext OutboxState()
            OutboxFile.decode(bytes.decodeToString()) ?: OutboxState().also { AtomicFiles.setAside(file) }
        }
        cached = loaded
        latest.value = loaded
        return loaded
    }
}
