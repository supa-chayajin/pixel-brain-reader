package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.Context
import android.service.quicksettings.TileService
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklist
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklistSource
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.LastSync
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** The shade is asked to look again at the tiles it keeps the words of (15.1's QT): when they change, and only then. */
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveTilesTest {

    private val scope = CoroutineScope(UnconfinedTestDispatcher() + Job())
    private val preferences: UserPreferencesRepository = mockk(relaxed = true)
    private val clock: AppClock = mockk()
    private val source: DayChecklistSource = mockk()
    private val modes: ModesRepository = mockk()
    private val glance: SyncGlance = mockk()
    private val coordinator = GitSyncCoordinator()

    private val inShade = MutableStateFlow(emptySet<String>())
    private val today = MutableStateFlow(LocalDate.of(2026, 12, 30))
    private val visibility = MutableStateFlow(Visibility())
    private val sync = MutableStateFlow(SyncGlance.Now(syncing = false, need = null, last = null))
    private val board = MutableStateFlow(emptyList<DailyTaskEntity>())
    private val asked = mutableListOf<String>()

    @Before
    fun setup() {
        mockkStatic(TileService::class)
        every { TileService.requestListeningState(any(), any()) } answers { asked += "asked" }
        every { preferences.tilesInShade } returns inShade
        every { clock.today } returns today
        every { modes.visibility } returns visibility
        every { glance.now() } returns sync
        every { source.of(any()) } answers {
            val day = firstArg<LocalDate>()
            flow { board.collect { emit(DayChecklist(day, emptyList(), it)) } }
        }
        ActiveTiles(mockk<Context>(relaxed = true), preferences, clock, source, modes, glance, coordinator, scope).start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        unmockkStatic(TileService::class)
    }

    private fun task(id: String, done: Boolean = false, label: String = id) = DailyTaskEntity(id = id, scheduledDate = "2026-12-30", label = label, isDone = done)

    private fun asks(during: () -> Unit): Int {
        val before = asked.size
        during()
        return asked.size - before
    }

    @Test
    fun `a tile that isn't in the shade is never asked for`() {
        assertEquals(0, asks {
            board.value = listOf(task("a"))
            visibility.value = Visibility(screenShareSafe = true)
            sync.value = sync.value.copy(syncing = true)
            today.value = today.value.plusDays(1)
            inShade.value = setOf("calendar", "mood", "mode")
        })
    }

    @Test
    fun `added, then asked at each change of what it says, and no other`() {
        assertEquals("its first words", 1, asks { inShade.value = setOf("today") })
        assertEquals(1, asks { board.value = listOf(task("a"), task("b")) })
        assertEquals("the same count", 0, asks { board.value = listOf(task("a", label = "renamed"), task("c")) })
        assertEquals(1, asks { board.value = listOf(task("a", done = true), task("c")) })
        assertEquals("another tile's", 0, asks { sync.value = sync.value.copy(syncing = true) })
        assertEquals("gone from the shade", 0, asks { inShade.value = emptySet(); board.value = emptyList() })
    }

    @Test
    fun `the sync and share safe tiles follow theirs, the day's change included`() {
        inShade.value = setOf("sync", "share_safe")
        assertEquals(1, asks { sync.value = sync.value.copy(syncing = true) })
        assertEquals(1, asks { visibility.value = Visibility(screenShareSafe = true) })
        assertEquals("yesterday's hour becomes a date", 1, asks { today.value = today.value.plusDays(1) })
    }

    @Test
    fun `the end of a sync is kept, whatever ran it`() {
        coordinator.syncEnded(ok = false, atMillis = 12)
        coordinator.syncEnded(ok = true, atMillis = 34)
        coVerify(exactly = 1) { preferences.setLastSync(LastSync(false, 12)) }
        coVerify(exactly = 1) { preferences.setLastSync(LastSync(true, 34)) }
    }
}
