package cloud.wafflecommons.pixelbrainreader.data.device

import androidx.room.withTransaction
import cloud.wafflecommons.pixelbrainreader.data.gamification.Attribute
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationState
import cloud.wafflecommons.pixelbrainreader.data.gamification.PlayerProfile
import cloud.wafflecommons.pixelbrainreader.data.local.AppDatabase
import cloud.wafflecommons.pixelbrainreader.data.local.dao.ChoreDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.HabitDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.HomeRoomDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChoreEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitLogEntity
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/**
 * 15.0's SD5: a second device ticks habits, completes chores and earns XP into its own logs, and
 * every device reads them beside the phone's files; the phone's changes are timed so a day takes the
 * latest change.
 */
class SecondDeviceLogsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var vault: File

    /** The vault on disk, with the lowest writer's own check (SafeFileProvider.atomicWrite). */
    private val fileRepository: FileRepository = mockk(relaxed = true) {
        every { getLocalFile(any()) } answers { File(vault, firstArg<String>()) }
        coEvery { readFile(any()) } answers { File(vault, firstArg<String>()).takeIf { it.isFile }?.readText() }
        coEvery { saveFileLocally(any(), any()) } answers {
            val path = firstArg<String>()
            if (VaultWriteGate.readOnly) VaultWriteGate.check(path)
            File(vault, path).apply { parentFile?.mkdirs() }.writeText(secondArg())
        }
        every { moveAsideCorrupt(any()) } answers {
            val path = firstArg<String>()
            if (!VaultWriteGate.permits(path)) {
                null
            } else {
                val source = File(vault, path)
                File(source.parentFile, source.name + ".corrupt-1").takeIf { source.renameTo(it) }
            }
        }
    }
    private val deviceRole: DeviceRole = mockk { every { deviceId() } returns DEVICE }
    private val habitDao: HabitDao = mockk(relaxed = true) {
        coEvery { getLogsForYear(any()) } returns emptyList()
        coEvery { getAllConfigs() } returns emptyList()
    }
    private val choreDao: ChoreDao = mockk(relaxed = true) { every { getAllChoresAsFlow() } returns flowOf(emptyList()) }
    private val homeRoomDao: HomeRoomDao = mockk(relaxed = true) { every { getAllRoomsAsFlow() } returns flowOf(emptyList()) }
    private val database: AppDatabase = mockk(relaxed = true)
    private val pushScheduler: VaultPushScheduler = mockk(relaxed = true)

    private val chores = ChoreRepository(choreDao, homeRoomDao, fileRepository, database, mockk(relaxed = true), pushScheduler, deviceRole)
    private val habits = HabitRepository(fileRepository, habitDao, chores, mockk(relaxed = true), mockk(relaxed = true), pushScheduler, deviceRole)
    private val gamification = GamificationRepository(fileRepository, mockk(relaxed = true), mockk(relaxed = true), pushScheduler, deviceRole)

    @Before
    fun setUp() {
        vault = folder.newFolder("vault")
        mockkStatic("androidx.room.RoomDatabaseKt")
        val block = slot<suspend () -> Any?>()
        coEvery { database.withTransaction(capture(block)) } coAnswers { block.captured.invoke() }
    }

    @After
    fun tearDown() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    private fun becomeSecondDevice() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        VaultWriteGate.places = object : SecondDevicePlaces {
            override fun allows(path: String) = SecondDevicePaths.allows(path, LocalDate.now(), DEVICE, null)
            override fun allowsFolder(folder: String) = SecondDevicePaths.allowsFolder(folder, LocalDate.now(), DEVICE, null)
        }
    }

    private fun write(path: String, text: String) {
        File(vault, path).apply { parentFile?.mkdirs() }.writeText(text)
    }

    private fun read(path: String): String = File(vault, path).readText()

    private fun exists(path: String): Boolean = File(vault, path).exists()

    /** The entries of [habit] in the habit log at [path], each as its JSON object. */
    private fun entries(path: String, habit: String) =
        Json.parseToJsonElement(read(path)).jsonObject.getValue(habit).jsonArray.map { it.jsonObject }

    private fun tick(day: String, status: HabitStatus, at: Long) =
        HabitLogEntry("read", day, if (status == HabitStatus.COMPLETED) 1.0 else 0.0, status, timestamp = at)

    @Test
    fun `the phone times each change and writes an older entry as it was`() = runBlocking {
        write(PHONE_LOG, """{"read": [{"habitId": "read", "date": "2026-12-01", "value": 1.0, "status": "COMPLETED"}]}""")

        habits.logHabit(LocalDate.of(2026, 12, 2), tick("2026-12-02", HabitStatus.COMPLETED, at = 1_000L))

        val byDay = entries(PHONE_LOG, "read").associateBy { it.getValue("date").jsonPrimitive.content }
        assertFalse("at" in byDay.getValue("2026-12-01"))
        assertEquals("1000", byDay.getValue("2026-12-02").getValue("at").jsonPrimitive.content)
    }

    @Test
    fun `a day written again unchanged keeps its time`() = runBlocking {
        val day = LocalDate.of(2026, 12, 2)
        habits.logHabit(day, tick("2026-12-02", HabitStatus.COMPLETED, at = 1_000L))
        habits.logHabit(day, tick("2026-12-02", HabitStatus.COMPLETED, at = 2_000L))
        assertEquals("1000", entries(PHONE_LOG, "read").single().getValue("at").jsonPrimitive.content)

        habits.logHabit(day, tick("2026-12-02", HabitStatus.SKIPPED, at = 3_000L))
        assertEquals("3000", entries(PHONE_LOG, "read").single().getValue("at").jsonPrimitive.content)
    }

    @Test
    fun `a second device ticks into its own log, never the phone's`() = runBlocking {
        becomeSecondDevice()

        habits.logHabit(LocalDate.of(2026, 12, 2), tick("2026-12-02", HabitStatus.COMPLETED, at = 1_000L))

        assertFalse(exists(PHONE_LOG))
        val entry = entries(DeviceLogs.habitLog(DEVICE, 2026), "read").single()
        assertEquals("COMPLETED", entry.getValue("status").jsonPrimitive.content)
        assertEquals("1000", entry.getValue("at").jsonPrimitive.content)
        coVerify { pushScheduler.requestPush() }
    }

    @Test
    fun `a second device without an id writes nothing`() = runBlocking {
        becomeSecondDevice()
        every { deviceRole.deviceId() } returns null

        habits.logHabit(LocalDate.of(2026, 12, 2), tick("2026-12-02", HabitStatus.COMPLETED, at = 1_000L))

        assertFalse(exists(PHONE_LOG))
        assertFalse(exists("10_Journal/data/devices"))
        coVerify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `a day takes the latest change of every log`() = runBlocking {
        write(
            PHONE_LOG,
            """{"read": [{"habitId": "read", "date": "2026-12-01", "value": 1.0, "status": "COMPLETED"}],
               "run": [{"habitId": "run", "date": "2026-12-02", "value": 0.0, "status": "SKIPPED", "at": 200}]}"""
        )
        write(
            DeviceLogs.habitLog(DEVICE, 2026),
            """{"read": [{"habitId": "read", "date": "2026-12-01", "value": 0.0, "status": "SKIPPED", "at": 100}],
               "run": [{"habitId": "run", "date": "2026-12-02", "value": 1.0, "status": "COMPLETED", "at": 150}],
               "walk": [{"habitId": "walk", "date": "2026-12-03", "value": 1.0, "status": "COMPLETED", "at": 120}]}"""
        )
        write("10_Journal/data/devices/ffffffff/habits/log_2026.json", "{ not json")
        val written = slot<List<HabitLogEntity>>()
        coEvery { habitDao.insertLogs(capture(written)) } just Runs

        habits.syncWithFileSystem()

        val byDay = written.captured.associateBy { it.habitId to it.date }
        assertEquals(HabitStatus.SKIPPED, byDay.getValue("read" to "2026-12-01").status) // timed beats untimed
        assertEquals(HabitStatus.SKIPPED, byDay.getValue("run" to "2026-12-02").status) // the phone's later change
        assertEquals(HabitStatus.COMPLETED, byDay.getValue("walk" to "2026-12-03").status) // a day the device alone logged
        assertEquals(3, written.captured.size)
    }

    @Test
    fun `a second device completes a chore into its own log, never chores json`() = runBlocking {
        becomeSecondDevice()

        chores.updateLastDoneDate("dishes", "2026-12-18")

        coVerify { choreDao.updateLastDoneDate("dishes", "2026-12-18") }
        assertFalse(exists(CHORES))
        val logged = DeviceLogs.json.decodeFromString<Map<String, DeviceChore>>(read(DeviceLogs.chores(DEVICE)))
        assertEquals("2026-12-18", logged.getValue("dishes").done)
        coVerify { pushScheduler.requestPush() }
    }

    @Test
    fun `a chore takes its latest done date of every log`() = runBlocking {
        // Every field the app writes: rooms are read with Gson, which leaves an absent one null.
        write("10_Journal/data/home/rooms.json", """[{"id": "kitchen", "name": "Kitchen", "icon": "kitchen", "color": "#808080", "sortOrder": 0, "createdAt": 1}]""")
        write(
            CHORES,
            """[{"id": "dishes", "name": "Dishes", "roomId": "kitchen", "lastDoneDate": "2026-12-10"},
                {"id": "floor", "name": "Floor", "roomId": "kitchen", "lastDoneDate": "2026-12-17"}]"""
        )
        write(DeviceLogs.chores(DEVICE), """{"dishes": {"done": "2026-12-15", "at": 1}, "floor": {"done": "2026-12-12", "at": 2}}""")
        val written = slot<List<ChoreEntity>>()
        every { choreDao.insertChoresBlocking(capture(written)) } just Runs

        chores.syncWithFileSystem()

        val done = written.captured.associate { it.id to it.lastDoneDate }
        assertEquals(mapOf("dishes" to "2026-12-15", "floor" to "2026-12-17"), done)
    }

    @Test
    fun `the XP shown adds the devices' points to the phone's profile`() = runBlocking {
        write(PROFILE, Json.encodeToString(GamificationState.serializer(), profileAt(90.0)))
        write(DeviceLogs.xp(DEVICE), """{"2026-12-17": 10.0, "2026-12-18": 5.0}""")

        val snapshot = gamification.getStateSnapshot().profile
        gamification.loadState()
        val shown = gamification.gamificationState.first().profile

        assertEquals(2, snapshot.level)
        assertEquals(5.0, snapshot.currentXp, 1e-9)
        assertEquals(snapshot, shown)
    }

    @Test
    fun `a second device's grant goes into its own log, never the profile`() = runBlocking {
        val profile = Json.encodeToString(GamificationState.serializer(), profileAt(90.0))
        write(PROFILE, profile)
        becomeSecondDevice()
        gamification.loadState()
        val levelUp = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { gamification.levelUps.first() } }

        GrantXpUseCase(gamification, mockk(relaxed = true)).executeCustom(Attribute.END, 15.0, "Cleaned: Dishes")

        levelUp.await()
        assertEquals(profile, read(PROFILE))
        val days = DeviceLogs.json.decodeFromString<Map<String, Double>>(read(DeviceLogs.xp(DEVICE)))
        assertEquals(mapOf(LocalDate.now().toString() to 15.0), days)
        assertEquals(2, gamification.gamificationState.first().profile.level)
        assertFalse(gamification.addDevicePoints(1.0)) // no level crossed
        assertEquals(16.0, DeviceLogs.points(DeviceLogs.json.decodeFromString<Map<String, Double>>(read(DeviceLogs.xp(DEVICE)))), 1e-9)
    }

    @Test
    fun `a task ticked in a note on a second device earns its XP in the device's own log`() = runBlocking {
        val profile = Json.encodeToString(GamificationState.serializer(), profileAt(10.0))
        write(PROFILE, profile)
        becomeSecondDevice()

        gamification.processTaskCompletion("- [x] Run 5 km #health #outside")
        gamification.updateState { it.copy(profile = it.profile.copy(currentXp = 99.0)) }

        assertEquals(profile, read(PROFILE))
        val days = DeviceLogs.json.decodeFromString<Map<String, Double>>(read(DeviceLogs.xp(DEVICE)))
        assertEquals(mapOf(LocalDate.now().toString() to 40.0), days)
        assertEquals(50.0, gamification.getStateSnapshot().profile.currentXp, 1e-9)
    }

    private fun profileAt(xp: Double) = GamificationState(profile = PlayerProfile(level = 1, currentXp = xp, xpToNextLevel = 100.0))

    private companion object {
        const val DEVICE = "0a1b2c3d"
        const val PHONE_LOG = "10_Journal/data/habits/log_2026.json"
        const val CHORES = "10_Journal/data/home/chores.json"
        const val PROFILE = "10_Journal/system/gamification_profile.json"
    }
}
