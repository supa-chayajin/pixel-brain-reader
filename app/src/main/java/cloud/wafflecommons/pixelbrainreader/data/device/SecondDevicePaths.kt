package cloud.wafflecommons.pixelbrainreader.data.device

import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What a second writing device may write, by vault path (15.0's SD2, settled decision #18): notes
 * and their attachments, as the desktop writes them, and its own folder
 * `10_Journal/data/devices/<id>/`. Never what the phone owns: the app's data and settings
 * (`10_Journal/data/`, `10_Journal/system/`), the private folder, the plain mission log's folder and
 * today's daily note (the 23:50 burn is its only writer); nor a hidden folder (`.git`, `.obsidian`).
 *
 * Paths are compared without case: the desktops' file systems ignore it, so `10_journal/Data/x`
 * would land on the phone's file there. Pure.
 */
object SecondDevicePaths {

    const val DEVICES = "10_Journal/data/devices/"

    /** A second device's own folder, where its logs live (SD5). */
    fun ownFolder(deviceId: String): String = "$DEVICES$deviceId/"

    /**
     * True when a second device may write the file at [path] (vault-relative, as git names it).
     * [missionLogFolders] is where the plain mission log may be ([SecondDevicePolicy]); null, before
     * anything was read, keeps the default folder apart.
     */
    fun allows(path: String, today: LocalDate, deviceId: String?, missionLogFolders: List<String>?): Boolean {
        val lower = clean(path)?.lowercase(Locale.ROOT) ?: return false
        if (isOwn(lower, deviceId)) return true
        return phoneRoots(missionLogFolders).none { lower.startsWith(it) } && lower != todaysNote(today)
    }

    /**
     * True when a second device may move or delete the folder at [folder]: it lies where the device
     * may write and holds none of the phone's places. The caller still checks each file under it.
     */
    fun allowsFolder(folder: String, today: LocalDate, deviceId: String?, missionLogFolders: List<String>?): Boolean {
        val prefix = clean(folder)?.lowercase(Locale.ROOT)?.plus("/") ?: return false
        if (isOwn(prefix, deviceId)) return true
        val roots = phoneRoots(missionLogFolders)
        return roots.none { prefix.startsWith(it) || it.startsWith(prefix) } && !todaysNote(today).startsWith(prefix)
    }

    private fun isOwn(lower: String, deviceId: String?): Boolean =
        deviceId != null && DeviceRole.isDeviceId(deviceId) && lower.startsWith(ownFolder(deviceId).lowercase(Locale.ROOT))

    /** The phone's places, lowercase, each ending with a slash. */
    private fun phoneRoots(missionLogFolders: List<String>?): List<String> {
        val logs = missionLogFolders.orEmpty().mapNotNull(::clean).ifEmpty { listOf(MissionLogSettings.DEFAULT_FOLDER) }
        return (listOf(DATA, SYSTEM, PRIVATE) + logs.map { "$it/" }).map { it.lowercase(Locale.ROOT) }
    }

    private fun todaysNote(today: LocalDate): String =
        "10_journal/" + today.format(DateTimeFormatter.ISO_LOCAL_DATE) + ".md"

    /**
     * The path without empty segments or `./`; null when it climbs (`..`), is empty, or enters a
     * hidden folder or file.
     */
    private fun clean(path: String): String? {
        val segments = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." || it.startsWith(".") }) return null
        return segments.joinToString("/")
    }

    private const val DATA = "10_Journal/data/"
    private const val SYSTEM = "10_Journal/system/"

    /** The private folder, named through the People folder it holds. */
    private val PRIVATE = VaultSchema.PEOPLE_FOLDER.substringBefore('/') + "/"
}
