package cloud.wafflecommons.pixelbrainreader.data.notifications

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyMoodData
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodSummary
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.repository.QuickCheckIn
import cloud.wafflecommons.pixelbrainreader.data.wear.KeptPrompt
import cloud.wafflecommons.pixelbrainreader.data.wear.PhoneCopy
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchCopies
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class EveningCheckInTest {

    private val context = mockk<Context>(relaxed = true)
    private val moods = mockk<MoodRepository>()
    private val grantXp = mockk<GrantXpUseCase>(relaxed = true)
    private val gamification = mockk<GamificationPreferences>()
    private val copies = mockk<WatchCopies>(relaxed = true)
    private val checkIn = EveningCheckIn(context, moods, grantXp, gamification, copies)

    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 12, 17)
    private val asked = CheckInPrompts.asked(MoodEmojiSets.CLASSIC, MoodScoreWords.DEFAULT, LocalDateTime.of(day, LocalTime.of(21, 0)).atZone(zone).toInstant().toEpochMilli(), zone)
    private val offered = mutableListOf<KeptPrompt>()

    @Before
    fun setUp() {
        mockkObject(NotificationHelper)
        every { NotificationHelper.postCheckInMood(any(), any(), any(), any()) } just Runs
        every { NotificationHelper.postCheckInEnergy(any(), any(), any(), any(), any(), any()) } just Runs
        every { NotificationHelper.postCheckInLine(any(), any(), any(), any()) } just Runs
        every { NotificationHelper.cancelCheckIn(any()) } just Runs
        every { gamification.moodEmojiSetFlow } returns flowOf(MoodEmojiSets.CLASSIC)
        every { gamification.moodScoreWordsFlow } returns flowOf(MoodScoreWords.DEFAULT)
        coEvery { copies.offer(capture(offered), any()) } answers { PhoneCopy(firstArg<KeptPrompt>().prompt.id, localOnly = true) }
        coEvery { copies.localOnly(WatchPromptKinds.CHECK_IN, any()) } returns true
        coEvery { moods.addQuickCheckIn(any(), any()) } answers { QuickCheckIn(secondArg<MoodEntry>().copy(id = "a1b2c3d4"), written = true) }
    }

    @After
    fun tearDown() {
        unmockkObject(NotificationHelper)
    }

    private fun answer(id: String, step: String, choice: String?, kept: KeptPrompt = asked) =
        WatchAction.Prompt(id, at = 0L, prompt = kept.prompt.id, step = step, choice = choice)

    @Test
    fun `the check-in asks the five faces best first, then the energy with a Skip, until the phone's midnight`() {
        val midnight = LocalDateTime.of(day.plusDays(1), LocalTime.MIDNIGHT).atZone(zone).toInstant().toEpochMilli()

        assertEquals("checkin:2026-12-17", asked.prompt.id)
        assertEquals(midnight, asked.prompt.endsAt)
        assertEquals(listOf(WatchPromptKinds.STEP_MOOD, WatchPromptKinds.STEP_ENERGY), asked.prompt.steps.map { it.key })
        assertEquals(listOf("5", "4", "3", "2", "1"), asked.prompt.steps[0].choices.map { it.key })
        assertEquals(listOf("low", "medium", "high", "skip"), asked.prompt.steps[1].choices.map { it.key })
        assertTrue(asked.prompt.steps.flatMap { it.choices }.all { it.sends.isEmpty() })
        assertEquals(day, CheckInPrompts.dayOf(asked.prompt.id))
        assertNull(CheckInPrompts.dayOf("chores:2026-12-17:2100"))
    }

    @Test
    fun `a face from the watch is written for the prompt's day at its tap, then the watch asks its energy and the phone's copy goes`() = runTest {
        val written = slot<MoodEntry>()
        coEvery { moods.addQuickCheckIn(day, capture(written)) } answers { QuickCheckIn(written.captured.copy(id = "a1b2c3d4"), written = true) }

        val status = checkIn.answer(asked, answer("w1", WatchPromptKinds.STEP_MOOD, "4"), LocalDateTime.of(day, LocalTime.of(21, 7, 30)))

        assertEquals(AckStatus.APPLIED, status)
        assertEquals("21:07", written.captured.time)
        assertEquals(4, written.captured.score)
        coVerify(exactly = 1) { grantXp.execute(EveningCheckIn.XP_SOURCE, XpActionType.MOOD_LOGGED) }
        val moved = offered.single()
        assertEquals(listOf(WatchPromptKinds.STEP_ENERGY), moved.prompt.steps.map { it.key })
        assertEquals(mapOf("date" to "2026-12-17", "entry" to "a1b2c3d4", "score" to "4", "answered_by" to "w1"), moved.extras)
        assertEquals(asked.prompt.endsAt, moved.prompt.endsAt)
        verify(exactly = 1) { NotificationHelper.cancelCheckIn(context) }
        verify(exactly = 0) { NotificationHelper.postCheckInEnergy(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a face tapped on the phone posts its energy step, the watch's copy moved on to the same energy`() = runTest {
        coEvery { copies.kept(asked.prompt.id) } returns asked

        checkIn.face(3, day, LocalTime.of(21, 2))

        val moved = offered.single()
        assertEquals(listOf(WatchPromptKinds.STEP_ENERGY), moved.prompt.steps.map { it.key })
        assertEquals("😐 Okay — saved", moved.prompt.steps.single().title)
        verify(exactly = 1) {
            NotificationHelper.postCheckInEnergy(context, "😐 Okay", day, "a1b2c3d4", 3, PhoneCopy(asked.prompt.id, localOnly = true))
        }
        verify(exactly = 0) { NotificationHelper.cancelCheckIn(any()) }
    }

    @Test
    fun `a face the phone moved past is refused, but the resend of the answer that moved it is applied without a second write`() = runTest {
        val moved = CheckInPrompts.afterFace(asked, day, "a1b2c3d4", 4, "🙂 Good", answeredBy = "w1")

        assertEquals(AckStatus.REJECTED, checkIn.answer(moved, answer("w2", WatchPromptKinds.STEP_MOOD, "2", moved), LocalDateTime.of(day, LocalTime.of(21, 9))))
        assertEquals(AckStatus.APPLIED, checkIn.answer(moved, answer("w1", WatchPromptKinds.STEP_MOOD, "4", moved), LocalDateTime.of(day, LocalTime.of(21, 9))))
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
    }

    @Test
    fun `the watch's energy is written into the prompt's check-in, then the line pops up on the phone only`() = runTest {
        val moved = CheckInPrompts.afterFace(asked, day, "a1b2c3d4", 4, "🙂 Good", answeredBy = "w1")
        coEvery { moods.setEnergy(day, any(), MoodEnergy.HIGH) } answers {
            MoodWrite.Done(MoodEntry(time = "21:07", score = 5, label = "Great", activities = emptyList(), id = "a1b2c3d4", energy = "high"))
        }

        val status = checkIn.answer(moved, answer("w2", WatchPromptKinds.STEP_ENERGY, "high", moved), LocalDateTime.of(day, LocalTime.of(21, 8)))

        assertEquals(AckStatus.APPLIED, status)
        coVerify(exactly = 1) { moods.setEnergy(day, match { it.id == "a1b2c3d4" && it.score == 4 }, MoodEnergy.HIGH) }
        coVerify(exactly = 1) { copies.withdrawKind(WatchPromptKinds.CHECK_IN) }
        // Titled with the face the check-in holds now (fixed to 5 in the app meanwhile).
        verify(exactly = 1) { NotificationHelper.postCheckInLine(context, "🤩 Great · High energy — saved", popUp = true, localOnly = true) }
    }

    @Test
    fun `Skip on the watch writes no energy and pops the line up, titled with the face`() = runTest {
        val moved = CheckInPrompts.afterFace(asked, day, "a1b2c3d4", 2, "😞 Bad", answeredBy = "w1")
        coEvery { moods.getDailyMood(day) } returns flowOf(
            DailyMoodData("2026-12-17", listOf(MoodEntry(time = "21:07", score = 2, label = "Bad", activities = emptyList(), id = "a1b2c3d4")), MoodSummary(2.0, "😞"))
        )

        val status = checkIn.answer(moved, answer("w2", WatchPromptKinds.STEP_ENERGY, WatchPromptKinds.CHOICE_SKIP, moved), LocalDateTime.of(day, LocalTime.of(21, 8)))

        assertEquals(AckStatus.APPLIED, status)
        coVerify(exactly = 0) { moods.setEnergy(any(), any(), any()) }
        verify(exactly = 1) { NotificationHelper.postCheckInLine(context, "😞 Bad — saved", popUp = true, localOnly = true) }
    }

    @Test
    fun `an energy step the phone moved past, a choice it doesn't offer or a clear is not the check-in's to apply`() = runTest {
        assertEquals(AckStatus.REJECTED, checkIn.answer(asked, answer("w1", WatchPromptKinds.STEP_ENERGY, "low"), LocalDateTime.of(day, LocalTime.of(21, 8))))
        assertEquals(AckStatus.REJECTED, checkIn.answer(asked, answer("w2", WatchPromptKinds.STEP_MOOD, "6"), LocalDateTime.of(day, LocalTime.of(21, 8))))
        assertEquals(AckStatus.REJECTED, checkIn.answer(asked, answer("w3", WatchPromptKinds.STEP_MOOD, null), LocalDateTime.of(day, LocalTime.of(21, 8))))
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
    }

    @Test
    fun `a check-in that already has an energy goes straight to the line, the watch's copy gone`() = runTest {
        coEvery { moods.addQuickCheckIn(any(), any()) } answers { QuickCheckIn(secondArg<MoodEntry>().copy(id = "a1b2c3d4", energy = "low"), written = false) }

        checkIn.face(4, day, LocalTime.of(21, 2))

        coVerify(exactly = 0) { grantXp.execute(any(), any()) }
        coVerify(exactly = 1) { copies.withdrawKind(WatchPromptKinds.CHECK_IN) }
        verify(exactly = 1) { NotificationHelper.postCheckInLine(context, "🙂 Good · Low energy — saved", popUp = false, localOnly = true) }
    }
}
