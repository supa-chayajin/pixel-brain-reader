package cloud.wafflecommons.pixelbrainreader.ui.work

import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.work.LogDraft
import cloud.wafflecommons.pixelbrainreader.data.work.LogDrafts
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDateTime

/** A new entry of the mission log is kept until it is saved (15.1's KT): a tap on a tab closes its sheet with the page. */
@OptIn(ExperimentalCoroutinesApi::class)
class MissionLogViewModelTest {

    private val visible = MutableStateFlow(WORK)
    private val modes = mockk<ModesRepository> { every { visibility } returns visible }
    private val log = mockk<MissionLogRepository> {
        every { settings } returns MutableStateFlow(MissionLogSettings())
        every { changes } returns MutableStateFlow(0L)
        coEvery { reloadSettings() } returns MissionLogSettings()
        coEvery { add(any()) } returns Unit
        coEvery { update(any(), any()) } returns Unit
    }
    private val drafts = LogDrafts()
    private val store = ViewModelStore()

    /** What was said over whatever is on screen, once the page had closed. */
    private val said = mutableListOf<String>()
    private val say: (String) -> Unit = { said += it }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    /** The log's page opened (again): one of its own each time, the one before closed. */
    private fun page() = MissionLogViewModel(log, modes, drafts).also { store.put("log", it) }

    /** The sheet opened on that page, and [text] typed in it. */
    private fun typedIn(page: MissionLogViewModel, text: String) = page.apply {
        unsaved()
        typed(entry(text))
    }

    private fun entry(text: String) = LogDraft(STARTED, text = text)

    @Test
    fun `typed and not saved, it is found again with the time it was started at`() {
        typedIn(page(), "Call with the team")

        assertEquals(entry("Call with the team"), page().unsaved())
    }

    @Test
    fun `typed in Work mode, it shows in no other mode and on no shared screen`() {
        typedIn(page(), "Call with the team")

        visible.value = PERSONAL
        assertNull(page().unsaved())
        visible.value = SHARED
        assertNull(page().unsaved())
        visible.value = WORK
        assertEquals("Call with the team", page().unsaved()?.text)
    }

    @Test
    fun `typed in another mode, it is found again there, never on a shared screen`() {
        visible.value = PERSONAL
        typedIn(page(), "A call in the evening")

        visible.value = SHARED
        assertNull(page().unsaved())
        visible.value = PERSONAL
        assertEquals("A call in the evening", page().unsaved()?.text)
    }

    @Test
    fun `the mode read a moment after the sheet opened, the entry waits where it was typed`() {
        visible.value = Visibility.ALL // a cold start: the modes aren't read yet
        val page = typedIn(page(), "")
        visible.value = PERSONAL
        page.typed(entry("A"))
        page.typed(entry("A call"))

        assertEquals("A call", page().unsaved()?.text)
        visible.value = WORK
        assertNull(page().unsaved())
    }

    @Test
    fun `typed on after the work hours, it is found in both, and saved it waits in neither`() {
        val page = typedIn(page(), "Release")
        visible.value = PERSONAL
        page.typed(entry("Release at six"))
        page.typed(entry("Release at six, checked"))

        assertEquals("Release at six, checked", page().unsaved()?.text)
        visible.value = WORK
        val morning = page()
        assertEquals("Release at six, checked", morning.unsaved()?.text)
        visible.value = SHARED
        assertNull("never typed there", page().unsaved())

        visible.value = WORK
        morning.save(null, entry("Release at six, checked").toEntry(), say)
        assertNull(page().unsaved())
        visible.value = PERSONAL
        assertNull(page().unsaved())
    }

    @Test
    fun `the mode changed under the sheet where another entry waits, both are found, one after the other`() {
        typedIn(page(), "Release")
        visible.value = PERSONAL
        val page = typedIn(page(), "A call in the evening")

        // Nine o'clock: it is typed on in Work mode, so it waits there too, never in Personal alone.
        visible.value = WORK
        page.typed(entry("A call in the evening, then the release"))
        assertEquals("the one on screen stays, its sheet drawn again", "A call in the evening, then the release", page.unsaved()?.text)

        val morning = page()
        assertEquals("A call in the evening, then the release", morning.unsaved()?.text)
        morning.save(null, entry("A call in the evening, then the release").toEntry(), say)
        assertEquals("Release", page().unsaved()?.text)
        visible.value = PERSONAL
        assertNull(page().unsaved())
    }

    @Test
    fun `its sheet drawn again after the mode changed, it is the same entry still`() {
        typedIn(page(), "Release")
        visible.value = PERSONAL
        val page = typedIn(page(), "A call")
        visible.value = WORK

        assertEquals("A call", page.unsaved()?.text)
        // Put away, the next one opened is found by where it was typed.
        page.putAway()
        assertEquals("Release", page.unsaved()?.text)
    }

    @Test
    fun `the screen shared under the sheet, what was typed before is hidden, and what is typed then isn't`() {
        val page = page()
        page.unsaved()
        visible.value = SHARED
        assertFalse("nothing typed, nothing to hide", page.hidesTyped())
        visible.value = WORK
        page.typed(entry("Call with the team"))
        assertFalse(page.hidesTyped())

        visible.value = SHARED
        assertTrue(page.hidesTyped())
        assertEquals("its sheet drawn again, hidden still", "Call with the team", page.unsaved()?.text)
        assertTrue(page.hidesTyped())
        visible.value = PERSONAL
        assertFalse("another mode hides nothing under the hand that types", page.hidesTyped())

        visible.value = SHARED
        page.putAway()
        page.unsaved()
        page.typed(entry("Said on the call"))
        assertFalse(page.hidesTyped())
    }

    @Test
    fun `saved, it is forgotten, and the next one starts blank even while it is being saved`() {
        val saved = CompletableDeferred<Unit>()
        coEvery { log.add(any()) } coAnswers { saved.await() }
        val page = typedIn(page(), "First")

        page.save(null, entry("First").toEntry(), say)
        assertNull(page.unsaved())

        page.typed(entry("Second"))
        saved.complete(Unit)

        coVerify(exactly = 1) { log.add(entry("First").toEntry()) }
        assertEquals("Second", page.unsaved()?.text)
    }

    @Test
    fun `not saved, it is kept and the page says it`() {
        coEvery { log.add(any()) } throws IOException("Unlock the private journal")
        val page = typedIn(page(), "Call")

        page.save(null, entry("Call").toEntry(), say)

        assertEquals("Couldn't save the entry: Unlock the private journal", runBlocking { withTimeout(5_000) { page.messages.first() } })
        assertEquals("Call", page.unsaved()?.text)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `its page closed while it is saved, it is saved all the same`() {
        val saving = CompletableDeferred<Unit>()
        var written = false
        coEvery { log.add(any()) } coAnswers {
            saving.await()
            written = true
        }
        val page = typedIn(page(), "Call")
        page.save(null, entry("Call").toEntry(), say)

        store.clear()
        saving.complete(Unit)

        assertEquals(true, written)
        assertEquals(emptyList<String>(), said)
        assertNull(page().unsaved())
    }

    @Test
    fun `its page closed while it is saved, one that fails is said and kept`() {
        val saving = CompletableDeferred<Unit>()
        coEvery { log.add(any()) } coAnswers { saving.await() }
        val page = typedIn(page(), "Call")
        page.save(null, entry("Call").toEntry(), say)

        store.clear()
        saving.completeExceptionally(IOException("disk"))

        assertEquals(listOf("Couldn't save the entry: disk"), said)
        assertEquals("Call", page().unsaved()?.text)
    }

    @Test
    fun `an entry corrected leaves the new one alone, Cancel forgets it`() {
        val before = LogEntry(at = STARTED, kind = LogKind.FACT, text = "Befor", sourceLine = "- the line as read")
        val page = typedIn(page(), "A new one")

        page.save(before, before.copy(text = "Before"), say)
        coVerify(exactly = 1) { log.update(before, before.copy(text = "Before")) }
        assertEquals("A new one", page.unsaved()?.text)

        page.cancelled()
        assertNull(page.unsaved())
    }

    private companion object {
        val STARTED: LocalDateTime = LocalDateTime.of(2026, 12, 29, 14, 5)
        val WORK = Visibility(workFolders = listOf("30_Areas/Work"))
        val PERSONAL = WORK.copy(mode = ContextMode.PERSONAL)
        val SHARED = WORK.copy(screenShareSafe = true)
    }
}
