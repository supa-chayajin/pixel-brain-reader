package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WatchCardRetirementTest {

    private val platform = mockk<RetiredWatchCardPlatform>(relaxed = true)
    private val prefs = mockk<UserPreferencesRepository>(relaxed = true)
    private val moods = mockk<MoodRepository>()
    private val gamification = mockk<GamificationPreferences> { every { moodEmojiSetFlow } returns flowOf(MoodEmojiSets.CLASSIC) }
    private val grantXp = mockk<GrantXpUseCase>(relaxed = true)
    private val retirement = WatchCardRetirement(platform, prefs, moods, gamification, grantXp)

    /** 13.7's stored tags step: `T|id|score|at|offered|picked`, as the card wrote it. */
    private fun tagsStep(score: Int, at: String, offered: List<String>, picked: List<String>) =
        listOf("T", "1765990800000", "$score", at, offered.joinToString("\u001E"), picked.joinToString("\u001E")).joinToString("\u001F")

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `the face waiting is read as the card kept it, anything else is none`() {
        val raw = tagsStep(4, "2026-12-16T21:05:12", listOf("walk", "friends", "reading"), listOf("walk", "reading"))

        assertEquals(RetiredWatchCard.WaitingFace(4, LocalDateTime.parse("2026-12-16T21:05:12"), listOf("walk", "reading")), RetiredWatchCard.waitingFace(raw))
        assertEquals(emptyList<String>(), RetiredWatchCard.waitingFace(tagsStep(2, "2026-12-16T21:05", listOf("walk"), emptyList()))?.tags)
        assertNull(RetiredWatchCard.waitingFace(listOf("F", "12").joinToString("\u001F")))
        assertNull(RetiredWatchCard.waitingFace(listOf("A", "12", "2026-12-16").joinToString("\u001F")))
        assertNull(RetiredWatchCard.waitingFace(tagsStep(6, "2026-12-16T21:05", emptyList(), emptyList())))
        assertNull(RetiredWatchCard.waitingFace(tagsStep(3, "yesterday evening", emptyList(), emptyList())))
        assertNull(RetiredWatchCard.waitingFace("T"))
        assertNull(RetiredWatchCard.waitingFace(null))
    }

    @Test
    fun `a face still waiting is logged with its tags as the card would have, then the card's settings and Shows in go`() = runTest {
        coEvery { prefs.hasRetiredWatchCard() } returns true
        coEvery { prefs.retiredWatchCardState() } returns tagsStep(4, "2026-12-16T21:05:12", listOf("walk", "reading"), listOf("reading"))
        coEvery { moods.addEntryUnlessRepeated(any(), any()) } returns true

        retirement.run()

        val entry = MoodEntry(time = "21:05", score = 4, label = "🙂", activities = listOf("reading"), note = null)
        coVerifyOrder {
            platform.cancelJobs()
            platform.removeNotificationAndChannel()
            moods.addEntryUnlessRepeated(LocalDate.parse("2026-12-16"), entry)
            prefs.forgetRetiredWatchCard()
            prefs.forgetNotificationShownIn(NotificationModes.RETIRED_WATCH_MOOD)
        }
        coVerify(exactly = 1) { grantXp.execute("mood_checkin", XpActionType.MOOD_LOGGED) }
    }

    @Test
    fun `a face already written grants nothing more, and a face that can't be written keeps the settings for the next start`() = runTest {
        coEvery { prefs.hasRetiredWatchCard() } returns true
        coEvery { prefs.retiredWatchCardState() } returns tagsStep(3, "2026-12-16T21:05", emptyList(), emptyList())
        coEvery { moods.addEntryUnlessRepeated(any(), any()) } returns false

        retirement.run()

        coVerify(exactly = 0) { grantXp.execute(any(), any()) }
        coVerify { prefs.forgetRetiredWatchCard() }

        coEvery { moods.addEntryUnlessRepeated(any(), any()) } throws java.io.IOException("the day's file can't be read")
        val failed = runCatching { retirement.run() }

        assertEquals(java.io.IOException::class, failed.exceptionOrNull()!!::class)
        coVerify(exactly = 1) { prefs.forgetRetiredWatchCard() }
    }

    @Test
    fun `a read-only device logs nothing and still forgets the card, and nothing left runs only the no-ops`() = runTest {
        VaultWriteGate.readOnly = true
        coEvery { prefs.hasRetiredWatchCard() } returns true
        coEvery { prefs.retiredWatchCardState() } returns tagsStep(5, "2026-12-16T21:05", emptyList(), emptyList())

        retirement.run()

        coVerify(exactly = 0) { moods.addEntryUnlessRepeated(any(), any()) }
        coVerify { prefs.forgetRetiredWatchCard() }

        VaultWriteGate.readOnly = false
        coEvery { prefs.hasRetiredWatchCard() } returns false
        retirement.run()

        coVerify(exactly = 1) { prefs.forgetRetiredWatchCard() }
        verify(exactly = 2) { platform.cancelJobs() }
        coVerify(exactly = 2) { prefs.forgetNotificationShownIn(NotificationModes.RETIRED_WATCH_MOOD) }
    }
}
