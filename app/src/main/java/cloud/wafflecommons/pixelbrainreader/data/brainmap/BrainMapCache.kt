package cloud.wafflecommons.pixelbrainreader.data.brainmap

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The brain map as last drawn, in `filesDir/brain_map.json` (15.0's BM): outside the vault, derived
 * from the index (a fresh clone's reset deletes it with the other caches, [cloud.wafflecommons.pixelbrainreader.data.device.LocalCopyReset]).
 * An unreadable file, or one an older version drew, reads as none: the map is drawn again.
 */
@Singleton
class BrainMapCache(private val folder: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(context.filesDir)

    fun read(): BrainMap? {
        val file = File(folder, FILE_NAME)
        if (!file.isFile) return null
        return try {
            JSON.decodeFromString(BrainMap.serializer(), file.readText()).takeIf { it.version == BrainMap.VERSION }
        } catch (e: Exception) {
            Log.w(TAG, "brain map file unreadable (${e.javaClass.simpleName}): drawn again")
            null
        }
    }

    /**
     * Written whole to a temporary file, then renamed over the last one. A map that can't be kept (a
     * full disk) is only logged: the map drawn still shows, and the repository keeps it in memory.
     */
    fun write(map: BrainMap) {
        folder.mkdirs()
        val temp = File(folder, "$FILE_NAME.tmp")
        try {
            temp.writeText(JSON.encodeToString(BrainMap.serializer(), map))
        } catch (e: IOException) {
            temp.delete()
            Log.w(TAG, "brain map not kept (${e.javaClass.simpleName})")
            return
        }
        if (!temp.renameTo(File(folder, FILE_NAME))) {
            temp.delete()
            Log.w(TAG, "brain map not kept: the rename failed")
        }
    }

    companion object {
        const val FILE_NAME = "brain_map.json"
        private const val TAG = "BrainMap"
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
