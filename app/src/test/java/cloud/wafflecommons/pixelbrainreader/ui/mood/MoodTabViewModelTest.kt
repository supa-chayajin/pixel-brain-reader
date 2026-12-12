package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.lifecycle.SavedStateHandle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncOrchestrator
import cloud.wafflecommons.pixelbrainreader.data.sync.SyncState
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** The Mood tab's ViewModel (13.5, MD1–MD9, defaults 9–16). */
@OptIn(ExperimentalCoroutinesApi::class)
class MoodTabViewModelTest {

    private val today: LocalDate = LocalDate.of(2026, 11, 25) // a Wednesday

    private val testDispatcher = StandardTestDispatcher()
    private val rows = MutableStateFlow<List<MoodEntity>>(emptyList())
    private val scanned = MutableStateFlow(true)
    private val tags = MutableStateFlow(
        listOf(MoodTag("Baking", null, "activities"), MoodTag("Cousins", null, "people"), MoodTag("Library", null, "places"))
    )
    private val aliases = MutableStateFlow(mapOf("Bakery" to "Baking"))
    private val days = MutableStateFlow(today)

    private val repository: MoodRepository = mockk(relaxed = true)
    private val tagRepository: MoodTagRepository = mockk(relaxed = true)
    private val preferences: GamificationPreferences = mockk()
    private val sync: SyncOrchestrator = mockk(relaxed = true)
    private val clock: AppClock = mockk()
    private var viewModel: MoodTabViewModel? = null

    /** Each ViewModel's saved state, as the NavHost gives it. */
    private val handles = HashMap<MoodTabViewModel, SavedStateHandle>()

    // Three check-ins of today, in file order.
    private val a = entry("08:00", 3, "aaaa0001", "Baking")
    private val b = entry("12:00", 4, "bbbb0002", "Cousins")
    private val c = entry("18:00", 5, "cccc0003", "Library")

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        VaultWriteGate.readOnly = false
        every { repository.getMoodFlow() } returns rows
        every { repository.scanned } returns scanned
        every { tagRepository.tags } returns tags
        every { tagRepository.aliases } returns aliases
        every { preferences.moodEmojiSetFlow } returns flowOf(MoodEmojiSets.CLASSIC)
        every { preferences.moodScoreWordsFlow } returns flowOf(MoodScoreWords.DEFAULT)
        every { sync.syncState } returns MutableStateFlow(SyncState.Idle)
        every { clock.today } returns days
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait(testDispatcher.scheduler)
        Dispatchers.resetMain()
        VaultWriteGate.readOnly = false
    }

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) =
        MoodTabViewModel(repository, tagRepository, preferences, sync, clock, saved).also {
            viewModel = it
            handles[it] = saved
        }

    /**
     * The system killed the process: the old ViewModel is gone, and the NavHost hands the tab's new
     * one a handle rebuilt from what the old one saved.
     */
    private fun TestScope.afterProcessDeath(old: MoodTabViewModel): MoodTabViewModel {
        // The saved state follows each choice on the main thread.
        advanceUntilIdle()
        old.cancelAndAwait(testDispatcher.scheduler)
        val saved = handles.getValue(old)
        return viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
    }

    private fun entry(time: String, score: Int, id: String?, vararg tags: String) =
        MoodEntryDto(time, score, "x", tags.toList(), null, id)

    /** The rows as the DAO gives them: newest first, the later of two same-minute check-ins first. */
    private fun dao(vararg byDay: Pair<LocalDate, List<MoodEntryDto>>): List<MoodEntity> =
        byDay.flatMap { (date, entries) -> MoodRows.of(date, entries) }
            .sortedWith(compareByDescending<MoodEntity> { it.timestamp }.thenByDescending { it.position })

    /** Keeps the page subscribed, as the screen does. */
    private fun TestScope.watch(vm: MoodTabViewModel) {
        backgroundScope.launch { vm.state.collect { } }
    }

    /**
     * Every line the tab sends, received the moment it is sent: advanceUntilIdle() never runs the
     * backgroundScope's tasks once no foreground one is left, so a collector on the test dispatcher
     * would hear a line only when some later foreground task happened to run after it.
     */
    private fun TestScope.messagesOf(vm: MoodTabViewModel): MutableList<MoodMessage> {
        val messages = mutableListOf<MoodMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.collect { messages += it } }
        return messages
    }

    /** Waits on a real thread: the state is built on Dispatchers.Default. */
    private suspend fun MoodTabViewModel.awaitState(predicate: (MoodTabState) -> Boolean): MoodTabState =
        withContext(Dispatchers.Default) { withTimeout(5_000) { state.first { predicate(it) } } }

    @Test
    fun `today stays chosen across midnight, a past day stays chosen`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a))
        val vm = viewModel()
        watch(vm)
        assertEquals(today, vm.awaitState { !it.loading }.selected)

        days.value = today.plusDays(1)
        assertEquals(today.plusDays(1), vm.awaitState { it.today == today.plusDays(1) }.selected)

        vm.select(today)
        assertEquals(today, vm.awaitState { it.selected == today }.selected)
        days.value = today.plusDays(2)
        assertEquals(today, vm.awaitState { it.today == today.plusDays(2) }.selected)
    }

    @Test
    fun `an empty table before the first scan is loading, after it no check-in`() = runTest(testDispatcher) {
        scanned.value = false
        val vm = viewModel()
        watch(vm)
        // The book in the state says the rows were read: still loading, never "no check-in".
        assertTrue(vm.awaitState { it.book.tags.isNotEmpty() }.loading)

        scanned.value = true
        val read = vm.awaitState { !it.loading }
        assertNull(read.day)
        assertTrue(read.entries.isEmpty())
        assertEquals("No check-in yet today", MoodText.noCheckIn(read.selected, read.today))
    }

    @Test
    fun `the pill counts today's check-ins and averages them`() = runTest(testDispatcher) {
        rows.value = dao(
            today to listOf(entry("08:00", 4, "p0000001"), entry("13:00", 5, "p0000002")),
            today.minusDays(1) to listOf(entry("09:00", 1, "p0000003"))
        )
        val vm = viewModel()
        watch(vm)
        val state = vm.awaitState { !it.loading }
        val day = state.todayDay!!

        assertEquals(2, day.count)
        assertEquals(4.5, day.average, 1e-9)
        assertEquals("2 today · 4.5", MoodText.pill(day.count, day.average))
        // Newest first.
        assertEquals(listOf("13:00", "08:00"), state.entries.map { it.time })
    }

    @Test
    fun `a swipe to another week chooses the same weekday, never a future day`() = runTest(testDispatcher) {
        rows.value = dao(LocalDate.of(2026, 10, 14) to listOf(entry("09:00", 3, "w0000001")), today to listOf(entry("09:00", 4, "w0000002")))
        val vm = viewModel()
        watch(vm)
        val state = vm.awaitState { !it.loading && it.firstDay != null }
        val thisWeek = MoodCalendarMath.pageOf(today, state.firstDay, today)

        vm.showWeek(thisWeek - 1)
        assertEquals(LocalDate.of(2026, 11, 18), vm.awaitState { it.selected != today }.selected)

        vm.select(LocalDate.of(2026, 11, 22))
        vm.awaitState { it.selected == LocalDate.of(2026, 11, 22) }
        vm.showWeek(thisWeek)
        // Sunday 29 hasn't come yet: today.
        assertEquals(today, vm.awaitState { it.selected == today }.selected)

        vm.select(today.plusDays(1))
        advanceUntilIdle()
        assertEquals(today, vm.awaitState { true }.selected)
    }

    @Test
    fun `a delete leaves the row at once and offers Undo, which restores the same entry`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        val shownB = vm.awaitState { it.entries.size == 3 }.entries.first { it.id == "bbbb0002" }
        assertEquals(1, shownB.position)
        coEvery { repository.deleteEntry(today, shownB) } returns MoodWrite.Done(shownB)
        coEvery { repository.restoreEntry(any(), any()) } returns MoodWrite.Done(shownB)

        vm.delete(today, shownB)
        // The row leaves before Room says anything.
        val after = vm.awaitState { it.entries.size == 2 }
        assertTrue(after.entries.none { it.id == "bbbb0002" })
        advanceUntilIdle()
        val message = messages.single()
        assertEquals("Check-in deleted", message.text)
        val undo = message.undo as MoodUndo.Restore
        assertEquals(listOf(today to shownB), undo.items)

        // Room reads the file back without it, then Undo writes back the same entry, its id, its place.
        rows.value = dao(today to listOf(a, c))
        vm.awaitState { it.todayDay?.count == 2 }
        vm.undo(undo)
        advanceUntilIdle()
        coVerify { repository.restoreEntry(today, match { it.id == "bbbb0002" && it.position == 1 && it.score == 4 }) }
        rows.value = dao(today to listOf(a, b, c))
        assertEquals(3, vm.awaitState { it.entries.size == 3 }.entries.size)
    }

    @Test
    fun `two deletes in a row offer one Undo that brings both back, the last one first`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        val shown = vm.awaitState { it.entries.size == 3 }.entries
        val shownB = shown.first { it.id == "bbbb0002" }
        val shownC = shown.first { it.id == "cccc0003" }
        // C as the file holds it once B is gone: [A, C], position 1.
        val gone = shownC.copy(position = 1)
        coEvery { repository.deleteEntry(today, shownB) } returns MoodWrite.Done(shownB)
        coEvery { repository.deleteEntry(today, shownC) } returns MoodWrite.Done(gone)
        coEvery { repository.restoreEntry(any(), any()) } returns MoodWrite.Done(shownB)

        vm.delete(today, shownB)
        advanceUntilIdle()
        vm.delete(today, shownC)
        advanceUntilIdle()

        assertEquals(listOf("Check-in deleted", "2 check-ins deleted"), messages.map { it.text })
        val undo = messages.last().undo as MoodUndo.Restore
        assertEquals(listOf(today to shownB, today to gone), undo.items)
        vm.undo(undo)
        advanceUntilIdle()
        // C goes back to position 1 of [A], then B to position 1 of [A, C]: [A, B, C] again.
        coVerifyOrder {
            repository.restoreEntry(today, gone)
            repository.restoreEntry(today, shownB)
        }
    }

    @Test
    fun `an undo right after a delete shows the check-in again`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        val shownB = vm.awaitState { it.entries.size == 3 }.entries.first { it.id == "bbbb0002" }
        coEvery { repository.deleteEntry(today, shownB) } returns MoodWrite.Done(shownB)
        coEvery { repository.restoreEntry(any(), any()) } returns MoodWrite.Done(shownB)

        vm.delete(today, shownB)
        vm.awaitState { it.entries.size == 2 }
        advanceUntilIdle()
        // Room never emitted between the two writes: B's row never left the rows.
        vm.undo(messages.single().undo!!)

        assertEquals(3, vm.awaitState { it.entries.size == 3 }.entries.size)
    }

    @Test
    fun `a replaced Undo that ends forgets nothing`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        val shown = vm.awaitState { it.entries.size == 3 }.entries
        shown.forEach { entry -> coEvery { repository.deleteEntry(today, entry) } returns MoodWrite.Done(entry) }
        val (shownC, shownB, shownA) = shown

        vm.delete(today, shownB)
        advanceUntilIdle()
        val first = messages.last().undo!!
        vm.delete(today, shownC)
        advanceUntilIdle()
        // The first snackbar ends once the second replaces it: the batch it held is still offered.
        vm.undoGone(first)
        vm.delete(today, shownA)
        advanceUntilIdle()

        assertEquals("3 check-ins deleted", messages.last().text)
        val third = messages.last().undo as MoodUndo.Restore
        assertEquals(listOf(shownB, shownC, shownA), third.items.map { it.second })

        // The current batch ends: the next delete starts a new one.
        vm.undoGone(third)
        vm.delete(today, shownB)
        advanceUntilIdle()
        assertEquals("Check-in deleted", messages.last().text)
    }

    @Test
    fun `a check-in that changed is not deleted and says so`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        val shownB = vm.awaitState { it.entries.size == 3 }.entries.first { it.id == "bbbb0002" }
        coEvery { repository.deleteEntry(today, shownB) } returns MoodWrite.Changed

        vm.delete(today, shownB)
        advanceUntilIdle()

        val message = messages.single()
        assertEquals("This check-in changed. Pull to refresh.", message.text)
        assertNull(message.undo)
        assertEquals(3, vm.awaitState { it.entries.size == 3 }.entries.size)
    }

    @Test
    fun `a read-only device opens no sheet and deletes nothing`() = runTest(testDispatcher) {
        VaultWriteGate.readOnly = true
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val state = vm.awaitState { !it.loading && it.entries.size == 3 }
        assertTrue(state.readOnly)

        vm.openNew(today, 4)
        vm.openEdit(today, state.entries.first())
        assertNull(vm.sheet.value)
        vm.delete(today, state.entries.first())
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.deleteEntry(any(), any()) }
        assertEquals(3, vm.awaitState { true }.entries.size)
    }

    @Test
    fun `saving at Now takes the time at Save`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a))
        val vm = viewModel()
        watch(vm)
        val messages = messagesOf(vm)
        vm.awaitState { !it.loading }
        vm.openNew(today, 4)
        assertEquals(MoodSheet.New(today, 4), vm.sheet.value)
        val minute = DateTimeFormatter.ofPattern("HH:mm")

        val before = LocalDateTime.now()
        vm.save(MoodCheckInDraft(4, listOf("Baking"), "", at = null))
        advanceUntilIdle()
        val after = LocalDateTime.now()

        coVerify {
            repository.addEntry(
                match { it == before.toLocalDate() || it == after.toLocalDate() },
                match<MoodEntry> { it.score == 4 && it.time in setOf(before.format(minute), after.format(minute)) && it.activities == listOf("Baking") }
            )
        }
        assertEquals("Check-in saved", messages.single().text)
    }

    @Test
    fun `a new check-in hands its Mood Meter part to the writer`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a))
        val vm = viewModel()
        watch(vm)
        vm.awaitState { !it.loading }
        vm.openNew(today, 4)

        vm.save(MoodCheckInDraft(4, emptyList(), "", at = null, meter = MoodMeterChoice(MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("cozy"))))
        advanceUntilIdle()

        coVerify {
            repository.addEntry(any(), match<MoodEntry> { it.energy == "medium" && it.quadrant == "calm" && it.feelings == listOf("cozy") })
        }
    }

    @Test
    fun `a fix hands the Mood Meter choice over only when the sheet gives one`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a))
        val vm = viewModel()
        watch(vm)
        val shown = vm.awaitState { it.entries.size == 1 }.entries.single()
        coEvery { repository.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Done(shown)
        val choice = MoodMeterChoice(MoodEnergy.HIGH, null, listOf("anxious"))

        // No Mood Meter page changed: null, which keeps what the day file holds.
        vm.openEdit(today, shown)
        vm.save(MoodCheckInDraft(2, listOf("Baking"), "", at = null))
        advanceUntilIdle()
        coVerify { repository.updateEntry(today, shown, 2, any(), any(), null) }

        vm.openEdit(today, shown)
        vm.save(MoodCheckInDraft(2, listOf("Baking"), "", at = null, meter = choice))
        advanceUntilIdle()
        coVerify { repository.updateEntry(today, shown, 2, any(), any(), choice) }
    }

    @Test
    fun `the chosen day, the calendar and the highlight come back after the process died`() = runTest(testDispatcher) {
        rows.value = dao(LocalDate.of(2026, 11, 3) to listOf(entry("09:00", 4, "s0000001", "Baking")), today to listOf(a))
        val vm = viewModel()
        watch(vm)
        vm.awaitState { !it.loading && it.firstDay != null }
        val past = LocalDate.of(2026, 11, 20)
        vm.select(past)
        vm.awaitState { it.selected == past }
        vm.highlight("Baking")
        vm.awaitState { it.highlightTag == "Baking" }

        val restored = afterProcessDeath(vm)
        watch(restored)
        val state = restored.awaitState { !it.loading && it.highlightTag == "Baking" }

        // The pager restores its page: the chosen day must match it, never jump back to today.
        assertEquals(past, state.selected)
        assertEquals(MoodCalendarMode.MONTH, state.mode)
        assertEquals(YearMonth.of(2026, 11), state.month)
    }

    @Test
    fun `an open sheet comes back after the process died, an Edit one on its check-in`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val shownB = vm.awaitState { it.entries.size == 3 }.entries.first { it.id == "bbbb0002" }

        vm.openNew(today.minusDays(1), 4)
        val newSheet = afterProcessDeath(vm)
        // Equal to the one before, so its saved draft (face, tags, note, time) is composed again.
        assertEquals(MoodSheet.New(today.minusDays(1), 4), newSheet.sheet.value)

        newSheet.openEdit(today, shownB)
        val editSheet = afterProcessDeath(newSheet)
        watch(editSheet)
        val back = withContext(Dispatchers.Default) { withTimeout(5_000) { editSheet.sheet.first { it != null } } }
        assertEquals(MoodSheet.Edit(today, shownB), back)

        editSheet.closeSheet()
        assertNull(afterProcessDeath(editSheet).sheet.value)
    }

    @Test
    fun `a saved Edit sheet whose check-in is gone stays closed`() = runTest(testDispatcher) {
        rows.value = dao(today to listOf(a, b, c))
        val vm = viewModel()
        watch(vm)
        val shownB = vm.awaitState { it.entries.size == 3 }.entries.first { it.id == "bbbb0002" }
        vm.openEdit(today, shownB)
        // Deleted on the desktop and pulled before the tab came back.
        rows.value = dao(today to listOf(a, c))

        val restored = afterProcessDeath(vm)
        watch(restored)
        restored.awaitState { !it.loading && it.entries.size == 2 }
        advanceUntilIdle()

        assertNull(restored.sheet.value)
    }

    @Test
    fun `an Edit sheet waits closed while screen-share safe hides the page`() {
        val edit = MoodSheet.Edit(today, MoodEntry("08:00", 3, "x", listOf("Baking"), note = "a note"))
        val new = MoodSheet.New(today, 4)

        assertFalse(edit.shownWhile(healthHidden = true))
        assertTrue(edit.shownWhile(healthHidden = false))
        // A new check-in's sheet holds no figure (MD18).
        assertTrue(new.shownWhile(healthHidden = true))
        assertTrue(new.shownWhile(healthHidden = false))
    }

    @Test
    fun `highlighting a tag lists its days and opens the month`() = runTest(testDispatcher) {
        rows.value = dao(
            LocalDate.of(2026, 10, 30) to listOf(entry("09:00", 3, "h0000001", "Bakery")),
            LocalDate.of(2026, 11, 3) to listOf(entry("09:00", 4, "h0000002", "Baking")),
            LocalDate.of(2026, 11, 10) to listOf(entry("09:00", 2, "h0000003", "Cousins")),
            LocalDate.of(2026, 11, 20) to listOf(entry("09:00", 5, "h0000004", "Baking", "Library"))
        )
        val vm = viewModel()
        watch(vm)
        assertEquals(MoodCalendarMode.WEEK, vm.awaitState { !it.loading && it.days.size == 4 }.mode)

        vm.highlight("Baking")
        val lit = vm.awaitState { it.highlightTag == "Baking" }

        // The old name counts as the tag it maps to.
        assertEquals(setOf(LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 20)), lit.highlightDays)
        assertEquals(MoodCalendarMode.MONTH, lit.mode)
        assertEquals(YearMonth.of(2026, 11), lit.month)

        vm.highlight(null)
        assertTrue(vm.awaitState { it.highlightTag == null }.highlightDays.isEmpty())
    }
}
