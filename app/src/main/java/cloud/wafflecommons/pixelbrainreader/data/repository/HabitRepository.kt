package cloud.wafflecommons.pixelbrainreader.data.repository

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceLogs
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceRole
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePaths
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDeviceWrites
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.HabitDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitConfigEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitLogEntity
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.model.HabitType
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HabitRepository @Inject constructor(
    private val fileRepository: FileRepository,
    private val habitDao: HabitDao,
    private val choreRepository: ChoreRepository,
    private val secretManager: SecretManager,
    private val widgetUpdateManager: WidgetUpdateManager,
    private val pushScheduler: VaultPushScheduler,
    private val deviceRole: DeviceRole
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val habitMutex = Mutex()
    private val habitsDir = "10_Journal/data/habits"
    private val configFile = "10_Journal/data/habits/config.json"

    // --- Auto-Initialization ---

    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (habitDao.getAllConfigs().isEmpty()) {
            importConfigFromJson()
        }
    }

    // --- SSOT: DB Flows ---

    fun getHabitConfigsFlow(): Flow<List<HabitConfig>> {
        return habitDao.getAllConfigsFlow().map { entities ->
            entities.map { mapConfigToDomain(it) }
        }
    }

    fun getLogsForYearFlow(year: Int): Flow<Map<String, List<HabitLogEntry>>> {
        return habitDao.getLogsForYearFlow(year.toString()).map { groupByHabit(it) }
    }

    /** Logs of an inclusive date range, grouped by habit id. */
    fun getLogsBetweenFlow(start: LocalDate, end: LocalDate): Flow<Map<String, List<HabitLogEntry>>> {
        return habitDao.getLogsBetweenFlow(start.toString(), end.toString()).map { groupByHabit(it) }
    }

    private fun groupByHabit(entities: List<HabitLogEntity>): Map<String, List<HabitLogEntry>> =
        entities.groupBy { it.habitId }.mapValues { (_, logs) -> logs.map { mapLogToDomain(it) } }

    // --- DTOs ---
    @Serializable
    data class HabitConfigDto(
        val id: String,
        val title: String,
        val description: String = "",
        val frequency: List<String> = emptyList(),
        val type: String = "BOOLEAN",
        val targetValue: Double = 0.0,
        val unit: String = "",
        val color: String = "#FF5722",
        val icon: String = "check_circle",
        val autoSource: String? = null,
        val createdDate: String = "",
        val archived: Boolean = false,
        val sortOrder: Int = 0,
        // New scheduling fields. NULLABLE on purpose: Gson (used by importConfigFromJson) does
        // NOT apply Kotlin default values, so an OLD config.json without these keys deserializes
        // them as null. Coalesced to defaults at the entity boundary below.
        val scheduleMode: String? = null,
        val intervalCount: Int = 0,
        val intervalUnit: String? = null,
        // The custody "Days" choice; absent (null) = any day, so older files and versions agree.
        val custody: String? = null
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class HabitLogDto(
        val habitId: String,
        val date: String,
        val value: Double,
        val status: String,
        /**
         * When the change was made, in epoch milliseconds (15.0's SD5): a second device's log and the
         * phone's merge by the latest change. Entries written before have none (an untimed change
         * counts as older), and it is left out while null, so they write byte for byte as before.
         */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val at: Long? = null
    )

    // --- Bridge Logic ---

    /**
     * Sync Bridge: reconciles the vault's habit config and yearly log files into Room.
     *
     * Files are parsed OUTSIDE any transaction (the walk used to hold Room's writer lock) and only
     * rows that actually differ are written: an unchanged vault causes no Room invalidation, where
     * every reconcile (startup, each sync) used to rewrite every habit row and recompute the Habits
     * and Stats screens.
     */
    suspend fun syncWithFileSystem() = withContext(Dispatchers.IO) {
        val root = fileRepository.getLocalFile(habitsDir)
        if (!root.exists()) {
            Log.d("DataSync", "Habits directory not found")
            return@withContext
        }

        importConfigFromJson()

        val parsed = LinkedHashMap<Pair<String, String>, HabitLogEntity>()
        val changedAt = HashMap<Pair<String, String>, Long?>()
        root.walk()
            .filter { it.isFile && it.name.startsWith("log_") && it.name.endsWith(".json") }
            .forEach { file ->
                try {
                    val content = file.readText()
                    if (content.isBlank()) return@forEach
                    val logs: Map<String, List<HabitLogDto>> = jsonParser.decodeFromString(content)
                    logs.forEach { (habitId, entries) ->
                        entries.forEach { dto ->
                            parsed[habitId to dto.date] = HabitLogEntity(
                                habitId = habitId,
                                date = dto.date,
                                value = dto.value,
                                status = parseStatus(dto.status)
                            )
                            changedAt[habitId to dto.date] = dto.at
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PBR_SYNC", "Failed to parse ${file.name}: ${e.message}")
                }
            }
        // Every second device's own log beside the phone's (15.0's SD5): a day takes the latest change.
        deviceLogEntries().forEach { (habitId, dto) ->
            val key = habitId to dto.date
            if (key !in parsed || DeviceLogs.newer(dto.at, changedAt[key])) {
                parsed[key] = HabitLogEntity(habitId = habitId, date = dto.date, value = dto.value, status = parseStatus(dto.status))
                changedAt[key] = dto.at
            }
        }
        if (parsed.isEmpty()) return@withContext

        val years = parsed.values.map { it.date.take(4) }.toSet()
        val existing = years.flatMap { habitDao.getLogsForYear(it) }.associateBy { it.habitId to it.date }
        val changed = parsed.values.filter { existing[it.habitId to it.date] != it }
        if (changed.isNotEmpty()) {
            habitDao.insertLogs(changed)
            Log.d("PBR_SYNC", "Reconciled ${changed.size} habit log(s)")
        }
    }

    /** Every second device's habit log entries (15.0's SD5), device by device; an unreadable file is left out. */
    private fun deviceLogEntries(): List<Pair<String, HabitLogDto>> =
        DeviceLogs.habitLogFiles(fileRepository.getLocalFile(SecondDevicePaths.DEVICES)).flatMap { file ->
            try {
                val content = file.readText()
                if (content.isBlank()) {
                    emptyList()
                } else {
                    jsonParser.decodeFromString<Map<String, List<HabitLogDto>>>(content)
                        .flatMap { (habitId, entries) -> entries.map { habitId to it } }
                }
            } catch (e: Exception) {
                Log.e("PBR_SYNC", "A device's habit log could not be read: ${e.javaClass.simpleName}")
                emptyList()
            }
        }

    /** config.json as the import reads it (Gson: absent keys stay null, see [HabitConfigDto]). */
    private fun parseConfigs(content: String): List<HabitConfigDto>? =
        gson.fromJson(content, object : TypeToken<List<HabitConfigDto>>() {}.type)

    suspend fun importConfigFromJson() = withContext(Dispatchers.IO) {
        try {
            val content = fileRepository.readFile(configFile)
            if (content.isNullOrBlank()) return@withContext

            val configs: List<HabitConfigDto> = parseConfigs(content) ?: return@withContext
            val entities = configs.map { it.toEntity() }
            // Unchanged → no delete + re-insert, so no invalidation of every habit observer.
            if (entities.toSet() == habitDao.getAllConfigs().toSet()) return@withContext

            habitDao.replaceAllConfigs(entities)
            Log.d("HabitRepository", "Imported ${entities.size} habit config(s) from JSON")
        } catch (e: JsonSyntaxException) {
            Log.e("HabitRepository", "JSON Syntax Error in habit config", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("HabitRepository", "Error importing config", e)
        }
    }

    /** Every habit config as config.json holds it. */
    private suspend fun configDtos(): List<HabitConfigDto> = habitDao.getAllConfigs()
        .map { entity ->
            HabitConfigDto(
                id = entity.id,
                title = entity.title.trim(),
                description = entity.description,
                frequency = entity.frequency,
                type = entity.type,
                targetValue = entity.targetValue,
                unit = entity.unit,
                color = entity.color,
                icon = entity.icon,
                autoSource = entity.autoSource,
                createdDate = entity.createdDate,
                archived = entity.archived,
                sortOrder = entity.sortOrder,
                scheduleMode = entity.scheduleMode,
                intervalCount = entity.intervalCount,
                intervalUnit = entity.intervalUnit,
                custody = entity.custody.ifEmpty { null }
            )
        }

    suspend fun exportConfigToJson() = withContext(Dispatchers.IO) {
        try {
            fileRepository.createLocalFolder(habitsDir)
            // 13.4: a config.json that no longer parses is moved aside, never overwritten.
            VaultListFiles.replace(fileRepository, configFile, gson.toJson(configDtos()), ::parseConfigs)
            Log.d("HabitRepository", "Exported configs to JSON successfully")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("HabitRepository", "Error exporting config to JSON", e)
        }
    }

    /**
     * Repair's "Write them back to the vault" (13.4, S7): the habits' config.json, then the home's
     * rooms.json and chores.json, from Room, then a full commit → pull → push. A file that no longer
     * parses is moved aside first; a file whose items the app holds none of is left as it is, and the
     * files left so are returned (Repair says to reload from the vault first). Throws on any failure
     * (a write, a file that couldn't be kept aside, the sync) so Repair reports it.
     */
    suspend fun performBulkConfigSync(): List<VaultListFile> = withContext(Dispatchers.IO) {
        val left = buildList {
            if (!writeBackConfig()) add(VaultListFile.HABITS)
            addAll(choreRepository.writeBackHomeConfig())
        }

        val (owner, repo) = secretManager.getRepoInfo()
        if (owner.isNullOrBlank() || repo.isNullOrBlank()) {
            throw IllegalStateException("Repository is not configured")
        }
        fileRepository.syncRepository(owner, repo).getOrThrow()
        left
    }

    /** config.json from Room for Repair: false when it was left as it is ([VaultListFiles.writeBack]). */
    private suspend fun writeBackConfig(): Boolean {
        val dtos = configDtos()
        fileRepository.createLocalFolder(habitsDir)
        return VaultListFiles.writeBack(fileRepository, configFile, dtos.size, gson.toJson(dtos), ::parseConfigs)
    }

    // --- Operations ---

    suspend fun getHabitConfigs(): List<HabitConfig> = withContext(Dispatchers.IO) {
        habitDao.getAllConfigs().map { mapConfigToDomain(it) }
    }

    suspend fun getLogsForYear(year: Int): Map<String, List<HabitLogEntry>> = withContext(Dispatchers.IO) {
        groupByHabit(habitDao.getLogsForYear(year.toString()))
    }

    suspend fun logHabit(date: LocalDate, entry: HabitLogEntry) = logHabits(date, listOf(entry))

    /**
     * Records log entries of ONE day: Room first (the checkbox flips on the next frame), then the
     * vault's yearly JSON, then one widget refresh and one batched push request for the whole batch.
     * Each change is timed; a second device writes its own log, the phone's stays the phone's (15.0's
     * SD5).
     */
    suspend fun logHabits(date: LocalDate, entries: List<HabitLogEntry>) {
        if (entries.isEmpty()) return

        // Phase 1 — Optimistic UI: write Room FIRST, off the mutex.
        withContext(Dispatchers.IO) {
            habitDao.insertLogs(entries.map { mapLogToEntity(it) })
        }

        // Phase 2 — Vault persistence (yearly JSON). The mutex serializes concurrent writers of the
        // same year file (app + widget), so they can't drop each other's entries.
        val savedToVault = try {
            habitMutex.withLock {
                // The permit opens a second device's own log to it, and nothing on the phone (SD5).
                SecondDeviceWrites.permitted {
                    withContext(Dispatchers.IO) {
                        val logPath = logPathOf(date.year)
                        val allLogs = readYearLogsForUpdate(logPath, date.year)
                        entries.forEach { entry ->
                            val habitLogs = allLogs.getOrPut(entry.habitId) { mutableListOf() }
                            // A day written again unchanged keeps its time: only a change is timed.
                            val held = habitLogs.firstOrNull { it.date == entry.date }
                            if (held != null && held.value == entry.value && held.status == entry.status.name) return@forEach
                            habitLogs.removeAll { it.date == entry.date }
                            habitLogs.add(HabitLogDto(entry.habitId, entry.date, entry.value, entry.status.name, at = entry.timestamp))
                        }
                        fileRepository.saveFileLocally(logPath, jsonParser.encodeToString(allLogs))
                    }
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Room holds the entries, so every screen and widget stays correct; only the vault copy
            // misses them.
            Log.e("HabitRepository", "Failed to write the habit log of $date to the vault", e)
            false
        }

        // Refresh widgets so the Habits/Companion widgets reflect the new completion state.
        runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }

        // Phase 3 — Git: queued and batched in the background; a toggle never waits for the network.
        if (savedToVault) pushScheduler.requestPush()
    }

    /** The habit log of [year] this device writes: the phone's, or a second device's own (15.0's SD5). */
    private fun logPathOf(year: Int): String =
        if (VaultWriteGate.secondDevice) {
            DeviceLogs.habitLog(deviceRole.deviceId() ?: throw IOException("This device has no id yet"), year)
        } else {
            "$habitsDir/log_$year.json"
        }

    /**
     * The year's logs for a read-modify-write. An unreadable file is never overwritten with one
     * holding only the new entries — that wiped the whole year's history: it is moved aside, and the
     * year is rebuilt from Room, which holds every log previously imported from it.
     */
    private suspend fun readYearLogsForUpdate(path: String, year: Int): MutableMap<String, MutableList<HabitLogDto>> {
        val content = fileRepository.readFile(path)
        if (content.isNullOrBlank()) return mutableMapOf()
        return try {
            jsonParser.decodeFromString<MutableMap<String, MutableList<HabitLogDto>>>(content)
        } catch (e: Exception) {
            val backup = fileRepository.moveAsideCorrupt(path)
                ?: throw IOException("Unreadable habit log $path could not be preserved", e)
            Log.e("HabitRepository", "Unreadable habit log moved aside to ${backup.name}", e)
            habitDao.getLogsForYear(year.toString())
                .groupBy { it.habitId }
                .mapValues { (_, logs) ->
                    logs.map { HabitLogDto(it.habitId, it.date, it.value, it.status.name) }.toMutableList()
                }
                .toMutableMap()
        }
    }

    /** Most recent COMPLETED date for a habit (this + last year), for INTERVAL scheduling. */
    suspend fun getLastCompletedDate(habitId: String): LocalDate? = withContext(Dispatchers.IO) {
        val year = LocalDate.now().year
        val logs = habitDao.getLogsForYear(year.toString()) + habitDao.getLogsForYear((year - 1).toString())
        logs.asSequence()
            .filter { it.habitId == habitId && it.status == HabitStatus.COMPLETED }
            .maxByOrNull { it.date }
            ?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }

    suspend fun addHabitConfig(config: HabitConfig) = habitMutex.withLock {
        withContext(Dispatchers.IO) {
            habitDao.insertConfig(mapConfigToEntity(config))
            exportConfigToJson() // Instantly mirror the change into the vault JSON
            runCatching { widgetUpdateManager.scheduleSnapshotUpdate() }
            pushScheduler.requestPush()
        }
    }

    // --- Mappers ---

    private fun parseStatus(raw: String): HabitStatus =
        try {
            HabitStatus.valueOf(raw)
        } catch (e: IllegalArgumentException) {
            HabitStatus.FAILED
        }

    // A title is kept without the spaces around it (15.0's TN, 14.1's H11): read, saved and written back.
    private fun HabitConfigDto.toEntity() = HabitConfigEntity(
        id = id,
        title = title.trim(),
        description = description,
        frequency = frequency,
        targetValue = targetValue,
        unit = unit,
        type = type,
        color = color,
        icon = icon,
        autoSource = autoSource,
        createdDate = createdDate,
        archived = archived,
        sortOrder = sortOrder,
        scheduleMode = scheduleMode ?: "WEEKLY",
        intervalCount = intervalCount,
        intervalUnit = intervalUnit ?: "DAY",
        custody = custody.orEmpty()
    )

    private fun mapConfigToEntity(domain: HabitConfig): HabitConfigEntity {
        return HabitConfigEntity(
            id = domain.id,
            title = domain.title.trim(),
            description = domain.description,
            frequency = domain.frequency, // List<String> natively supported with converters
            targetValue = domain.targetValue,
            unit = domain.unit,
            type = domain.type.name,
            color = domain.color,
            icon = domain.icon,
            autoSource = domain.autoSource,
            createdDate = domain.createdDate,
            archived = domain.archived,
            sortOrder = domain.sortOrder,
            scheduleMode = domain.scheduleMode,
            intervalCount = domain.intervalCount,
            intervalUnit = domain.intervalUnit,
            custody = domain.custody
        )
    }

    private fun mapConfigToDomain(entity: HabitConfigEntity): HabitConfig {
        return HabitConfig(
            id = entity.id,
            title = entity.title,
            description = entity.description,
            frequency = entity.frequency, // List<String>
            targetValue = entity.targetValue,
            unit = entity.unit,
            type = try { HabitType.valueOf(entity.type) } catch (e: Exception) { HabitType.BOOLEAN },
            color = entity.color,
            icon = entity.icon,
            autoSource = entity.autoSource,
            createdDate = entity.createdDate,
            archived = entity.archived,
            sortOrder = entity.sortOrder,
            scheduleMode = entity.scheduleMode,
            intervalCount = entity.intervalCount,
            intervalUnit = entity.intervalUnit,
            custody = entity.custody
        )
    }

    private fun mapLogToEntity(domain: HabitLogEntry): HabitLogEntity {
        return HabitLogEntity(
            habitId = domain.habitId,
            date = domain.date,
            value = domain.value,
            status = domain.status
        )
    }

    private fun mapLogToDomain(entity: HabitLogEntity): HabitLogEntry {
        return HabitLogEntry(
            habitId = entity.habitId,
            date = entity.date,
            value = entity.value,
            status = entity.status
        )
    }

    fun calculateCompletion(value: Double, target: Double, type: HabitType): Boolean {
        return if (type == HabitType.MEASURABLE) {
            target > 0 && value >= target
        } else {
            value > 0
        }
    }
}
