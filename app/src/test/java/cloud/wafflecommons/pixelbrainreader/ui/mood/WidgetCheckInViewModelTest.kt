package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.repository.QuickCheckIn
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** The Mood widget's check-in (15.0): the face written at the tap, the sheet's picks when it ends. */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetCheckInViewModelTest {

    private val moods: MoodRepository = mockk()
    private val gamification: GamificationPreferences = mockk()
    private val grantXp: GrantXpUseCase = mockk(relaxed = true)
    private val dispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(dispatcher + Job())
    private val said = mutableListOf<String>()
    private val logged = slot<MoodEntry>()
    private lateinit var viewModel: WidgetCheckInViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        every { gamification.moodEmojiSetFlow } returns flowOf(MoodEmojiSets.DEFAULT)
        coEvery { moods.addQuickCheckIn(any(), capture(logged)) } answers { QuickCheckIn(logged.captured.copy(id = "m1"), written = true) }
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } answers { MoodWrite.Done(secondArg()) }
        coEvery { moods.deleteEntry(any(), any()) } answers { MoodWrite.Done(secondArg()) }
        viewModel = WidgetCheckInViewModel(moods, gamification, grantXp, scope)
    }

    @After
    fun tearDown() {
        viewModel.cancelAndAwait()
        Dispatchers.resetMain()
    }

    private val say: (String) -> Unit = { said += it }

    private fun draft(score: Int = 4, tags: List<String> = emptyList(), note: String = "", energy: MoodEnergy? = null) =
        MoodCheckInDraft(score, tags, note, at = null, meter = MoodMeterChoice(energy, null, emptyList()))

    @Test
    fun `the face is written at the tap, once, and earns once`() {
        assertNull(viewModel.at.value)
        viewModel.log(4)
        viewModel.log(2)

        val at = viewModel.at.value
        assertNotNull(at)
        assertEquals(0, at!!.second)
        assertEquals(4, logged.captured.score)
        assertEquals(MoodEmojiSets.DEFAULT.forScore(4), logged.captured.label)
        assertEquals("%02d:%02d".format(java.util.Locale.ROOT, at.hour, at.minute), logged.captured.time)
        coVerify(exactly = 1) { moods.addQuickCheckIn(at.toLocalDate(), any()) }
        coVerify(exactly = 1) { grantXp.execute("mood_widget", XpActionType.MOOD_LOGGED) }
        assertFalse(viewModel.failed.value)
    }

    @Test
    fun `a sheet left halfway keeps what it had picked`() {
        viewModel.log(4)
        viewModel.picked(draft())
        viewModel.picked(draft(energy = MoodEnergy.LOW, tags = listOf("Work")))
        viewModel.end(say)

        coVerify(exactly = 1) {
            moods.updateEntry(any(), match { it.id == "m1" }, 4, listOf("Work"), null, MoodMeterChoice(MoodEnergy.LOW, null, emptyList()))
        }
        assertEquals(listOf("Check-in saved"), said)
    }

    @Test
    fun `only the first end counts`() {
        viewModel.log(4)
        viewModel.picked(draft(note = "A walk"))
        viewModel.end(say)
        viewModel.end(say)
        viewModel.delete(say)

        coVerify(exactly = 1) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { moods.deleteEntry(any(), any()) }
        assertEquals(1, said.size)
    }

    @Test
    fun `ended before the face is written, the picks wait for it`() {
        val written = CompletableDeferred<Unit>()
        coEvery { moods.addQuickCheckIn(any(), capture(logged)) } coAnswers {
            written.await()
            QuickCheckIn(logged.captured.copy(id = "m1"), written = true)
        }
        viewModel.log(4)
        viewModel.picked(draft(energy = MoodEnergy.HIGH))
        viewModel.end(say)
        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }

        written.complete(Unit)
        coVerify(exactly = 1) { moods.updateEntry(any(), any(), 4, any(), any(), MoodMeterChoice(MoodEnergy.HIGH, null, emptyList())) }
        assertEquals(listOf("Check-in saved"), said)
    }

    @Test
    fun `the picks that can't be written are said`() {
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Failed
        viewModel.log(4)
        viewModel.picked(draft(note = "A walk"))
        viewModel.end(say)
        assertEquals(listOf("Only the face was saved"), said)
    }

    @Test
    fun `a face that can't be written fails, and nothing follows`() {
        coEvery { moods.addQuickCheckIn(any(), any()) } throws IOException("disk")
        viewModel.log(4)
        assertTrue(viewModel.failed.value)

        viewModel.picked(draft(note = "A walk"))
        viewModel.end(say)
        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { grantXp.execute(any(), any()) }
        assertTrue(said.isEmpty())
    }

    @Test
    fun `a face that can't be written after its sheet ended is said`() {
        val disk = CompletableDeferred<Unit>()
        coEvery { moods.addQuickCheckIn(any(), any()) } coAnswers {
            disk.await()
            throw IOException("disk")
        }
        viewModel.log(4)
        viewModel.picked(draft(note = "A walk"))
        viewModel.end(say)
        assertTrue(said.isEmpty())

        disk.complete(Unit)
        assertEquals(listOf("Couldn't save the check-in"), said)
    }

    @Test
    fun `a repeated tap finds the check-in already there, earns nothing and never deletes it`() {
        coEvery { moods.addQuickCheckIn(any(), capture(logged)) } answers {
            QuickCheckIn(logged.captured.copy(id = "m1", activities = listOf("Work"), note = "First"), written = false)
        }
        viewModel.log(4)
        coVerify(exactly = 0) { grantXp.execute(any(), any()) }

        viewModel.delete(say)
        coVerify(exactly = 0) { moods.deleteEntry(any(), any()) }
        assertEquals(listOf("Nothing added: that check-in was already there"), said)
    }

    @Test
    fun `opened by the Mood tile, nothing is written before a face, then the first one at once`() {
        viewModel.open(null)
        assertNotNull(viewModel.opened)
        assertNull(viewModel.at.value)
        viewModel.end(say)
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
        assertEquals("left without a face: nothing to say", emptyList<String>(), said)

        viewModel.picked(draft(score = 4))
        assertEquals(4, logged.captured.score)
        assertNotNull(viewModel.at.value)
        viewModel.picked(draft(score = 5, energy = MoodEnergy.HIGH))
        viewModel.end(say)
        coVerify(exactly = 1) { moods.addQuickCheckIn(any(), any()) }
        coVerify(exactly = 1) { grantXp.execute(any(), XpActionType.MOOD_LOGGED) }
        coVerify(exactly = 1) { moods.updateEntry(any(), match { it.id == "m1" }, 5, any(), any(), any()) }
        assertEquals(listOf("Check-in saved"), said)
    }

    @Test
    fun `opened by a face of the widget, that face is written at once`() {
        viewModel.open(2)
        assertEquals(2, logged.captured.score)
        assertEquals(viewModel.opened, viewModel.at.value)
    }

    @Test
    fun `Delete takes the tap's check-in back`() {
        viewModel.log(2)
        viewModel.picked(draft(score = 2, note = "slip"))
        viewModel.delete(say)
        coVerify(exactly = 1) { moods.deleteEntry(any(), match { it.id == "m1" }) }
        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }
        assertEquals(listOf("Check-in deleted"), said)
    }

    @Test
    fun `the XP that can't be granted never loses the check-in`() {
        coEvery { grantXp.execute(any(), any()) } throws IllegalStateException("profile")
        viewModel.log(4)
        assertFalse(viewModel.failed.value)
        viewModel.end(say)
        assertEquals(listOf("Check-in saved"), said)
    }

    @Test
    fun `the widget's five faces, and nothing else, open the sheet`() {
        val action = "cloud.wafflecommons.pixelbrainreader.action.WIDGET_CHECK_IN."
        (1..5).forEach { assertEquals(it, WidgetCheckInActivity.scoreOf(action + it)) }
        listOf(null, "", action, action + "0", action + "6", action + "x", "4", "android.intent.action.VIEW").forEach {
            assertNull("\"$it\" read as a face", WidgetCheckInActivity.scoreOf(it))
        }
    }
}
