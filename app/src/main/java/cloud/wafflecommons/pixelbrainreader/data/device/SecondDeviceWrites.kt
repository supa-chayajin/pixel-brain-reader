package cloud.wafflecommons.pixelbrainreader.data.device

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogFormat
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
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
 * [SecondDevicePaths] for this device: today, its id, and where the plain mission log may be, read
 * from the vault at each write (the phone may change it; a second device writes rarely).
 * `PixelBrainApplication` installs it into [VaultWriteGate.places] at start, whatever the role: only
 * a second device asks it.
 */
@Singleton
class SecondDevicePolicy @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val deviceRole: DeviceRole
) : SecondDevicePlaces {

    override fun allows(path: String): Boolean =
        SecondDevicePaths.allows(path, LocalDate.now(), deviceRole.deviceId(), missionLogFolders())

    override fun allowsFolder(folder: String): Boolean =
        SecondDevicePaths.allowsFolder(folder, LocalDate.now(), deviceRole.deviceId(), missionLogFolders())

    override fun offers(path: String): Boolean =
        SecondDevicePaths.allows(path, LocalDate.now(), deviceRole.deviceId(), lastFolders)

    /** Where the mission log may be as the last write read it, for [offers]: a screen never reads the disk. */
    @Volatile
    private var lastFolders: List<String>? = null

    /** Reads where the mission log may be again for [offers]; off the main thread (`PixelBrainApplication` at start). */
    fun refresh() {
        missionLogFolders()
    }

    private fun missionLogFolders(): List<String> = readMissionLogFolders().also { lastFolders = it }

    /**
     * The folder the log's settings name. Without them, or when they can't be read (15.1): the phone's
     * own default, in the modes' first work folder ([MissionLogFormat.defaultFolder]), and the one it
     * takes without work folders. This device can't tell which of the two, so it writes in neither.
     */
    private fun readMissionLogFolders(): List<String> {
        val named = fromVault(MissionLogRepository.SETTINGS_PATH) { it["folder"]?.jsonPrimitive?.contentOrNull }
        if (named != null) return listOf(named)
        val workFolders = fromVault(ModesRepository.PATH) { modes ->
            modes["workFolders"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
        }
        return listOf(MissionLogFormat.defaultFolder(workFolders.orEmpty()), MissionLogSettings.DEFAULT_FOLDER).distinct()
    }

    /** What [read] takes from the vault's JSON file at [path]; null when it's missing or can't be read. */
    private fun <T : Any> fromVault(path: String, read: (JsonObject) -> T?): T? = try {
        File(File(context.filesDir, "vault"), path).takeIf { it.isFile }
            ?.let { read(Json.parseToJsonElement(it.readText()).jsonObject) }
    } catch (e: Exception) {
        null
    }
}
