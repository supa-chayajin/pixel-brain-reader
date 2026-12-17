package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import io.mockk.coVerifyOrder
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionGuard
import cloud.wafflecommons.pixelbrainreader.data.games.SessionCheck
import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusRepository
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusSession
import cloud.wafflecommons.pixelbrainreader.data.games.GameNightOutcome
import cloud.wafflecommons.pixelbrainreader.data.games.GamePage
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.notifications.CheckInPrompts
import cloud.wafflecommons.pixelbrainreader.data.notifications.EveningCheckIn
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyMoodData
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodSummary
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.repository.QuickCheckIn
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WatchActionRouterTest {

    private val store = mockk<WatchBridgeStore>(relaxed = true)
    private val toggles = mockk<DayToggles>()
    private val moods = mockk<MoodRepository>()
    private val gamification = mockk<GamificationPreferences>()
    private val grantXp = mockk<GrantXpUseCase>(relaxed = true)
    private val modes = mockk<ModesRepository>(relaxed = true)
    private val focus = mockk<FocusRepository>(relaxed = true)
    private val games = mockk<GameSessionController>(relaxed = true)
    private val gamesRepository = mockk<GamesRepository>(relaxed = true)
    private val copies = mockk<WatchCopies>(relaxed = true)
    private val checkIn = mockk<EveningCheckIn>(relaxed = true)
    private val router = WatchActionRouter(store, toggles, moods, gamification, grantXp, modes, focus, games, gamesRepository, copies, checkIn)

    private val zone = ZoneId.of("Europe/Paris")
    private val now = LocalDateTime.of(2026, 12, 12, 14, 30).atZone(zone).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 12, 12)
    private val minute = 60_000L
    private val applied = mutableSetOf<String>()
    private val refs = mutableMapOf<String, String>()

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        coEvery { store.isApplied(any()) } answers { firstArg<String>() in applied }
        coEvery { store.markApplied(any(), any(), any()) } answers {
            applied += firstArg<String>()
            refs[firstArg()] = thirdArg()
        }
        coEvery { store.refOf(any()) } answers { refs[firstArg<String>()]?.takeIf { it.isNotEmpty() } }
        coEvery { toggles.toggleHabit(any(), any(), any(), any()) } returns DayToggles.Outcome.DONE
        coEvery { toggles.toggleTask(any(), any(), any(), any()) } returns DayToggles.Outcome.DONE
        every { gamification.moodEmojiSetFlow } returns flowOf(MoodEmojiSets.CLASSIC)
        coEvery { moods.addQuickCheckIn(any(), any()) } answers { QuickCheckIn(secondArg(), written = true) }
        coEvery { modes.currentVisibility() } returns Visibility(mode = ContextMode.PERSONAL)
        coEvery { focus.current() } returns null
        coEvery { focus.start(any(), any()) } answers { FocusSession(secondArg(), firstArg()) }
        coEvery { games.current() } returns null
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    private suspend fun handle(action: WatchAction) = router.handle(action, now, zone)

    @Test
    fun `an action applied once is a duplicate after, never applied again`() = runTest {
        val tick = WatchAction.ToggleHabit("a1", now, "reading", done = true)

        assertEquals(AckStatus.APPLIED, handle(tick))
        assertEquals(AckStatus.DUPLICATE, handle(tick))

        coVerify(exactly = 1) { toggles.toggleHabit(today, "reading", true, knownOnly = true) }
        coVerify(exactly = 1) { store.markApplied("a1", now) }
    }

    @Test
    fun `a read-only phone applies nothing and remembers nothing`() = runTest {
        VaultWriteGate.readOnly = true

        assertEquals(AckStatus.READ_ONLY, handle(WatchAction.ToggleHabit("a1", now, "reading", done = true)))
        assertEquals(AckStatus.READ_ONLY, handle(WatchAction.LogMood("a2", now, score = 4)))
        assertEquals(AckStatus.READ_ONLY, handle(WatchAction.CycleMode("a3", now)))

        coVerify(exactly = 0) { toggles.toggleHabit(any(), any(), any(), any()) }
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
        coVerify(exactly = 0) { modes.setManualMode(any()) }
        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `an action out of range is rejected before anything`() = runTest {
        assertEquals(AckStatus.REJECTED, handle(WatchAction.LogMood("a1", now, score = 9)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopFocus("a|2", now)))

        coVerify(exactly = 0) { store.isApplied(any()) }
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
    }

    @Test
    fun `an automatic or unknown habit is rejected and not remembered`() = runTest {
        coEvery { toggles.toggleHabit(any(), "steps", any(), any()) } returns DayToggles.Outcome.AUTOMATIC
        coEvery { toggles.toggleHabit(any(), "gone", any(), any()) } returns DayToggles.Outcome.UNKNOWN

        assertEquals(AckStatus.REJECTED, handle(WatchAction.ToggleHabit("a1", now, "steps", done = true)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.ToggleHabit("a2", now, "gone", done = true)))

        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `a habit's number is written for the tap's day, once, and refused like a tick`() = runTest {
        coEvery { toggles.setHabitValue(any(), "water", any()) } returns DayToggles.Outcome.DONE
        coEvery { toggles.setHabitValue(any(), "steps", any()) } returns DayToggles.Outcome.AUTOMATIC
        val lateLastNight = LocalDateTime.of(2026, 12, 11, 23, 58).atZone(zone).toInstant().toEpochMilli()

        assertEquals(AckStatus.APPLIED, handle(WatchAction.SetHabitValue("a1", now, "water", 1750.0)))
        assertEquals(AckStatus.DUPLICATE, handle(WatchAction.SetHabitValue("a1", now, "water", 1750.0)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.SetHabitValue("a2", now, "steps", 9000.0)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.SetHabitValue("a3", now, "water", -1.0)))
        handle(WatchAction.SetHabitValue("a4", lateLastNight, "water", 2000.0))

        coVerify(exactly = 1) { toggles.setHabitValue(today, "water", 1750.0) }
        coVerify(exactly = 1) { toggles.setHabitValue(today.minusDays(1), "water", 2000.0) }
        coVerify(exactly = 0) { toggles.setHabitValue(any(), any(), -1.0) }
    }

    @Test
    fun `a read-only phone writes no habit's number`() = runTest {
        VaultWriteGate.readOnly = true

        assertEquals(AckStatus.READ_ONLY, handle(WatchAction.SetHabitValue("a1", now, "water", 250.0)))

        coVerify(exactly = 0) { toggles.setHabitValue(any(), any(), any()) }
    }

    @Test
    fun `a habit ticked before midnight counts for that day`() = runTest {
        val lateLastNight = LocalDateTime.of(2026, 12, 11, 23, 58).atZone(zone).toInstant().toEpochMilli()

        handle(WatchAction.ToggleHabit("a1", lateLastNight, "reading", done = true))

        coVerify { toggles.toggleHabit(today.minusDays(1), "reading", true, knownOnly = true) }
    }

    @Test
    fun `a task is toggled on today's board only`() = runTest {
        val yesterday = now - 24 * 60 * minute

        assertEquals(AckStatus.APPLIED, handle(WatchAction.ToggleTask("a1", now, "t1", done = true)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.ToggleTask("a2", yesterday, "t2", done = true)))

        coVerify(exactly = 1) { toggles.toggleTask(today, "t1", true, knownOnly = true) }
        coVerify(exactly = 0) { toggles.toggleTask(any(), "t2", any(), any()) }
    }

    @Test
    fun `a write that fails is failed, not remembered, and goes through when sent again`() = runTest {
        coEvery { toggles.toggleTask(any(), any(), any(), any()) } throws IOException("disk") andThen DayToggles.Outcome.DONE
        val tick = WatchAction.ToggleTask("a1", now, "t1", done = true)

        assertEquals(AckStatus.FAILED, handle(tick))
        assertEquals(AckStatus.APPLIED, handle(tick))
    }

    @Test
    fun `an id the disk won't keep still counts as applied`() = runTest {
        coEvery { store.markApplied(any(), any(), any()) } throws IOException("disk")

        assertEquals(AckStatus.APPLIED, handle(WatchAction.ToggleHabit("a1", now, "reading", done = true)))
    }

    @Test
    fun `a moment ahead of the phone's clock is the phone's now`() = runTest {
        val entry = slot<MoodEntry>()
        coEvery { moods.addQuickCheckIn(any(), capture(entry)) } answers { QuickCheckIn(secondArg(), written = true) }

        handle(WatchAction.LogMood("a1", now + 3 * 60 * minute, score = 3))

        assertEquals("14:30", entry.captured.time)
    }

    @Test
    fun `a check-in is the Mood widget's, with the watch's Mood Meter part and tags, and earns once`() = runTest {
        val entry = slot<MoodEntry>()
        val date = slot<LocalDate>()
        coEvery { moods.addQuickCheckIn(capture(date), capture(entry)) } answers { QuickCheckIn(secondArg(), written = true) }
        val tapped = LocalDateTime.of(2026, 12, 12, 9, 5).atZone(zone).toInstant().toEpochMilli()

        val status = handle(
            WatchAction.LogMood(
                "a1", tapped, score = 2, energy = "low", quadrant = "drained",
                feelings = listOf("tired"), tags = listOf(" Rain ", "Work", "Rain", " ")
            )
        )

        assertEquals(AckStatus.APPLIED, status)
        assertEquals(today, date.captured)
        assertEquals(
            MoodEntry(
                time = "09:05", score = 2, label = MoodEmojiSets.CLASSIC.forScore(2), activities = listOf("Rain", "Work"),
                note = null, energy = "low", quadrant = "drained", feelings = listOf("tired")
            ),
            entry.captured
        )
        coVerify(exactly = 1) { grantXp.execute(WatchActionRouter.XP_SOURCE_MOOD, XpActionType.MOOD_LOGGED) }
    }

    @Test
    fun `a check-in the day already holds earns nothing more`() = runTest {
        coEvery { moods.addQuickCheckIn(any(), any()) } answers { QuickCheckIn(secondArg(), written = false) }

        assertEquals(AckStatus.APPLIED, handle(WatchAction.LogMood("a1", now, score = 4)))

        coVerify(exactly = 0) { grantXp.execute(any(), any(), any()) }
    }

    @Test
    fun `a check-in remembers the one its day file holds, for the details that follow`() = runTest {
        coEvery { moods.addQuickCheckIn(any(), any()) } answers {
            QuickCheckIn(secondArg<MoodEntry>().copy(id = "c0ffee01"), written = false)
        }

        assertEquals(AckStatus.APPLIED, handle(WatchAction.LogMood("a1", now, score = 4)))

        coVerify { store.markApplied("a1", now, "2026-12-12/c0ffee01") }
    }

    private fun loggedOn(date: LocalDate, entry: MoodEntry) {
        every { moods.getDailyMood(date) } returns flowOf(DailyMoodData(date.toString(), listOf(entry), MoodSummary(3.0, "x")))
    }

    @Test
    fun `a check-in's details complete it on its own day through the app's fix, its face and note kept`() = runTest {
        val yesterday = today.minusDays(1)
        val logged = MoodEntry(time = "23:58", score = 3, label = "x", activities = listOf("Rain"), note = "kept", id = "c0ffee01")
        applied += "a1"
        refs["a1"] = "$yesterday/c0ffee01"
        loggedOn(yesterday, logged)
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Done(logged)

        val status = handle(
            WatchAction.MoodDetails(
                "a2", now, checkIn = "a1", energy = "medium", quadrant = "calm",
                feelings = listOf("content"), tags = listOf(" Family ", "Family")
            )
        )

        assertEquals(AckStatus.APPLIED, status)
        coVerify {
            moods.updateEntry(
                yesterday, logged, 3, listOf("Family"), "kept",
                MoodMeterChoice(MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("content"))
            )
        }
        coVerify { store.markApplied("a2", now, "") }
    }

    @Test
    fun `a part the watch left alone or named with an unknown key keeps the check-in's, an emptied one empties`() = runTest {
        val logged = MoodEntry(
            time = "14:30", score = 2, label = "x", activities = listOf("Work"), id = "c0ffee01",
            energy = "low", quadrant = "drained", feelings = listOf("tired")
        )
        applied += "a1"
        refs["a1"] = "$today/c0ffee01"
        loggedOn(today, logged)
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Done(logged)

        handle(WatchAction.MoodDetails("a2", now, checkIn = "a1", energy = "sparkling", tags = emptyList()))

        coVerify {
            moods.updateEntry(today, logged, 2, emptyList(), null, MoodMeterChoice(MoodEnergy.LOW, MoodQuadrant.DRAINED, listOf("tired")))
        }
    }

    @Test
    fun `details for a check-in this phone's ledger doesn't hold are rejected, never held for 14 days`() = runTest {
        // The watch sends details only once their check-in was answered: an unknown one was lost on one side.
        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a2", now, checkIn = "a1", energy = "low")))

        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `details for a check-in gone from the phone are rejected, a day file that won't write is failed`() = runTest {
        val logged = MoodEntry(time = "14:30", score = 4, label = "x", activities = emptyList(), id = "c0ffee01")
        applied += "a1"
        refs["a1"] = "$today/c0ffee01"
        every { moods.getDailyMood(today) } returns flowOf(null)

        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a2", now, checkIn = "a1", energy = "low")))

        loggedOn(today, logged.copy(id = "0ther001"))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a3", now, checkIn = "a1", energy = "low")))

        loggedOn(today, logged)
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Changed
        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a4", now, checkIn = "a1", energy = "low")))

        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Failed
        assertEquals(AckStatus.FAILED, handle(WatchAction.MoodDetails("a5", now, checkIn = "a1", energy = "low")))

        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `the mode cycles from the one the watch showed, else from the phone's`() = runTest {
        coEvery { modes.setManualModeChosenAt(any(), any(), any()) } returns true
        val tapped = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)

        assertEquals(AckStatus.APPLIED, handle(WatchAction.CycleMode("a1", now, from = WatchModeKeys.OFF)))
        coVerify { modes.setManualModeChosenAt(ContextMode.WORK, tapped, tapped) }

        handle(WatchAction.CycleMode("a2", now))
        coVerify { modes.setManualModeChosenAt(ContextMode.OFF, any(), any()) }

        handle(WatchAction.CycleMode("a3", now, from = "holiday"))
        coVerify(exactly = 2) { modes.setManualModeChosenAt(ContextMode.OFF, any(), any()) }
        coVerify(exactly = 0) { modes.setManualMode(any()) }
    }

    @Test
    fun `a mode chosen at a tap that would have ended by now changes nothing`() = runTest {
        val tapped = now - 90 * minute
        coEvery { modes.setManualModeChosenAt(any(), any(), any()) } returns false

        assertEquals(AckStatus.REJECTED, handle(WatchAction.CycleMode("a1", tapped, from = WatchModeKeys.WORK)))

        coVerify {
            modes.setManualModeChosenAt(
                ContextMode.PERSONAL,
                LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(tapped), zone),
                LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
            )
        }
        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `focus starts at the tap, unless hidden in the mode, running already, or already over`() = runTest {
        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartFocus("a1", now, 25)))
        coVerify(exactly = 1) { focus.start(25, now) }
        coVerify(exactly = 0) { focus.step(any()) }

        coEvery { focus.current() } returns FocusSession(now, 25)
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartFocus("a2", now, 50)))

        coEvery { focus.current() } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartFocus("a3", now - 26 * minute, 25)))

        coEvery { modes.currentVisibility() } returns Visibility(mode = ContextMode.OFF, hiddenBlocks = setOf(ModeBlocks.FOCUS))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartFocus("a4", now, 25)))

        coVerify(exactly = 1) { focus.start(any(), any()) }
    }

    @Test
    fun `a session over by time ends first, as its last step would, and the watch's start goes through`() = runTest {
        // 14.1 review: the 25 minutes are over, the worker's last step hasn't run yet.
        coEvery { focus.current() } returns FocusSession(now - 30 * minute, 25) andThen null

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartFocus("a1", now, 25)))
        coVerifyOrder {
            focus.step(now)
            focus.start(25, now)
        }
    }

    @Test
    fun `a game whose Still playing went unanswered ends first, and the watch's start goes through`() = runTest {
        val page = mockk<GamePage>()
        coEvery { games.defaultPage(any()) } returns page
        coEvery { games.start(page, any(), any(), any(), any(), any()) } returns GameNightOutcome.NONE
        val started = now - 4 * 60 * minute
        every { games.runningCheck } returns flowOf(SessionCheck(started, nextAskAt = now, askedAt = now - GameSessionGuard.ANSWER_MS - minute))
        coEvery { games.current() } returns RunningGame(started, "Games/A/A.md") andThen null andThen RunningGame(now, "Games/A/A.md")

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartGame("g1", now)))
        coVerifyOrder {
            games.check(now, any())
            games.start(page, now = now, zone = any(), onlyWhenIdle = true, exactStart = now)
        }

        // Asked but not overdue: still running, refused, and nothing ended.
        every { games.runningCheck } returns flowOf(SessionCheck(started, nextAskAt = now, askedAt = now - minute))
        coEvery { games.current() } returns RunningGame(started, "Games/A/A.md")
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("g2", now)))
        coVerify(exactly = 1) { games.check(any(), any()) }
    }

    @Test
    fun `a focus start sent late keeps its moment and its bar follows the clock at once`() = runTest {
        val tapped = now - 10 * minute

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartFocus("a1", tapped, 50)))

        coVerify { focus.start(50, tapped) }
        coVerify { focus.step(now) }
    }

    @Test
    fun `focus stops only the session the watch showed`() = runTest {
        coEvery { focus.current() } returns FocusSession(now - 5 * minute, 25)

        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopFocus("a1", now, startedAt = now - 60 * minute)))
        coVerify(exactly = 0) { focus.stop() }

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StopFocus("a2", now, startedAt = now - 5 * minute)))
        coVerify(exactly = 1) { focus.stop() }
    }

    @Test
    fun `a game starts on the game played last, only while none runs, at the tap exactly`() = runTest {
        val page = mockk<GamePage>()
        val tapped = now - 20 * minute - 7_000L
        coEvery { games.defaultPage(zone) } returns page
        coEvery { games.start(page, any(), any(), any(), any(), any()) } returns GameNightOutcome.NONE
        coEvery { games.current() } returns null andThen RunningGame(tapped, "Games/A/A.md")

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartGame("a1", tapped)))
        coVerify { games.start(page, now = now, zone = zone, onlyWhenIdle = true, exactStart = tapped) }
        coVerify { store.markApplied("a1", now, "start:$tapped") }

        coEvery { games.current() } returns RunningGame(now, "Games/A/A.md")
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("a2", now - minute)))
    }

    @Test
    fun `a start names the game the watch showed by its key, refused once that page is gone`() = runTest {
        val shown = mockk<GamePage> { every { path } returns "Games/B/B.md" }
        val other = mockk<GamePage> { every { path } returns "Games/A/A.md" }
        coEvery { gamesRepository.pages() } returns listOf(other, shown)
        coEvery { games.start(shown, any(), any(), any(), any(), any()) } returns GameNightOutcome.NONE
        coEvery { games.current() } returns null andThen RunningGame(now, "Games/B/B.md")

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartGame("a1", now, page = WatchGameKeys.of("Games/B/B.md"))))
        coVerify { games.start(shown, now = now, zone = zone, onlyWhenIdle = true, exactStart = now) }
        coVerify(exactly = 0) { games.defaultPage(any()) }

        coEvery { games.current() } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("a2", now, page = WatchGameKeys.of("Games/Gone/Gone.md"))))
        coVerify(exactly = 1) { games.start(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a game start sent again for the session it began is applied again, a stale one rejected`() = runTest {
        val tapped = now - 30 * minute
        coEvery { games.current() } returns RunningGame(tapped, "Games/A/A.md")
        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartGame("a1", tapped)))
        coVerify { store.markApplied("a1", now, "start:$tapped") }

        coEvery { games.current() } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("a2", now - 13 * 60 * minute)))
        coVerify(exactly = 0) { games.start(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `no game to start, or a start that didn't happen, is rejected`() = runTest {
        coEvery { games.defaultPage(zone) } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("a1", now)))

        val page = mockk<GamePage>()
        coEvery { games.defaultPage(zone) } returns page
        coEvery { games.start(page, any(), any(), any(), any(), any()) } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StartGame("a2", now)))
    }

    @Test
    fun `a game stops at the tap, only the session the watch showed`() = runTest {
        val start = now - 90 * minute
        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md") andThen null

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StopGame("a1", now - 2 * minute, startedAt = start)))

        coVerify { games.stop(now = now, zone = zone, endAt = now - 2 * minute) }
    }

    @Test
    fun `a game session that couldn't be saved keeps running and is failed, to be sent again`() = runTest {
        val start = now - 90 * minute
        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md")

        assertEquals(AckStatus.FAILED, handle(WatchAction.StopGame("a1", now, startedAt = start)))
        coVerify(exactly = 0) { store.markApplied(any(), any(), any()) }
    }

    @Test
    fun `a stop for another session, or for none, is rejected, and a plain stop with none is done`() = runTest {
        coEvery { games.current() } returns RunningGame(now - 10 * minute, "Games/B/B.md")
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("a1", now, startedAt = now - 90 * minute)))

        coEvery { games.current() } returns null
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("a2", now, startedAt = now - 90 * minute)))
        assertEquals(AckStatus.APPLIED, handle(WatchAction.StopGame("a3", now)))

        coVerify(exactly = 0) { games.stop(any(), any(), any()) }
    }

    @Test
    fun `Keep playing answers only the session the watch showed`() = runTest {
        val start = now - 3 * 60 * minute
        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md")

        assertEquals(AckStatus.REJECTED, handle(WatchAction.KeepPlaying("a1", now, startedAt = start - minute)))
        assertEquals(AckStatus.APPLIED, handle(WatchAction.KeepPlaying("a2", now, startedAt = start)))

        coVerify(exactly = 1) { games.keepPlaying(now) }
    }

    @Test
    fun `an action older than the ledger keeps ids is rejected, never applied`() = runTest {
        val old = now - AppliedIds.MAX_AGE_MS - minute

        assertEquals(AckStatus.REJECTED, handle(WatchAction.ToggleHabit("a1", old, "reading", done = true)))
        assertEquals(AckStatus.REJECTED, handle(WatchAction.LogMood("a2", old, score = 3)))

        coVerify(exactly = 0) { toggles.toggleHabit(any(), any(), any(), any()) }
        coVerify(exactly = 0) { moods.addQuickCheckIn(any(), any()) }
    }

    @Test
    fun `a check-in the disk won't keep is failed, and its resend keeps it without a second check-in`() = runTest {
        coEvery { moods.addQuickCheckIn(any(), any()) } answers {
            QuickCheckIn(secondArg<MoodEntry>().copy(id = "c0ffee01"), written = true)
        } andThenAnswer {
            QuickCheckIn(secondArg<MoodEntry>().copy(id = "c0ffee01"), written = false)
        }
        coEvery { store.markApplied(any(), any(), any()) } throws IOException("disk") andThenAnswer {
            applied += firstArg<String>()
            refs[firstArg()] = thirdArg()
        }

        assertEquals(AckStatus.FAILED, handle(WatchAction.LogMood("a1", now, score = 4)))
        assertEquals(AckStatus.APPLIED, handle(WatchAction.LogMood("a1", now, score = 4)))

        assertEquals("2026-12-12/c0ffee01", refs["a1"])
        coVerify(exactly = 1) { grantXp.execute(WatchActionRouter.XP_SOURCE_MOOD, any()) }
    }

    @Test
    fun `details for a check-in applied with nothing to name are rejected, never sent again`() = runTest {
        applied += "a1"
        refs["a1"] = ""

        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a2", now, checkIn = "a1", energy = "low")))
        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `details whose face was changed on the phone are rejected, an emptied pick clears its part`() = runTest {
        val logged = MoodEntry(
            time = "14:30", score = 3, label = "x", activities = listOf("Work"), id = "c0ffee01",
            energy = "medium", quadrant = "calm"
        )
        applied += "a1"
        refs["a1"] = "$today/c0ffee01"
        loggedOn(today, logged)
        coEvery { moods.updateEntry(any(), any(), any(), any(), any(), any()) } returns MoodWrite.Done(logged)

        assertEquals(AckStatus.REJECTED, handle(WatchAction.MoodDetails("a2", now, checkIn = "a1", energy = "low", score = 4)))
        coVerify(exactly = 0) { moods.updateEntry(any(), any(), any(), any(), any(), any()) }

        assertEquals(AckStatus.APPLIED, handle(WatchAction.MoodDetails("a3", now, checkIn = "a1", energy = "", quadrant = "", score = 3)))
        coVerify { moods.updateEntry(today, logged, 3, listOf("Work"), null, MoodMeterChoice(null, null, emptyList())) }
    }

    @Test
    fun `a stop or a keep names its session by the watch's own start action`() = runTest {
        val start = now - 40 * minute
        applied += "s1"
        refs["s1"] = "start:$start"
        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md")

        assertEquals(AckStatus.APPLIED, handle(WatchAction.KeepPlaying("k1", now, startId = "s1")))
        coVerify(exactly = 1) { games.keepPlaying(now) }

        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md") andThen null
        assertEquals(AckStatus.APPLIED, handle(WatchAction.StopGame("x1", now - minute, startId = "s1")))
        coVerify { games.stop(now = now, zone = zone, endAt = now - minute) }
    }

    @Test
    fun `a stop naming a start this ledger doesn't hold, or one applied with no start kept, is rejected`() = runTest {
        coEvery { games.current() } returns RunningGame(now - 10 * minute, "Games/A/A.md")
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("x1", now, startId = "s1")))

        applied += "s2"
        refs["s2"] = ""
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("x2", now, startId = "s2")))

        applied += "s3"
        refs["s3"] = "start:${now - 90 * minute}"
        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("x3", now, startId = "s3")))
        coVerify(exactly = 0) { games.stop(any(), any(), any()) }
    }

    @Test
    fun `a stop tapped before its session began is rejected, never a session of nothing`() = runTest {
        val start = now - 10 * minute
        coEvery { games.current() } returns RunningGame(start, "Games/A/A.md")

        assertEquals(AckStatus.REJECTED, handle(WatchAction.StopGame("x1", start - minute)))
        coVerify(exactly = 0) { games.stop(any(), any(), any()) }
    }

    @Test
    fun `a focus start sent again is applied again, and a stop names it by its start action`() = runTest {
        coEvery { focus.current() } returns FocusSession(now - 5 * minute, 25)

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StartFocus("f1", now - 5 * minute, 25)))
        coVerify(exactly = 0) { focus.start(any(), any()) }
        coVerify { store.markApplied("f1", now, "start:${now - 5 * minute}") }

        assertEquals(AckStatus.APPLIED, handle(WatchAction.StopFocus("f2", now, startId = "f1")))
        coVerify(exactly = 1) { focus.stop() }
    }
    private fun focusDone(canLog: Boolean = true) = SessionPrompts.focusDone(
        startMillis = now - 50 * minute, minutes = 50, notes = listOf("30_Areas/Plan.md", "00_Inbox/Idea.md"),
        canLog = canLog, now = now, zone = zone
    )

    @Test
    fun `a prompt cleared on the watch takes the phone's copy and the prompt away`() = runTest {
        val kept = focusDone()
        coEvery { copies.kept(kept.prompt.id) } returns kept

        val status = router.handle(WatchAction.Prompt("p1", now, prompt = kept.prompt.id), now, zone)

        assertEquals(AckStatus.APPLIED, status)
        coVerify(exactly = 1) { copies.cancelPhoneCopy(kept.prompt) }
        coVerify(exactly = 1) { copies.withdraw(kept.prompt.id) }
    }

    @Test
    fun `Log it from the watch logs Focus done's notes at the tap, as the phone's button does`() = runTest {
        val kept = focusDone()
        coEvery { copies.kept(kept.prompt.id) } returns kept
        val tap = now - 2 * minute

        val status = router.handle(WatchAction.Prompt("p2", tap, prompt = kept.prompt.id, choice = SessionPrompts.CHOICE_LOG), now, zone)

        assertEquals(AckStatus.APPLIED, status)
        coVerify(exactly = 1) {
            focus.log(50, listOf("30_Areas/Plan.md", "00_Inbox/Idea.md"), LocalDateTime.of(2026, 12, 12, 14, 28))
        }
    }

    @Test
    fun `a prompt gone from the phone, a step it moved past or a choice it doesn't offer is rejected`() = runTest {
        val kept = focusDone(canLog = false)
        coEvery { copies.kept(kept.prompt.id) } returns kept
        coEvery { copies.kept("gone") } returns null

        assertEquals(AckStatus.REJECTED, router.handle(WatchAction.Prompt("p3", now, prompt = "gone"), now, zone))
        assertEquals(AckStatus.REJECTED, router.handle(WatchAction.Prompt("p4", now, prompt = kept.prompt.id, step = "energy"), now, zone))
        assertEquals(
            AckStatus.REJECTED,
            router.handle(WatchAction.Prompt("p5", now, prompt = kept.prompt.id, choice = SessionPrompts.CHOICE_LOG), now, zone)
        )
        coVerify(exactly = 0) { focus.log(any(), any(), any()) }
        coVerify(exactly = 0) { copies.withdraw(any()) }
    }

    @Test
    fun `a choice that sends a 14_0 kind never comes as an answer`() = runTest {
        val kept = SessionPrompts.stillPlaying("Hades", now - 3 * 60 * minute, now, now + 60 * minute, now, zone)
        coEvery { copies.kept(kept.prompt.id) } returns kept

        assertEquals(AckStatus.REJECTED, router.handle(WatchAction.Prompt("p6", now, prompt = kept.prompt.id, choice = "keep"), now, zone))
    }
    @Test
    fun `the check-in's answers are its own to apply, a clear takes both copies away, and a tap after its end counts for nothing`() = runTest {
        val asked = CheckInPrompts.asked(MoodEmojiSets.CLASSIC, MoodScoreWords.DEFAULT, now, zone)
        coEvery { copies.kept(asked.prompt.id) } returns asked
        coEvery { checkIn.answer(asked, any(), any()) } returns AckStatus.APPLIED
        val face = WatchAction.Prompt("c1", now, prompt = asked.prompt.id, step = "mood", choice = "4")

        assertEquals(AckStatus.APPLIED, router.handle(face, now, zone))
        coVerify(exactly = 1) { checkIn.answer(asked, face, LocalDateTime.of(2026, 12, 12, 14, 30)) }

        assertEquals(AckStatus.APPLIED, router.handle(WatchAction.Prompt("c2", now, prompt = asked.prompt.id, step = "mood"), now, zone))
        coVerify(exactly = 1) { copies.cancelPhoneCopy(asked.prompt) }
        coVerify(exactly = 1) { copies.withdraw(asked.prompt.id) }

        val late = asked.prompt.endsAt!!
        assertEquals(AckStatus.REJECTED, router.handle(WatchAction.Prompt("c3", late, prompt = asked.prompt.id, step = "mood", choice = "2"), late + minute, zone))
        coVerify(exactly = 1) { checkIn.answer(any(), any(), any()) }
    }
}
