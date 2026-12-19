package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class PlaceRecorderTest {

    private val today = LocalDate.of(2026, 12, 19)
    private val home = HomeSpot(45.0, 5.0, accuracyMeters = 15f)
    private val paris = PlaceFix(48.8566, 2.3522, accuracyMeters = 30f)

    private var clock = 1_800_000_000_000L
    private val switchedOn = MutableStateFlow(true)
    private val lastLook = MutableStateFlow(0L)
    private val removed = MutableStateFlow(emptySet<String>())
    private var mode: ContextMode? = ContextMode.PERSONAL
    private var homeSpot: HomeSpot? = home

    private val locator = FakeLocator()
    private val dashboard = mockk<DailyDashboardRepository>()
    private val preferences = mockk<UserPreferencesRepository>()
    private val modes = mockk<ModesRepository>()
    private val secrets = mockk<SecretManager>()
    private val appClock = mockk<AppClock>()

    private fun recorder(scope: TestScope) = PlaceRecorder(locator, secrets, preferences, modes, dashboard, appClock, scope).also {
        it.now = { clock }
        it.elapsed = { clock }
        it.io = kotlin.coroutines.EmptyCoroutineContext
    }

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        every { preferences.places } returns switchedOn
        every { preferences.placesLastLook } returns lastLook
        coEvery { preferences.setPlacesLastLook(any()) } answers { lastLook.value = firstArg() }
        every { preferences.placesRemoved } returns removed
        coEvery { preferences.rememberPlaceRemoved(any(), any()) } answers { removed.value = removed.value + secondArg<String>() }
        coEvery { dashboard.removePlace(any(), any()) } returns true
        coEvery { modes.currentConfig() } returns ModesConfig()
        coEvery { modes.modeAtPostTime() } answers { mode }
        every { secrets.homeSpot() } answers { homeSpot }
        every { appClock.today } returns MutableStateFlow(today)
        every { appClock.isInForeground } returns MutableStateFlow(true)
        coEvery { dashboard.addPlace(today, any()) } returns true
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `away from home the place joins today's board, and the look is counted before the phone looks`() = runTest {
        val outcome = recorder(this).recordIfDue(today)

        assertEquals(PlaceOutcome.Recorded("Paris · Le Marais"), outcome)
        coVerify { dashboard.addPlace(today, "Paris · Le Marais") }
        assertEquals(clock, lastLook.value)
    }

    @Test
    fun `the approximate grant names the city only`() = runTest {
        locator.precise = false

        assertEquals(PlaceOutcome.Recorded("Paris"), recorder(this).recordIfDue(today))
    }

    @Test
    fun `at home nothing is recorded, and the next look waits its 15 minutes`() = runTest {
        locator.fix = PlaceFix(45.0009, 4.9997, 10f)
        val recorder = recorder(this)

        assertEquals(PlaceOutcome.AtHome, recorder.recordIfDue(today))
        clock += 5 * 60_000
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.TOO_SOON), recorder.recordIfDue(today))
        coVerify(exactly = 0) { dashboard.addPlace(any(), any()) }
        assertEquals(1, locator.fixes)
    }

    @Test
    fun `a look that finds nothing still waits, then the next one records`() = runTest {
        locator.fix = null
        val recorder = recorder(this)

        assertEquals(PlaceOutcome.NoFix, recorder.recordIfDue(today))
        clock += PlaceRules.LOOK_GAP_MS
        locator.fix = paris
        assertEquals(PlaceOutcome.Recorded("Paris · Le Marais"), recorder.recordIfDue(today))
    }

    @Test
    fun `a spot the Geocoder can't name records nothing`() = runTest {
        locator.parts = null

        assertEquals(PlaceOutcome.NoName, recorder(this).recordIfDue(today))
        coVerify(exactly = 0) { dashboard.addPlace(any(), any()) }
    }

    @Test
    fun `nothing is asked of the phone while a rule says no`() = runTest {
        val recorder = recorder(this)

        switchedOn.value = false
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.OFF), recorder.recordIfDue(today))
        switchedOn.value = true

        mode = ContextMode.WORK
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.WORK), recorder.recordIfDue(today))
        mode = null
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.WORK), recorder.recordIfDue(today))
        mode = ContextMode.PERSONAL

        homeSpot = null
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.NO_HOME), recorder.recordIfDue(today))
        homeSpot = home

        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.NOT_TODAY), recorder.recordIfDue(today.minusDays(1)))

        VaultWriteGate.readOnly = true
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.NOT_THE_PHONE), recorder.recordIfDue(today))

        assertEquals(0, locator.fixes)
        assertEquals(0L, lastLook.value)
    }

    @Test
    fun `a day with the child records nothing`() = runTest {
        // Home the nights of 14 to 20 December: the child woke up at home today.
        val custody = CustodySchedule(
            enabled = true,
            children = listOf(CustodyChild(id = "a1b2c3d4", start = "2026-12-14", nights = "11111110000000"))
        )
        coEvery { modes.currentConfig() } returns ModesConfig(custody = custody)

        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.CHILD_DAY), recorder(this).recordIfDue(today))
        assertEquals(0, locator.fixes)
        assertEquals(0L, lastLook.value)
    }

    @Test
    fun `the switch off reads neither the mode nor the home spot, and Daily's next keystrokes wait`() = runTest {
        switchedOn.value = false
        val recorder = recorder(this)

        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()

        verify(exactly = 1) { preferences.places }
        coVerify(exactly = 0) { modes.modeAtPostTime() }
        verify(exactly = 0) { secrets.homeSpot() }

        clock += PlaceRecorder.QUIET_MS
        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        verify(exactly = 2) { preferences.places }
    }

    @Test
    fun `a look that fails waits too, so Daily's next keystrokes start nothing`() = runTest {
        every { secrets.homeSpot() } throws SecurityException("keystore")
        val recorder = recorder(this)

        assertEquals(PlaceOutcome.NoFix, recorder.recordIfDue(today))
        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { secrets.homeSpot() }

        clock += PlaceRecorder.QUIET_MS
        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        verify(exactly = 2) { secrets.homeSpot() }
        assertEquals(0, locator.fixes)
    }

    @Test
    fun `a mode switched to Work while the phone looked records nothing`() = runTest {
        locator.onFix = { mode = ContextMode.WORK }

        // Stopped once the phone had looked: logged as a look, at info level.
        assertEquals(PlaceOutcome.Skipped(PlaceRules.Decision.WORK, afterLook = true), recorder(this).recordIfDue(today))
        coVerify(exactly = 0) { dashboard.addPlace(any(), any()) }
    }

    @Test
    fun `a place removed from the day on Daily is never recorded again that day`() = runTest {
        val recorder = recorder(this)

        assertEquals(true, recorder.removeFromDay(today, "paris · le marais"))
        coVerify { dashboard.removePlace(today, "paris · le marais") }

        assertEquals(PlaceOutcome.RemovedToday("Paris · Le Marais"), recorder.recordIfDue(today))
        coVerify(exactly = 0) { dashboard.addPlace(any(), any()) }
    }

    @Test
    fun `a place removed while the phone records it is gone, never added back`() = runTest {
        val board = mutableSetOf<String>()
        val adding = CompletableDeferred<Unit>()
        coEvery { dashboard.addPlace(today, any()) } coAnswers {
            adding.await()
            board.add(secondArg())
        }
        coEvery { dashboard.removePlace(today, any()) } answers {
            val name = secondArg<String>()
            board.removeAll { DayPlaces.same(it, name) }
        }
        val recorder = recorder(this)

        val look = async { recorder.recordIfDue(today) }
        testScheduler.advanceUntilIdle()
        // The look waits in the board's write: the removal waits for it, never slipping in between.
        val removal = async { recorder.removeFromDay(today, "Paris · Le Marais") }
        testScheduler.advanceUntilIdle()
        assertEquals(emptySet<String>(), removed.value)

        adding.complete(Unit)
        assertEquals(PlaceOutcome.Recorded("Paris · Le Marais"), look.await())
        assertEquals(true, removal.await())
        assertEquals(emptySet<String>(), board)
    }

    @Test
    fun `another device removes nothing`() = runTest {
        VaultWriteGate.readOnly = true

        assertEquals(false, recorder(this).removeFromDay(today, "Paris"))
        coVerify(exactly = 0) { dashboard.removePlace(any(), any()) }
        assertEquals(emptySet<String>(), removed.value)
    }

    @Test
    fun `a place the day already has is said so`() = runTest {
        coEvery { dashboard.addPlace(today, any()) } returns false

        assertEquals(PlaceOutcome.AlreadyThere("Paris · Le Marais"), recorder(this).recordIfDue(today))
    }

    @Test
    fun `a write on another device, on a past day or while quiet launches nothing`() = runTest {
        val recorder = recorder(this)

        VaultWriteGate.readOnly = true
        recorder.onDailyWrite(today)
        VaultWriteGate.readOnly = false
        recorder.onDailyWrite(today.minusDays(1))
        testScheduler.advanceUntilIdle()
        assertEquals(0, locator.fixes)

        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        assertEquals(1, locator.fixes)

        // Quiet for 15 minutes: the next keystrokes launch nothing.
        recorder.onDailyWrite(today)
        testScheduler.advanceUntilIdle()
        assertEquals(1, locator.fixes)
    }

    private inner class FakeLocator : PlaceLocator {
        var precise = true
        var fix: PlaceFix? = paris
        var parts: PlaceParts? = PlaceParts(locality = "Paris", subLocality = "Le Marais", thoroughfare = "Rue des Archives")
        var fixes = 0
        var onFix: () -> Unit = {}

        override fun hasPermission(): Boolean = true
        override fun hasPrecisePermission(): Boolean = precise
        override suspend fun currentFix(): PlaceFix? {
            fixes++
            onFix()
            return fix
        }
        override suspend fun partsAt(fix: PlaceFix): PlaceParts? = parts
    }
}
