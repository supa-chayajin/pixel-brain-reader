package cloud.wafflecommons.pixelbrainreader.data.device

import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationState
import cloud.wafflecommons.pixelbrainreader.data.gamification.XpCalculator
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * A second device's own logs (15.0's SD5, settled decision 18 as amended): its habit ticks, its chore
 * completions and the XP they earned, in its own folder ([SecondDevicePaths.ownFolder]), which no
 * other device writes, so two devices never clash on one file. Every device reads them beside the
 * phone's files when it reconciles: a habit's day takes the latest change, a chore its latest done
 * date, and the XP shown adds the devices' points to the phone's profile, which only the phone
 * writes. Which habits and chores there are stays the phone's to say.
 */
object DeviceLogs {

    /** How the devices' chore and XP logs are read and written. */
    val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** A device's habit log of [year], shaped like the phone's `10_Journal/data/habits/log_<year>.json`. */
    fun habitLog(deviceId: String, year: Int): String = "${SecondDevicePaths.ownFolder(deviceId)}$HABITS/log_$year.json"

    /** A device's chore completions: each chore's latest done date there ([DeviceChore]). */
    fun chores(deviceId: String): String = SecondDevicePaths.ownFolder(deviceId) + CHORES

    /** The XP a device's ticks and completions earned, day by day. */
    fun xp(deviceId: String): String = SecondDevicePaths.ownFolder(deviceId) + XP

    /** Every device's folder under [devicesRoot] (the vault's `10_Journal/data/devices`), by id; anything else there is left alone. */
    fun folders(devicesRoot: File): List<File> =
        devicesRoot.listFiles().orEmpty()
            .filter { it.isDirectory && DeviceRole.isDeviceId(it.name) }
            .sortedBy { it.name }

    /** Every device's habit logs under [devicesRoot], device by device, year by year. */
    fun habitLogFiles(devicesRoot: File): List<File> =
        folders(devicesRoot).flatMap { folder ->
            File(folder, HABITS).listFiles().orEmpty()
                .filter { it.isFile && LOG_NAME.matches(it.name) }
                .sortedBy { it.name }
        }

    /** Every device's chore log under [devicesRoot]. */
    fun choreFiles(devicesRoot: File): List<File> = folders(devicesRoot).map { File(it, CHORES) }.filter { it.isFile }

    /** Every device's XP log under [devicesRoot]. */
    fun xpFiles(devicesRoot: File): List<File> = folders(devicesRoot).map { File(it, XP) }.filter { it.isFile }

    /**
     * True when a change made at [candidate] replaces one made at [held]: the later wins, an untimed
     * change (every one written before 15.0) counts as older than any timed one, and a tie keeps the
     * one held.
     */
    fun newer(candidate: Long?, held: Long?): Boolean = when {
        candidate == null -> false
        held == null -> true
        else -> candidate > held
    }

    /** The later of the phone's done date and a device's (`yyyy-MM-dd`): one that isn't a date loses, the phone's kept on a tie. */
    fun laterDate(phone: String, device: String): String {
        val theirs = dateOrNull(device) ?: return phone
        val mine = dateOrNull(phone)
        return if (mine == null || theirs.isAfter(mine)) device else phone
    }

    /** The points an XP log holds: the sum of its days, a day that isn't a positive number left out. */
    fun points(days: Map<String, Double>): Double = days.values.filter { it.isFinite() && it > 0.0 }.sum()

    /**
     * What the screens show: [state] (the phone's profile) with the devices' [points] added and
     * levelled up as a grant would. The attributes, the class and the history stay the profile's.
     */
    fun shown(state: GamificationState, points: Double): GamificationState {
        if (!(points > 0.0) || points.isInfinite()) return state
        val profile = state.profile
        var level = profile.level
        var xp = profile.currentXp + points
        var target = profile.xpToNextLevel
        var steps = 0
        while (target > 0.0 && xp >= target && steps < MAX_LEVELS) {
            xp -= target
            level++
            target = XpCalculator.getXpForNextLevel(level)
            steps++
        }
        return state.copy(profile = profile.copy(level = level, currentXp = xp, xpToNextLevel = target))
    }

    private fun dateOrNull(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (e: DateTimeParseException) {
        null
    }

    private const val HABITS = "habits"
    private const val CHORES = "chores.json"
    private const val XP = "xp.json"
    private val LOG_NAME = Regex("log_\\d{4}\\.json")

    /** A bound on the levels one reading may climb: a profile with a broken target never loops for long. */
    private const val MAX_LEVELS = 1_000
}

/** A chore in a device's log: its latest done date there, and when that was marked (epoch milliseconds). */
@Serializable
data class DeviceChore(val done: String, val at: Long)
