package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The second device's permit (15.0's SD2). On a second writing device the lowest writers write only
 * inside [permitted], and only where [SecondDevicePaths] allows: a feature opens on that device by
 * running its write inside it (SD6), and anything that doesn't stays refused as on a read-only
 * device. A coroutine context element, so the permit follows its coroutine across
 * `withContext(Dispatchers.IO)` and into the coroutines it launches; one launched from another scope
 * doesn't carry it.
 */
object SecondDeviceWrites {

    private val permit = ThreadLocal<Boolean?>()

    /** Runs [block] with the permit. Changes nothing on the phone or a read-only device. */
    suspend fun <T> permitted(block: suspend () -> T): T = withContext(permit.asContextElement(true)) { block() }

    /** True inside [permitted], on whichever thread its coroutine runs. */
    val active: Boolean
        get() = permit.get() == true
}

/** Where a second device may write: [SecondDevicePolicy] there, [NONE] until it is installed. */
interface SecondDevicePlaces {
    fun allows(path: String): Boolean
    fun allowsFolder(folder: String): Boolean

    /**
     * [allows] for a screen deciding what to offer (15.0's SD6): it reads nothing from the disk, so a
     * place may be a moment old; the write asks [allows] again.
     */
    fun offers(path: String): Boolean = allows(path)

    companion object {
        val NONE: SecondDevicePlaces = object : SecondDevicePlaces {
            override fun allows(path: String) = false
            override fun allowsFolder(folder: String) = false
        }
    }
}

/**
 * [SecondDevicePaths] for this device: today, its id, and the plain mission log's folder read from
 * its settings on disk at each write (the phone may change it; a second device writes rarely).
 * `PixelBrainApplication` installs it into [VaultWriteGate.places] at start, whatever the role: only
 * a second device asks it.
 */
@Singleton
class SecondDevicePolicy @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val deviceRole: DeviceRole
) : SecondDevicePlaces {

    override fun allows(path: String): Boolean =
        SecondDevicePaths.allows(path, LocalDate.now(), deviceRole.deviceId(), missionLogFolder())

    override fun allowsFolder(folder: String): Boolean =
        SecondDevicePaths.allowsFolder(folder, LocalDate.now(), deviceRole.deviceId(), missionLogFolder())

    override fun offers(path: String): Boolean =
        SecondDevicePaths.allows(path, LocalDate.now(), deviceRole.deviceId(), lastFolder)

    /** The mission log's folder as the last write read it, for [offers]: a screen never reads the disk. */
    @Volatile
    private var lastFolder: String? = null

    /** Reads the mission log's folder again for [offers]; off the main thread (`PixelBrainApplication` at start). */
    fun refresh() {
        missionLogFolder()
    }

    /** The folder named in the mission log's settings; null (the default folder) when they can't be read. */
    private fun missionLogFolder(): String? = readMissionLogFolder().also { lastFolder = it }

    private fun readMissionLogFolder(): String? = try {
        val file = File(File(context.filesDir, "vault"), MissionLogRepository.SETTINGS_PATH)
        if (!file.isFile) {
            null
        } else {
            Json.parseToJsonElement(file.readText()).jsonObject["folder"]?.jsonPrimitive?.contentOrNull
        }
    } catch (e: Exception) {
        null
    }
}
