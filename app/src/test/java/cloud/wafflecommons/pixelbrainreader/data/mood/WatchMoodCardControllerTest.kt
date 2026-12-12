package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.State
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.notifications.WatchMoodCardPlatform
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTag
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class WatchMoodCardControllerTest {

    private val prefs = mockk<UserPreferencesRepository>(relaxed = true)
    private val modes = mockk<ModesRepository>()
    private val moods = mockk<MoodRepository>(relaxed = true)
    private val tagRepository = mockk<MoodTagRepository>(relaxed = true)
    private val gamification = mockk<GamificationPreferences>()
    private val grantXp = mockk<GrantXpUseCase>(relaxed = true)
    private val platform = mockk<WatchMoodCardPlatform>(relaxed = true)

    private val enabled = MutableStateFlow(true)
    private var stored: String? = null
    private var clock = LocalDateTime.of(2026, 12, 12, 9, 30)
    private lateinit var controller: WatchMoodCardController

    private val state: State get() = WatchMoodCard.decode(stored)

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        every { prefs.watchMoodCardEnabled } returns enabled
        every { prefs.watchMoodCardMorning } returns flowOf("08:00")
        every { prefs.watchMoodCardEvening } returns flowOf("22:00")
        every { prefs.watchMoodCardState } answers { flowOf(stored) }
        coEvery { prefs.setWatchMoodCardState(any()) } answers { stored = firstArg() }
        coEvery { prefs.notificationShows(NotificationModes.WATCH_MOOD, any()) } returns true
        coEvery { modes.modeAtPostTime() } returns ContextMode.PERSONAL
        every { gamification.moodEmojiSetFlow } returns flowOf(MoodEmojiSets.CLASSIC)
        every { gamification.moodScoreWordsFlow } returns flowOf(MoodScoreWords.DEFAULT)
        every { tagRepository.tags } returns MutableStateFlow(listOf(MoodTag("Sport"), MoodTag("Work"), MoodTag("Family")))
        every { tagRepository.aliases } returns MutableStateFlow(emptyMap())
        every { moods.getMoodFlow() } returns flowOf(emptyList())
        coEvery { moods.addEntryUnlessRepeated(any(), any()) } returns true
        controller = WatchMoodCardController(prefs, modes, moods, tagRepository, gamification, grantXp, platform)
        controller.now = { clock }
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private fun shown(): WatchMoodCardView {
        val view = slot<WatchMoodCardView>()
        verify(atLeast = 1) { platform.show(capture(view), any()) }
        return view.captured
    }

    @Test
    fun `the morning brings a faces card with its one alert`() = runTest {
        controller.onMorning()
        val view = shown()
        assertTrue(view.state is State.Faces)
        assertEquals(listOf("😫", "😞", "😐", "🙂", "🤩"), view.faces)
        assertEquals(listOf("Awful", "Bad", "Okay", "Good", "Great"), view.words)
        verify { platform.show(any(), alert = true) }
    }

    @Test
    fun `nothing shows while the switch is off`() = runTest {
        enabled.value = false
        controller.onMorning()
        verify(exactly = 0) { platform.show(any(), any()) }
        verify { platform.hide() }
    }

    @Test
    fun `nothing shows in a mode its Shows in leaves out`() = runTest {
        coEvery { prefs.notificationShows(NotificationModes.WATCH_MOOD, ContextMode.PERSONAL) } returns false
        controller.onMorning()
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `nothing shows on a read-only device`() = runTest {
        VaultWriteGate.readOnly = true
        controller.onMorning()
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `nothing shows before the morning time`() = runTest {
        clock = LocalDateTime.of(2026, 12, 12, 7, 0)
        controller.onSettingsChanged()
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `a face opens the tags step quietly, the most used tags offered, and starts the timeout`() = runTest {
        controller.onMorning()
        val card = state.id
        controller.onFace(card, 4)
        val tags = state as State.Tags
        assertEquals(4, tags.score)
        assertEquals(listOf("Family", "Sport", "Work"), tags.offered)
        verify { platform.show(match { it.state is State.Tags }, alert = false) }
        verify { platform.scheduleTimeout(WatchMoodCard.PICK_TIMEOUT_MINUTES) }
        coVerify(exactly = 0) { moods.addEntryUnlessRepeated(any(), any()) }
    }

    @Test
    fun `Save logs the face as the sheet does, with the picked tags, at the face's time`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 4)
        clock = clock.plusMinutes(2)
        controller.onTag(state.id, index = 1, on = true)
        controller.onSave(state.id)
        coVerify {
            moods.addEntryUnlessRepeated(
                LocalDate.of(2026, 12, 12),
                MoodEntry(time = "09:30", score = 4, label = "🙂", activities = listOf("Sport"), note = null),
            )
        }
        coVerify { grantXp.execute("mood_checkin", XpActionType.MOOD_LOGGED) }
        assertTrue(state is State.Faces)
        verify { platform.cancelTimeout() }
    }

    @Test
    fun `Skip logs the face alone`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 2)
        controller.onTag(state.id, index = 0, on = true)
        controller.onSkip(state.id)
        coVerify { moods.addEntryUnlessRepeated(any(), match { it.score == 2 && it.activities.isEmpty() }) }
    }

    @Test
    fun `a second Save from the same card logs nothing more`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 5)
        val card = state.id
        controller.onSave(card)
        controller.onSave(card)
        coVerify(exactly = 1) { moods.addEntryUnlessRepeated(any(), any()) }
    }

    @Test
    fun `no XP when the check-in was a repeat`() = runTest {
        coEvery { moods.addEntryUnlessRepeated(any(), any()) } returns false
        controller.onMorning()
        controller.onFace(state.id, 3)
        controller.onSave(state.id)
        coVerify(exactly = 0) { grantXp.execute(any(), any()) }
    }

    @Test
    fun `with no tags, a face is logged at once`() = runTest {
        every { tagRepository.tags } returns MutableStateFlow(emptyList())
        controller.onMorning()
        controller.onFace(state.id, 3)
        coVerify { moods.addEntryUnlessRepeated(any(), match { it.score == 3 }) }
        assertTrue(state is State.Faces)
        verify(exactly = 0) { platform.scheduleTimeout(any()) }
    }

    @Test
    fun `a face left alone is logged at the timeout, not before`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 4)
        clock = clock.plusMinutes(5)
        controller.onTimeout()
        coVerify(exactly = 0) { moods.addEntryUnlessRepeated(any(), any()) }
        clock = clock.plusMinutes(5)
        controller.onTimeout()
        coVerify(exactly = 1) { moods.addEntryUnlessRepeated(any(), match { it.time == "09:30" }) }
        assertTrue(state is State.Faces)
    }

    @Test
    fun `swiping the card away logs the face waiting`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 1)
        controller.onDismissed(state.id)
        coVerify { moods.addEntryUnlessRepeated(any(), match { it.score == 1 }) }
    }

    @Test
    fun `the evening logs the face waiting and takes the card away`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 5)
        controller.onEvening()
        coVerify { moods.addEntryUnlessRepeated(any(), match { it.score == 5 }) }
        verify { platform.hide() }
    }

    @Test
    fun `a check-in made elsewhere posts the faces again, quietly`() = runTest {
        controller.onMorning()
        controller.onCheckInAdded()
        verify(exactly = 1) { platform.show(any(), alert = false) }
    }

    @Test
    fun `a check-in made elsewhere leaves a face waiting alone`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 4)
        val before = state
        controller.onCheckInAdded()
        assertEquals(before, state)
    }

    @Test
    fun `turning the switch off logs the face waiting and takes the card away`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 3)
        enabled.value = false
        controller.onSettingsChanged()
        coVerify { moods.addEntryUnlessRepeated(any(), match { it.score == 3 }) }
        verify { platform.hide() }
    }

    // --- 13.7 review: a swipe keeps the card away, the card follows the mode, the clock set back ------

    private val checkIns = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val visibility = MutableStateFlow(Visibility(mode = ContextMode.PERSONAL))

    /** What start() listens to. */
    private fun listening() {
        every { moods.checkInAdded } returns checkIns
        every { modes.visibility } returns visibility
    }

    private fun hiddenInWork() {
        coEvery { prefs.notificationShows(NotificationModes.WATCH_MOOD, ContextMode.WORK) } returns false
    }

    @Test
    fun `a card swiped away stays away when the app starts again`() = runTest {
        listening()
        controller.onMorning()
        controller.onDismissed(state.id)
        assertTrue(state is State.Away)
        clearMocks(platform, answers = false)
        controller.start(backgroundScope)
        runCurrent()
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `the face a swipe logged doesn't bring the card back, a check-in made elsewhere does`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 2)
        controller.onDismissed(state.id)
        coVerify(exactly = 1) { moods.addEntryUnlessRepeated(any(), match { it.score == 2 }) }
        clearMocks(platform, answers = false)
        controller.onCheckInAdded() // the swipe's own check-in
        verify(exactly = 0) { platform.show(any(), any()) }
        assertTrue(state is State.Away)
        controller.onCheckInAdded() // one made elsewhere
        verify(exactly = 1) { platform.show(match { it.state is State.Faces }, alert = false) }
        assertTrue(state is State.Faces)
    }

    @Test
    fun `a card swiped away comes back at the next check-in made elsewhere`() = runTest {
        controller.onMorning()
        controller.onDismissed(state.id)
        coVerify(exactly = 0) { moods.addEntryUnlessRepeated(any(), any()) }
        clearMocks(platform, answers = false)
        controller.onCheckInAdded()
        verify(exactly = 1) { platform.show(match { it.state is State.Faces }, alert = false) }
    }

    @Test
    fun `the swipe's own check-in is ignored for a minute at most`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 2)
        controller.onDismissed(state.id)
        clock = clock.plusMinutes(2) // its signal never came: the app wasn't listening yet
        clearMocks(platform, answers = false)
        controller.onCheckInAdded() // a check-in made elsewhere, later
        verify(exactly = 1) { platform.show(any(), alert = false) }
    }

    @Test
    fun `the next morning brings a card swiped away back, with its alert`() = runTest {
        controller.onMorning()
        controller.onDismissed(state.id)
        clock = clock.plusDays(1).withHour(8).withMinute(0)
        clearMocks(platform, answers = false)
        controller.onMorning()
        verify(exactly = 1) { platform.show(match { it.state is State.Faces }, alert = true) }
    }

    @Test
    fun `a card swiped away on an earlier day comes back when the app starts`() = runTest {
        listening()
        stored = WatchMoodCard.encode(State.Away(7, clock.toLocalDate().minusDays(1)))
        controller.start(backgroundScope)
        runCurrent()
        verify(exactly = 1) { platform.show(match { it.state == State.Faces(8) }, alert = false) }
    }

    @Test
    fun `a settings change brings a card swiped away back`() = runTest {
        controller.onMorning()
        controller.onDismissed(state.id)
        clearMocks(platform, answers = false)
        controller.onSettingsChanged()
        verify(exactly = 1) { platform.show(match { it.state is State.Faces }, alert = false) }
    }

    @Test
    fun `the card follows the mode, a face waiting logged when it goes`() = runTest {
        hiddenInWork()
        controller.onMorning()
        controller.onFace(state.id, 4)
        coEvery { modes.modeAtPostTime() } returns ContextMode.WORK
        controller.onModeChanged()
        coVerify(exactly = 1) { moods.addEntryUnlessRepeated(any(), match { it.score == 4 }) }
        verify { platform.cancelTimeout() }
        verify { platform.hide() }
        clearMocks(platform, answers = false)
        coEvery { modes.modeAtPostTime() } returns ContextMode.PERSONAL
        controller.onModeChanged()
        verify(exactly = 1) { platform.show(match { it.state is State.Faces }, alert = false) }
    }

    @Test
    fun `a mode change leaves a card swiped away today away`() = runTest {
        controller.onMorning()
        controller.onDismissed(state.id)
        clearMocks(platform, answers = false)
        controller.onModeChanged()
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `a mode change while the app runs takes the card away`() = runTest {
        listening()
        hiddenInWork()
        controller.onMorning()
        controller.start(backgroundScope)
        runCurrent()
        clearMocks(platform, answers = false)
        coEvery { modes.modeAtPostTime() } returns ContextMode.WORK
        visibility.value = Visibility(mode = ContextMode.WORK)
        runCurrent()
        verify { platform.hide() }
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `the app's start takes away a card left from a mode it doesn't show in`() = runTest {
        listening()
        controller.onMorning()
        hiddenInWork()
        coEvery { modes.modeAtPostTime() } returns ContextMode.WORK
        clearMocks(platform, answers = false)
        controller.start(backgroundScope)
        runCurrent()
        verify { platform.hide() }
        verify(exactly = 0) { platform.show(any(), any()) }
    }

    @Test
    fun `a timeout early by the clock waits the rest, a clock set back logs the face`() = runTest {
        controller.onMorning()
        controller.onFace(state.id, 3)
        clock = clock.plusMinutes(7).plusSeconds(30)
        controller.onTimeout()
        verify { platform.scheduleTimeout(3) }
        coVerify(exactly = 0) { moods.addEntryUnlessRepeated(any(), any()) }
        clock = clock.minusHours(1) // the autumn hour
        controller.onTimeout()
        coVerify(exactly = 1) { moods.addEntryUnlessRepeated(any(), match { it.score == 3 }) }
    }
}
