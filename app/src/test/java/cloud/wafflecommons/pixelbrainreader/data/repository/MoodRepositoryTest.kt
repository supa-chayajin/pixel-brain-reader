package cloud.wafflecommons.pixelbrainreader.data.repository

import androidx.room.withTransaction
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.AppDatabase
import cloud.wafflecommons.pixelbrainreader.data.local.dao.MoodDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFiles
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class MoodRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val fileRepository: FileRepository = mockk(relaxed = true)
    private val moodDao: MoodDao = mockk(relaxed = true)
    private val database: AppDatabase = mockk(relaxed = true)
    private val pushScheduler: VaultPushScheduler = mockk(relaxed = true)
    private val widgetUpdateManager: WidgetUpdateManager = mockk(relaxed = true)
    private val emojiSet = MutableStateFlow<MoodEmojiSet>(MoodEmojiSets.CLASSIC)
    private val gamificationPreferences: GamificationPreferences = mockk {
        every { moodEmojiSetFlow } returns emojiSet
    }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }
    private lateinit var repository: MoodRepository

    /** The vault's files (path → content), read and written through the mocked FileRepository. */
    private val files = HashMap<String, String>()

    private val day = LocalDate.of(2026, 11, 29)

    @Before
    fun setup() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.e(any(), any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any()) } returns 0
        every { android.util.Log.d(any(), any()) } returns 0

        // The transaction runs its block as it is: the table is a mock.
        mockkStatic("androidx.room.RoomDatabaseKt")
        val block = slot<suspend () -> Any?>()
        coEvery { database.withTransaction(capture(block)) } coAnswers { block.captured.invoke() }

        coEvery { fileRepository.readFile(any()) } answers { files[firstArg()] }
        coEvery { fileRepository.saveFileLocally(any(), any()) } answers { files[firstArg()] = secondArg() }
        // No rebase under way unless a test says so.
        every { fileRepository.getLocalFile(match { it.startsWith(".git/") }) } answers { File(folder.root, "no-${firstArg<String>().substringAfter('/')}") }

        repository = newRepository()
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
        unmockkStatic("androidx.room.RoomDatabaseKt")
        unmockkStatic(android.util.Log::class)
    }

    private fun newRepository() = MoodRepository(
        fileRepository = fileRepository,
        moodDao = moodDao,
        database = database,
        pushScheduler = pushScheduler,
        widgetUpdateManager = widgetUpdateManager,
        gamificationPreferences = gamificationPreferences
    )

    private fun dto(time: String, score: Int, label: String = "🙂", id: String? = null, activities: List<String> = emptyList(), note: String? = null) =
        MoodEntryDto(time, score, label, activities, note, id)

    private fun encode(date: LocalDate, vararg entries: MoodEntryDto): String =
        json.encodeToString(DailyMoodDataDto.serializer(), DailyMoodDataDto(date.toString(), entries.toList()))

    private fun write(date: LocalDate, vararg entries: MoodEntryDto) {
        files[MoodFiles.path(date)] = encode(date, *entries)
    }

    private fun dayFile(date: LocalDate): DailyMoodDataDto =
        json.decodeFromString(DailyMoodDataDto.serializer(), files.getValue(MoodFiles.path(date)))

    /** The day's check-ins as Room's rows show them to the tab, in file order. */
    private fun shown(date: LocalDate): List<MoodEntry> = MoodRows.of(date, dayFile(date).entries).map(MoodRows::toEntry)

    /** The folder the scan reads, as the vault's `10_Journal/data/health/mood`. */
    private fun moodFolder(): File = File(folder.root, "mood").apply { mkdirs() }.also { dir ->
        every { fileRepository.getLocalFile(MoodFiles.DIR) } returns dir
    }

    // --- Adding ---

    @Test
    fun addEntry_CreatesNewFile_WhenMissing() = runTest {
        val date = LocalDate.of(2026, 1, 5)
        val path = "10_Journal/data/health/mood/2026-01-05.json"

        coEvery { fileRepository.readFile(path) } returns null

        val capturedContentSlot = slot<String>()
        coEvery { fileRepository.saveFileLocally(path, capture(capturedContentSlot)) } just Runs

        val entry = MoodEntry("09:00", 3, "😐", listOf("Reading"))
        repository.addEntry(date, entry)

        coVerify { fileRepository.saveFileLocally(path, any()) }
        // The day's rows are swapped in one transaction (a check-in is never inserted alone).
        coVerify { moodDao.deleteMoodsForDates(listOf("2026-01-05")) }
        coVerify { moodDao.insertMoods(match { it.size == 1 }) }
        coVerify(exactly = 0) { moodDao.insertMood(any()) }

        val savedData = json.decodeFromString<DailyMoodDataDto>(capturedContentSlot.captured)
        assertEquals(1, savedData.entries.size)
        assertEquals("09:00", savedData.entries[0].time)
        assertEquals(date.toString(), savedData.date)
        assertTrue(MoodEntryIds.isValid(savedData.entries[0].id))
    }

    @Test
    fun addEntry_AppendsEntry_WhenFileExists() = runTest {
        val date = LocalDate.of(2026, 1, 5)
        val path = "10_Journal/data/health/mood/2026-01-05.json"

        val existingEntry = MoodEntryDto("10:00", 4, "🙂", listOf("Walk"))
        val existingData = DailyMoodDataDto(date.toString(), listOf(existingEntry), MoodSummaryDto(4.0, "🙂"))
        coEvery { fileRepository.readFile(path) } returns json.encodeToString(existingData)

        val capturedContentSlot = slot<String>()
        coEvery { fileRepository.saveFileLocally(path, capture(capturedContentSlot)) } just Runs

        val newEntry = MoodEntry("09:00", 3, "😐", listOf("Work"))
        repository.addEntry(date, newEntry)

        val savedData = json.decodeFromString<DailyMoodDataDto>(capturedContentSlot.captured)
        assertEquals(2, savedData.entries.size)
        assertEquals("10:00", savedData.entries[0].time)
        assertEquals("09:00", savedData.entries[1].time)
    }

    @Test
    fun getDailyMood_ReturnsNull_WhenNoEntitiesInRoom() = runTest {
        val date = LocalDate.of(2026, 1, 6)
        every { moodDao.getMood(date.toString()) } returns flowOf(emptyList<MoodEntity>())

        val result = repository.getDailyMood(date).first()
        assertEquals(null, result)
    }

    @Test
    fun getDailyMood_SummaryEmojiFollowsTheDevicesEmojiSet() = runTest {
        val date = LocalDate.of(2026, 1, 7)
        every { moodDao.getMood(date.toString()) } returns flowOf(
            listOf(entity(date, "09:00", 5, "🤩", "#0"), entity(date, "18:00", 4, "🙂", "#1"))
        )

        val emissions = mutableListOf<String?>()
        val collector = launch { repository.getDailyMood(date).take(2).toList().forEach { emissions += it?.summary?.mainEmoji } }
        testScheduler.runCurrent()
        emojiSet.value = MoodEmojiSets.byId("moon")
        collector.join()

        // Average 4.5: the best face of each set, and the stored labels stay what they were.
        assertEquals(listOf("🤩", "🌕"), emissions)
        assertEquals(listOf("🤩", "🙂"), repository.getDailyMood(date).first()!!.entries.map { it.label })
    }

    @Test
    fun addEntry_WritesTheSummaryInTheDevicesEmojiSet() = runTest {
        val date = LocalDate.of(2026, 1, 8)
        val path = "10_Journal/data/health/mood/2026-01-08.json"
        coEvery { fileRepository.readFile(path) } returns null
        val saved = slot<String>()
        coEvery { fileRepository.saveFileLocally(path, capture(saved)) } just Runs
        emojiSet.value = MoodEmojiSets.byId("plants")

        repository.addEntry(date, MoodEntry("09:00", 2, "🍂", emptyList()))

        val data = json.decodeFromString<DailyMoodDataDto>(saved.captured)
        assertEquals("🍂", data.summary?.mainEmoji)
        assertEquals("🍂", data.entries.single().label)
    }

    @Test
    fun `a same-minute check-in is added, never replacing the earlier one`() = runTest {
        repository.addEntry(day, MoodEntry("08:40", 4, "🙂", listOf("Baking", "Cousins", "Library")))
        repository.addEntry(day, MoodEntry("08:40", 5, "Great", emptyList(), note = "short note"))

        val saved = dayFile(day)
        assertEquals(listOf(4, 5), saved.entries.map { it.score })
        assertEquals(listOf("08:40", "08:40"), saved.entries.map { it.time })
        assertEquals(4.5, saved.summary!!.averageScore, 1e-9)
        // Two rows for the day, never merged.
        coVerify { moodDao.insertMoods(match { rows -> rows.size == 2 && rows.map { it.entryKey }.toSet().size == 2 }) }
    }

    @Test
    fun `a write gives the day's entries their ids and swaps the day's rows`() = runTest {
        write(day, dto("08:00", 3), dto("09:00", 4, id = "3fa9c2d1"))
        val rows = slot<List<MoodEntity>>()
        coEvery { moodDao.insertMoods(capture(rows)) } just Runs

        repository.addEntry(day, MoodEntry("12:00", 5, "🤩", emptyList()))

        val saved = dayFile(day)
        assertTrue(saved.entries.all { MoodEntryIds.isValid(it.id) })
        assertEquals("3fa9c2d1", saved.entries[1].id)
        assertEquals(3, saved.entries.map { it.id }.toSet().size)
        assertEquals(MoodRows.of(day, saved.entries), rows.captured)
        coVerifyOrder {
            fileRepository.saveFileLocally(MoodFiles.path(day), any())
            moodDao.deleteMoodsForDates(listOf(day.toString()))
            moodDao.insertMoods(any())
        }
        verify { widgetUpdateManager.triggerUpdate() }
        verify { widgetUpdateManager.scheduleSnapshotUpdate() }
        verify { pushScheduler.requestPush() }
    }

    @Test
    fun `two racing widget taps of the same minute and score write one check-in, and only one counts`() = runTest {
        val tap = MoodEntry("08:40", 4, "Good", emptyList())
        // The first tap holds its read of the day until the second tap is on its way.
        val reads = AtomicInteger()
        val firstReading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { fileRepository.readFile(any()) } coAnswers {
            if (reads.getAndIncrement() == 0) {
                firstReading.complete(Unit)
                release.await()
            }
            files[firstArg()]
        }

        val first = async { repository.addEntryUnlessRepeated(day, tap) }
        firstReading.await()
        val second = async { repository.addEntryUnlessRepeated(day, tap) }
        yield()
        release.complete(Unit)

        assertEquals(1, listOf(first.await(), second.await()).count { it })
        assertEquals(listOf("08:40"), dayFile(day).entries.map { it.time })
        coVerify(exactly = 1) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 1) { pushScheduler.requestPush() }
    }

    @Test
    fun `a widget tap is checked against the day's file as read from disk, to the minute and score`() = runTest {
        // In the file (written with its seconds), not in Room yet.
        write(day, dto("08:40:30", 4, id = "aaaaaaaa"))

        assertFalse(repository.addEntryUnlessRepeated(day, MoodEntry("08:40", 4, "Good", emptyList())))
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }

        // Another score in that minute, or the next minute, is another check-in.
        assertTrue(repository.addEntryUnlessRepeated(day, MoodEntry("08:40", 5, "Great", emptyList())))
        assertTrue(repository.addEntryUnlessRepeated(day, MoodEntry("08:41", 4, "Good", emptyList())))
        assertEquals(listOf(4 to "08:40:30", 5 to "08:40", 4 to "08:41"), dayFile(day).entries.map { it.score to it.time })
    }

    // --- The quick logs' energy (v14, MM4) ---

    @Test
    fun `a quick check-in gives back the entry its day file holds, with its id`() = runTest {
        val first = repository.addQuickCheckIn(day, MoodEntry("21:00", 4, "Good", emptyList()))

        assertTrue(first.written)
        val written = dayFile(day).entries.single()
        assertTrue(MoodEntryIds.isValid(written.id))
        assertEquals(written.id, first.entry.id)
        assertEquals(0, first.entry.position)
        assertNull(first.entry.energy)

        // A repeated tap writes nothing and gives back the check-in already there.
        val again = repository.addQuickCheckIn(day, MoodEntry("21:00", 4, "Good", emptyList()))
        assertFalse(again.written)
        assertEquals(written.id, again.entry.id)
        coVerify(exactly = 1) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `a quick check-in after others gives back its own place`() = runTest {
        write(day, dto("08:00", 2, id = "aaaaaaaa"), dto("12:30", 5, id = "bbbbbbbb", activities = listOf("walk")))

        val checkIn = repository.addQuickCheckIn(day, MoodEntry("21:00", 4, "Good", emptyList()))

        assertEquals(2, checkIn.entry.position)
        assertEquals(dayFile(day).entries[2].id, checkIn.entry.id)
        assertEquals(listOf("aaaaaaaa", "bbbbbbbb"), dayFile(day).entries.take(2).map { it.id })
    }

    @Test
    fun `the energy changes only its check-in's energy, found by its id`() = runTest {
        write(
            day,
            dto("21:00", 4, id = "aaaaaaaa"),
            dto("21:00", 4, id = "bbbbbbbb", activities = listOf("walk"), note = "a line")
        )

        val result = repository.setEnergy(day, MoodEntry("", 4, "", emptyList(), id = "bbbbbbbb"), MoodEnergy.HIGH)

        assertTrue(result is MoodWrite.Done)
        assertEquals("high", (result as MoodWrite.Done).entry.energy)
        val entries = dayFile(day).entries
        assertEquals(dto("21:00", 4, id = "aaaaaaaa"), entries[0])
        assertEquals(dto("21:00", 4, id = "bbbbbbbb", activities = listOf("walk"), note = "a line").copy(energy = "high"), entries[1])
        verify(exactly = 1) { pushScheduler.requestPush() }
    }

    @Test
    fun `the energy keeps the words a fix gave meanwhile`() = runTest {
        // Fixed in the app between the face and the energy: Good, medium, the pick Calm, two words.
        write(day, dto("21:00", 4, id = "bbbbbbbb").copy(energy = "medium", quadrant = "calm", feelings = listOf("cozy", "grateful")))

        repository.setEnergy(day, MoodEntry("", 4, "", emptyList(), id = "bbbbbbbb"), MoodEnergy.LOW)

        val entry = dayFile(day).entries.single()
        assertEquals("low", entry.energy)
        // Good with a low energy is Calm: derived, so no longer written as a pick.
        assertNull(entry.quadrant)
        assertEquals(listOf("cozy", "grateful"), entry.feelings)
    }

    @Test
    fun `an energy it already has writes nothing, and a check-in gone is Changed`() = runTest {
        write(day, dto("21:00", 4, id = "bbbbbbbb").copy(energy = "high"))

        assertTrue(repository.setEnergy(day, MoodEntry("", 4, "", emptyList(), id = "bbbbbbbb"), MoodEnergy.HIGH) is MoodWrite.Done)
        assertEquals(MoodWrite.Changed, repository.setEnergy(day, MoodEntry("", 4, "", emptyList(), id = "cccccccc"), MoodEnergy.LOW))
        // Without an id, a quick log's energy never guesses its check-in.
        assertEquals(MoodWrite.Changed, repository.setEnergy(day, MoodEntry("21:00", 4, "🙂", emptyList()), MoodEnergy.LOW))

        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `a read-only device gives no energy`() = runTest {
        write(day, dto("21:00", 4, id = "bbbbbbbb"))
        VaultWriteGate.readOnly = true

        assertEquals(MoodWrite.ReadOnly, repository.setEnergy(day, MoodEntry("", 4, "", emptyList(), id = "bbbbbbbb"), MoodEnergy.LOW))
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
    }

    // --- Fixing, deleting, bringing back ---

    @Test
    fun `an update reads the disk first and keeps a check-in the widget added meanwhile`() = runTest {
        write(day, dto("08:00", 3, label = "😐", id = "aaaaaaaa"))
        val onScreen = shown(day).single()
        // The widget logs a check-in after the tab last read Room.
        repository.addEntry(day, MoodEntry("12:00", 5, "Great", emptyList()))

        val result = repository.updateEntry(day, onScreen, score = 4, activities = listOf("Library"), note = "a walk")

        val done = result as MoodWrite.Done
        assertEquals(4, done.entry.score)
        assertEquals("aaaaaaaa", done.entry.id)
        assertEquals("08:00", done.entry.time)
        assertEquals(0, done.entry.position)
        val saved = dayFile(day)
        assertEquals(listOf(4, 5), saved.entries.map { it.score })
        assertEquals(listOf("Library"), saved.entries[0].activities)
        assertEquals("a walk", saved.entries[0].note)
        // A new score takes its face; the time and the id stay.
        assertEquals("🙂", saved.entries[0].label)
        assertEquals(4.5, saved.summary!!.averageScore, 1e-9)
    }

    @Test
    fun `an update keeps the stored label when the score is the same`() = runTest {
        write(day, dto("08:00", 4, label = "Good", id = "aaaaaaaa"))

        val result = repository.updateEntry(day, shown(day).single(), score = 4, activities = listOf("Baking"), note = null)

        assertEquals("Good", (result as MoodWrite.Done).entry.label)
        assertEquals("Good", dayFile(day).entries.single().label)
        // Nothing changed (a blank note is no note): Done, and no write.
        val again = repository.updateEntry(day, shown(day).single(), score = 4, activities = listOf("Baking"), note = "  ")
        assertTrue(again is MoodWrite.Done)
        coVerify(exactly = 1) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 1) { pushScheduler.requestPush() }
    }

    @Test
    fun `deleting the day's last check-in writes no entries and no summary, and clears its rows`() = runTest {
        write(day, dto("08:00", 2, id = "aaaaaaaa"))

        val result = repository.deleteEntry(day, shown(day).single())

        val gone = (result as MoodWrite.Done).entry
        assertEquals("aaaaaaaa", gone.id)
        assertEquals(0, gone.position)
        val file = json.parseToJsonElement(files.getValue(MoodFiles.path(day))).jsonObject
        assertEquals(setOf("date", "entries"), file.keys)
        assertEquals(0, file.getValue("entries").jsonArray.size)
        coVerify { moodDao.deleteMoodsForDates(listOf(day.toString())) }
        coVerify(exactly = 0) { moodDao.insertMoods(any()) }
        verify { pushScheduler.requestPush() }
    }

    @Test
    fun `delete then restore gives back the same entry with its id, in its place`() = runTest {
        // Written before 13.5: no ids yet.
        write(day, dto("08:00", 3), dto("12:00", 4), dto("18:00", 5))

        val deleted = (repository.deleteEntry(day, shown(day)[1]) as MoodWrite.Done).entry

        assertEquals(1, deleted.position)
        assertTrue(MoodEntryIds.isValid(deleted.id))
        val afterDelete = dayFile(day)
        assertEquals(listOf("08:00", "18:00"), afterDelete.entries.map { it.time })
        // The day's other check-ins got their ids on the way.
        assertTrue(afterDelete.entries.all { MoodEntryIds.isValid(it.id) })

        val restored = (repository.restoreEntry(day, deleted) as MoodWrite.Done).entry

        assertEquals(deleted.id, restored.id)
        assertEquals(1, restored.position)
        val back = dayFile(day)
        assertEquals(listOf("08:00", "12:00", "18:00"), back.entries.map { it.time })
        assertEquals(deleted.id, back.entries[1].id)
        // A second Undo changes nothing.
        assertTrue(repository.restoreEntry(day, deleted) is MoodWrite.Done)
        assertEquals(back, dayFile(day))
        coVerify(exactly = 2) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `undo writes deleted check-ins back exactly as their file held them`() = runTest {
        // Written by hand: a time the ISO parse rejects (Room shows it as noon), one with seconds, a blank tag.
        write(day, dto("8:40", 3, id = "aaaaaaaa"), dto("09:15:30", 4, id = "bbbbbbbb", activities = listOf("Choir", " ")))
        val before = dayFile(day).entries

        val first = (repository.deleteEntry(day, shown(day)[0]) as MoodWrite.Done).entry
        val second = (repository.deleteEntry(day, shown(day)[0]) as MoodWrite.Done).entry
        // The tab's Undo: the last delete first.
        assertTrue(repository.restoreEntry(day, second) is MoodWrite.Done)
        assertTrue(repository.restoreEntry(day, first) is MoodWrite.Done)

        assertEquals(before, dayFile(day).entries)
    }

    @Test
    fun `a check-in no longer in its file is not edited`() = runTest {
        write(day, dto("08:00", 3, id = "aaaaaaaa"))
        val onScreen = shown(day).single()
        // A sync brought another version of the day.
        write(day, dto("09:00", 4, id = "bbbbbbbb"))

        assertEquals(MoodWrite.Changed, repository.updateEntry(day, onScreen, 5, emptyList(), null))
        assertEquals(MoodWrite.Changed, repository.deleteEntry(day, onScreen))
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }

        // An unreadable day file is a failure, and it stays where it is.
        files[MoodFiles.path(day)] = "{ not json"
        assertEquals(MoodWrite.Failed, repository.deleteEntry(day, onScreen))
        assertEquals(MoodWrite.Failed, repository.updateEntry(day, onScreen, 5, emptyList(), null))
        verify(exactly = 0) { fileRepository.moveAsideCorrupt(any()) }
        assertEquals("{ not json", files[MoodFiles.path(day)])
    }

    @Test
    fun `a read-only device edits and deletes nothing`() = runTest {
        write(day, dto("08:00", 3, id = "aaaaaaaa"))
        val onScreen = shown(day).single()
        VaultWriteGate.readOnly = true

        assertEquals(MoodWrite.ReadOnly, repository.updateEntry(day, onScreen, 5, emptyList(), null))
        assertEquals(MoodWrite.ReadOnly, repository.deleteEntry(day, onScreen))
        assertEquals(MoodWrite.ReadOnly, repository.restoreEntry(day, onScreen.copy(id = "bbbbbbbb")))

        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
        coVerify(exactly = 0) { moodDao.deleteMoodsForDates(any()) }
        verify(exactly = 0) { pushScheduler.requestPush() }
    }

    // --- The scan ---

    @Test
    fun `the scan writes nothing while the files are unchanged`() = runTest {
        val dir = moodFolder()
        val today = LocalDate.now()
        File(dir, "2020-03-14.json").writeText(encode(LocalDate.of(2020, 3, 14), dto("08:00", 3), dto("08:00", 4)))
        File(dir, "$today.json").writeText(encode(today, dto("09:00", 5, id = "aaaaaaaa")))
        val table = mutableListOf<MoodEntity>()
        coEvery { moodDao.insertMoods(any()) } answers { table += firstArg<List<MoodEntity>>() }
        coEvery { moodDao.getAllMoodsOnce() } answers { table.toList() }

        repository.syncWithFileSystem()
        assertEquals(3, table.size)
        // Today's rows changed: the widgets follow at once.
        verify(exactly = 1) { widgetUpdateManager.triggerUpdate() }

        repository.syncWithFileSystem()
        coVerify(exactly = 1) { moodDao.insertMoods(any()) }
        coVerify(exactly = 1) { moodDao.deleteMoodsForDates(any()) }
        verify(exactly = 1) { widgetUpdateManager.triggerUpdate() }
    }

    @Test
    fun `the scan skips config json and other non-date files`() = runTest {
        val dir = moodFolder()
        val legacy = """{"date": "2026-11-29", "entries": [{"time": "08:00", "score": 1, "label": "x"}]}"""
        File(dir, "config.json").writeText(legacy)
        File(dir, "2026-11-29.json.corrupt-1764400000000").writeText(legacy)
        File(dir, "2026-02-30.json").writeText(legacy)
        File(dir, "copies").mkdirs()
        File(dir, "copies/2026-11-29.json").writeText(legacy)
        File(dir, "2026-11-29.json").writeText(encode(day, dto("09:00", 5)))
        val rows = slot<List<MoodEntity>>()
        coEvery { moodDao.insertMoods(capture(rows)) } just Runs
        coEvery { moodDao.getAllMoodsOnce() } returns emptyList()

        repository.syncWithFileSystem()

        assertEquals(listOf(5), rows.captured.map { it.score })
        // Skipped, never deleted.
        assertTrue(File(dir, "config.json").exists())
    }

    @Test
    fun `the scan names a day by its file`() = runTest {
        val dir = moodFolder()
        // A copy made by hand keeps its source's date field; a file may have none.
        File(dir, "2026-11-28.json").writeText(encode(LocalDate.of(2026, 11, 20), dto("08:00", 2)))
        File(dir, "2026-11-29.json").writeText("""{"entries": [{"time": "09:00", "score": 4, "label": "🙂"}]}""")
        // A day whose last check-in was deleted elsewhere: its rows go.
        File(dir, "2026-11-27.json").writeText("""{"date": "2026-11-27", "entries": []}""")
        val rows = slot<List<MoodEntity>>()
        coEvery { moodDao.insertMoods(capture(rows)) } just Runs
        coEvery { moodDao.getAllMoodsOnce() } returns listOf(
            entity(LocalDate.of(2026, 11, 27), "10:00", 3, "😐", "#0")
        )

        repository.syncWithFileSystem()

        assertEquals(setOf("2026-11-28", "2026-11-29"), rows.captured.map { it.date }.toSet())
        coVerify { moodDao.deleteMoodsForDates(match { it.toSet() == setOf("2026-11-27", "2026-11-28", "2026-11-29") }) }
    }

    @Test
    fun `a day whose file is gone loses its rows, the other days untouched`() = runTest {
        val dir = moodFolder()
        val kept = LocalDate.of(2026, 11, 28)
        // The desktop renamed a misdated 2026-11-25.json to 2026-11-26.json.
        File(dir, "$kept.json").writeText(encode(kept, dto("08:00", 3, id = "aaaaaaaa")))
        File(dir, "2026-11-26.json").writeText(encode(LocalDate.of(2026, 11, 26), dto("09:00", 4, id = "bbbbbbbb")))
        val table = (
            MoodRows.of(kept, listOf(dto("08:00", 3, id = "aaaaaaaa"))) +
                MoodRows.of(LocalDate.of(2026, 11, 25), listOf(dto("09:00", 4, id = "bbbbbbbb")))
            ).toMutableList()
        coEvery { moodDao.getAllMoodsOnce() } answers { table.toList() }
        coEvery { moodDao.deleteMoodsForDates(any()) } answers {
            val dates = firstArg<List<String>>().toSet()
            table.removeAll { it.date in dates }
        }
        coEvery { moodDao.insertMoods(any()) } answers { table += firstArg<List<MoodEntity>>() }

        repository.syncWithFileSystem()

        coVerify(exactly = 1) { moodDao.deleteMoodsForDates(match { it.toSet() == setOf("2026-11-25", "2026-11-26") }) }
        assertEquals(setOf("2026-11-26", "2026-11-28"), table.map { it.date }.toSet())
        assertEquals(2, table.size)

        // Nothing left to do: the next scan writes nothing.
        repository.syncWithFileSystem()
        coVerify(exactly = 1) { moodDao.deleteMoodsForDates(any()) }
        coVerify(exactly = 1) { moodDao.insertMoods(any()) }
    }

    @Test
    fun `a day missing while a pull's rebase is under way keeps its rows`() = runTest {
        val dir = moodFolder()
        val kept = LocalDate.of(2026, 11, 28)
        File(dir, "$kept.json").writeText(encode(kept, dto("08:00", 3, id = "aaaaaaaa")))
        coEvery { moodDao.getAllMoodsOnce() } returns
            MoodRows.of(kept, listOf(dto("08:00", 3, id = "aaaaaaaa"))) +
            MoodRows.of(LocalDate.of(2026, 11, 27), listOf(dto("21:00", 4, id = "cccccccc")))
        // The rewound tree lacks the day only an unpushed commit holds.
        val rebase = File(folder.root, "rebase-merge").apply { mkdirs() }
        every { fileRepository.getLocalFile(".git/rebase-merge") } returns rebase
        every { fileRepository.getLocalFile(".git/rebase-apply") } returns File(folder.root, "no-rebase-apply")

        repository.syncWithFileSystem()
        coVerify(exactly = 0) { moodDao.deleteMoodsForDates(any()) }

        // The rebase done (the day back, or gone for good): the next scan clears what really went.
        rebase.delete()
        repository.syncWithFileSystem()
        coVerify(exactly = 1) { moodDao.deleteMoodsForDates(listOf("2026-11-27")) }
    }

    @Test
    fun `a day whose file is blank or unreadable keeps its rows`() = runTest {
        val dir = moodFolder()
        File(dir, "2026-11-28.json").writeText(encode(LocalDate.of(2026, 11, 28), dto("08:00", 3)))
        File(dir, "2026-11-26.json").writeText("   ")
        File(dir, "2026-11-27.json").writeText("{ not json")
        coEvery { moodDao.getAllMoodsOnce() } returns listOf(
            entity(LocalDate.of(2026, 11, 26), "10:00", 3, "😐", "#0"),
            entity(LocalDate.of(2026, 11, 27), "11:00", 4, "🙂", "#0")
        )

        repository.syncWithFileSystem()

        // Only the day that read is written; the two others keep their rows.
        coVerify(exactly = 1) { moodDao.deleteMoodsForDates(listOf("2026-11-28")) }
        coVerify(exactly = 0) { moodDao.deleteMoodsForDates(match { "2026-11-26" in it || "2026-11-27" in it }) }
    }

    @Test
    fun `an empty or missing folder deletes nothing`() = runTest {
        coEvery { moodDao.getAllMoodsOnce() } returns listOf(entity(LocalDate.of(2026, 11, 26), "10:00", 3, "😐", "#0"))

        // No folder.
        every { fileRepository.getLocalFile(MoodFiles.DIR) } returns File(folder.root, "missing")
        repository.syncWithFileSystem()
        // An empty one.
        moodFolder()
        repository.syncWithFileSystem()
        // One whose only day file doesn't read.
        File(folder.root, "mood/2026-11-26.json").writeText("{ not json")
        repository.syncWithFileSystem()

        coVerify(exactly = 0) { moodDao.deleteMoodsForDates(any()) }
        coVerify(exactly = 0) { moodDao.insertMoods(any()) }
    }

    @Test
    fun `an older file without ids reads, and an older reader reads a new file`() = runTest {
        val dir = moodFolder()
        File(dir, "2026-11-29.json").writeText(
            """{"date": "2026-11-29", "entries": [
                {"time": "08:40", "score": 4, "label": "🙂", "activities": ["Baking", "Cousins"]},
                {"time": "08:40", "score": 5, "label": "Great", "note": "short note", "a_field_of_its_own": 1}
            ], "summary": {"averageScore": 4.5, "mainEmoji": "🤩"}}"""
        )
        val rows = slot<List<MoodEntity>>()
        coEvery { moodDao.insertMoods(capture(rows)) } just Runs

        repository.syncWithFileSystem()

        assertEquals(listOf("#0", "#1"), rows.captured.map { it.entryKey })
        assertEquals(listOf(null, null), rows.captured.map { it.entryId })
        assertEquals(listOf("Baking", "Cousins"), MoodRows.tagsOf(rows.captured[0]))
        assertEquals("", MoodRows.toEntry(rows.captured[0]).id)

        // An older app's reader (no id, unknown keys ignored) reads what this version writes.
        val other = LocalDate.of(2026, 11, 30)
        repository.addEntry(other, MoodEntry("08:40", 4, "🙂", listOf("Baking")))
        val older = olderJson.decodeFromString(OlderDay.serializer(), files.getValue(MoodFiles.path(other)))
        assertEquals(listOf(OlderEntry("08:40", 4, "🙂", listOf("Baking"))), older.entries)
        // An emptied day too.
        repository.deleteEntry(other, shown(other).single())
        assertEquals(emptyList<OlderEntry>(), olderJson.decodeFromString(OlderDay.serializer(), files.getValue(MoodFiles.path(other))).entries)
    }

    @Test
    fun `the first scan marks the table scanned, whatever its outcome`() = runTest {
        // No folder.
        every { fileRepository.getLocalFile(MoodFiles.DIR) } returns File(folder.root, "missing")
        assertFalse(repository.scanned.value)
        repository.syncWithFileSystem()
        assertTrue(repository.scanned.value)

        // A file that doesn't parse.
        val dir = moodFolder()
        File(dir, "2026-11-29.json").writeText("{ not json")
        val unreadable = newRepository()
        unreadable.syncWithFileSystem()
        assertTrue(unreadable.scanned.value)
        coVerify(exactly = 0) { moodDao.insertMoods(any()) }

        // A full scan.
        File(dir, "2026-11-28.json").writeText(encode(LocalDate.of(2026, 11, 28), dto("08:00", 3)))
        val full = newRepository()
        full.syncWithFileSystem()
        assertTrue(full.scanned.value)
        coVerify(exactly = 1) { moodDao.insertMoods(any()) }

        // A scan whose database read fails.
        coEvery { moodDao.getAllMoodsOnce() } throws IllegalStateException("closed")
        val failing = newRepository()
        val failure = runCatching { failing.syncWithFileSystem() }.exceptionOrNull()
        assertTrue("$failure", failure is IllegalStateException)
        assertTrue(failing.scanned.value)
    }

    // --- The Mood Meter (v14, MM1) ---

    @Test
    fun `a check-in writes its Mood Meter part, and one without it is written as before`() = runTest {
        repository.addEntry(day, MoodEntry("08:40", 3, "😐", listOf("Work"), energy = "high", quadrant = "tense", feelings = listOf("anxious", "worried")))
        repository.addEntry(day, MoodEntry("09:10", 4, "🙂", listOf("Walk")))

        val entries = dayFile(day).entries
        assertEquals("high", entries[0].energy)
        assertEquals("tense", entries[0].quadrant)
        assertEquals(listOf("anxious", "worried"), entries[0].feelings)
        // The one without it adds no key: its day file reads as it did before v14.
        val second = Json.parseToJsonElement(files.getValue(MoodFiles.path(day))).jsonObject.getValue("entries").jsonArray[1].jsonObject
        assertEquals(setOf("time", "score", "label", "activities", "id"), second.keys)
        // Room's rows carry it.
        coVerify { moodDao.insertMoods(match { rows -> rows.any { it.energy == "high" && it.quadrant == "tense" && MoodRows.feelingsOf(it) == listOf("anxious", "worried") } }) }
    }

    @Test
    fun `a fix keeps the Mood Meter part unless it is given, never a quadrant the new face derives`() = runTest {
        write(day, dto("08:00", 3, id = "aaaaaaaa").copy(energy = "high", quadrant = "tense", feelings = listOf("anxious")))

        // The tags only: the part stays as written.
        assertTrue(repository.updateEntry(day, shown(day)[0], 3, listOf("Work"), null) is MoodWrite.Done)
        with(dayFile(day).entries.single()) {
            assertEquals("high", energy)
            assertEquals("tense", quadrant)
            assertEquals(listOf("anxious"), feelings)
        }

        // The face: 2 with a high energy derives tense, so the pick isn't kept; the rest stays.
        assertTrue(repository.updateEntry(day, shown(day)[0], 2, listOf("Work"), null) is MoodWrite.Done)
        with(dayFile(day).entries.single()) {
            assertEquals("high", energy)
            assertNull(quadrant)
            assertEquals(listOf("anxious"), feelings)
        }

        // Given: written, and a face on a side writes no pick.
        val choice = MoodMeterChoice(MoodEnergy.HIGH, MoodQuadrant.TENSE, listOf("stressed"))
        assertTrue(repository.updateEntry(day, shown(day)[0], 2, listOf("Work"), null, choice) is MoodWrite.Done)
        with(dayFile(day).entries.single()) {
            assertEquals("high", energy)
            assertNull(quadrant)
            assertEquals(listOf("stressed"), feelings)
        }

        // The same choice again writes nothing.
        assertTrue(repository.updateEntry(day, shown(day)[0], 2, listOf("Work"), null, choice) is MoodWrite.Done)
        coVerify(exactly = 3) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `undo writes the Mood Meter part back exactly as the file held it`() = runTest {
        write(
            day,
            dto("08:00", 3, id = "aaaaaaaa").copy(energy = " High", quadrant = "zesty", feelings = listOf("anxious", " ")),
            dto("09:00", 4, id = "bbbbbbbb")
        )
        val before = dayFile(day).entries

        val deleted = (repository.deleteEntry(day, shown(day)[0]) as MoodWrite.Done).entry
        assertTrue(repository.restoreEntry(day, deleted) is MoodWrite.Done)

        assertEquals(before, dayFile(day).entries)
    }

    @Test
    fun `the scan brings the Mood Meter part into Room and writes nothing while it is unchanged`() = runTest {
        val dir = moodFolder()
        val date = LocalDate.of(2026, 12, 12)
        val file = File(dir, "$date.json")
        file.writeText(encode(date, dto("08:00", 3, id = "aaaaaaaa").copy(energy = "low", quadrant = "calm", feelings = listOf("cozy"))))
        val table = mutableListOf<MoodEntity>()
        coEvery { moodDao.insertMoods(any()) } answers { table += firstArg<List<MoodEntity>>() }
        coEvery { moodDao.deleteMoodsForDates(any()) } answers { val dates = firstArg<List<String>>(); table.removeAll { it.date in dates } }
        coEvery { moodDao.getAllMoodsOnce() } answers { table.toList() }

        repository.syncWithFileSystem()
        assertEquals("low", table.single().energy)
        assertEquals("calm", table.single().quadrant)
        assertEquals(listOf("cozy"), MoodRows.toEntry(table.single()).feelings)

        repository.syncWithFileSystem()
        coVerify(exactly = 1) { moodDao.insertMoods(any()) }

        // A change of the part alone, made on the desktop, is a change.
        file.writeText(encode(date, dto("08:00", 3, id = "aaaaaaaa").copy(energy = "high", quadrant = "charged", feelings = listOf("excited"))))
        repository.syncWithFileSystem()
        coVerify(exactly = 2) { moodDao.insertMoods(any()) }
        assertEquals("high", table.single().energy)
        assertEquals(listOf("excited"), MoodRows.feelingsOf(table.single()))
    }

    @Test
    fun `an older version still reads a check-in with its Mood Meter part`() = runTest {
        repository.addEntry(day, MoodEntry("08:40", 2, "🙁", listOf("Work"), energy = "high", feelings = listOf("stressed")))

        val older = olderJson.decodeFromString(OlderDay.serializer(), files.getValue(MoodFiles.path(day)))

        assertEquals(listOf(OlderEntry("08:40", 2, "🙁", listOf("Work"))), older.entries)
    }

    // --- Compatibility (v14, MM7) ---

    /**
     * A day as the phone may find it: a check-in with its Mood Meter part, one from before v14, one with a
     * key and a word this version doesn't know (a later version, a desktop edit), one with an energy only,
     * and one with a part but no id (typed on the desktop).
     */
    private fun meterDay() = listOf(
        dto("08:00", 3, id = "aaaaaaaa").copy(energy = "medium", quadrant = "calm", feelings = listOf("cozy", "grateful")),
        dto("09:00", 2, "🙁", id = "bbbbbbbb", activities = listOf("Work")),
        dto("10:00", 5, "🤩", id = "cccccccc").copy(energy = " High", quadrant = "zesty", feelings = listOf("proud", "not-a-word", " ")),
        dto("11:00", 3, id = "dddddddd").copy(energy = "low"),
        dto("12:00", 4).copy(energy = "low", feelings = listOf("relaxed"))
    )

    @Test
    fun `a null written for a list reads as empty, so the day stays readable`() = runTest {
        // A desktop tool wrote null for a list: before MM7's review the whole day failed to read, so every
        // fix failed and the next quick log moved the day aside.
        val day = LocalDate.of(2026, 12, 10)
        files[MoodFiles.path(day)] = """
            {"date": "2026-12-10", "entries": [
              {"time": "08:00", "score": 4, "label": "🙂", "activities": null, "id": "aaaaaaaa", "feelings": null},
              {"time": "09:00", "score": 3, "label": "😐", "id": "bbbbbbbb", "energy": "low"}
            ]}
        """.trimIndent()

        val result = repository.deleteEntry(day, MoodEntry("09:00", 3, "😐", emptyList(), id = "bbbbbbbb"))

        assertTrue(result is MoodWrite.Done)
        val left = dayFile(day).entries.single()
        assertEquals("aaaaaaaa", left.id)
        assertEquals(emptyList<String>(), left.activities)
        assertEquals(emptyList<String>(), left.feelings)
    }

    @Test
    fun `every rewrite of a day keeps the other check-ins' Mood Meter part as written`() = runTest {
        write(day, *meterDay().toTypedArray())
        val before = meterDay()
        // The day's check-ins but the changed ones, as the file holds them; the desktop's one without its new id.
        fun others(vararg changed: String) = dayFile(day).entries
            .filter { it.id !in changed }
            .map { if (it.time == "12:00") it.copy(id = null) else it }
        fun expected(vararg changed: String) = before.filter { it.id !in changed }

        // A fix of one check-in's tags.
        assertTrue(repository.updateEntry(day, shown(day)[1], 2, listOf("Walk"), null) is MoodWrite.Done)
        assertEquals(expected("bbbbbbbb"), others("bbbbbbbb"))
        // The check-in from before v14 still writes no Mood Meter key, and the desktop's got its id.
        val written = Json.parseToJsonElement(files.getValue(MoodFiles.path(day))).jsonObject.getValue("entries").jsonArray
        assertEquals(setOf("time", "score", "label", "activities", "id"), written[1].jsonObject.keys)
        assertTrue(MoodEntryIds.isValid(dayFile(day).entries[4].id))

        // A quick log's energy on the check-in from before v14.
        assertTrue(repository.setEnergy(day, shown(day)[1], MoodEnergy.HIGH) is MoodWrite.Done)
        assertEquals(expected("bbbbbbbb"), others("bbbbbbbb"))

        // A delete and its undo: the day comes back exactly as it was.
        val snapshot = dayFile(day).entries
        val deleted = (repository.deleteEntry(day, shown(day)[3]) as MoodWrite.Done).entry
        assertEquals(expected("bbbbbbbb", "dddddddd"), others("bbbbbbbb", "dddddddd"))
        assertTrue(repository.restoreEntry(day, deleted) is MoodWrite.Done)
        assertEquals(snapshot, dayFile(day).entries)

        // A new check-in, from the sheet and from a quick log.
        repository.addEntry(day, MoodEntry("13:00", 4, "🙂", emptyList()))
        repository.addQuickCheckIn(day, MoodEntry("14:00", 1, "😫", emptyList()))
        assertEquals(snapshot, dayFile(day).entries.take(5))
    }

    private fun entity(date: LocalDate, time: String, score: Int, label: String, key: String) = MoodEntity(
        timestamp = java.time.LocalDateTime.of(date, java.time.LocalTime.parse(time))
            .toEpochSecond(java.time.ZoneOffset.UTC) * 1000,
        date = date.toString(),
        time = time,
        score = score,
        label = label,
        activities = "",
        note = null,
        entryKey = key
    )

    /** An app version from before ids: its own day file shape, the same lenient reader. */
    @Serializable
    private data class OlderEntry(val time: String, val score: Int, val label: String, val activities: List<String> = emptyList(), val note: String? = null)

    @Serializable
    private data class OlderSummary(val averageScore: Double, val mainEmoji: String)

    @Serializable
    private data class OlderDay(val date: String = "", val entries: List<OlderEntry> = emptyList(), val summary: OlderSummary? = null)

    private val olderJson = Json { ignoreUnknownKeys = true; isLenient = true }
}
