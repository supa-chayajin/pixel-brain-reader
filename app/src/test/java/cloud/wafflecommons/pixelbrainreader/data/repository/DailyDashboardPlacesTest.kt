package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.ai.BriefingGenerator
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** 15.0's EC: a day's places changed on the board, each once, never on a device that doesn't write. */
class DailyDashboardPlacesTest {

    private val day = LocalDate.of(2026, 12, 19)
    private val dashboardDao = mockk<DailyDashboardDao>(relaxed = true)
    private var board: DailyDashboardEntity? = null

    private val repository = DailyDashboardRepository(
        dashboardDao = dashboardDao,
        scratchDao = mockk(relaxed = true),
        fileRepository = mockk(relaxed = true),
        briefingGenerator = mockk<BriefingGenerator>(relaxed = true),
        weatherRepository = mockk<WeatherRepository>(relaxed = true),
        gratitudeDao = mockk(relaxed = true),
        widgetUpdateManager = mockk(relaxed = true),
        pushScheduler = mockk(relaxed = true),
        healthMetricsRepository = mockk(relaxed = true),
        recoveryRepository = mockk(relaxed = true),
        gameTimeline = dagger.Lazy { cloud.wafflecommons.pixelbrainreader.data.games.GameTimelineSource { emptyList() } }
    )

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        coEvery { dashboardDao.getDashboard(day) } answers { board }
        coEvery { dashboardDao.insertDashboard(any()) } answers {
            if (board == null) board = firstArg()
        }
        coEvery { dashboardDao.updatePlaces(day, any()) } answers {
            board = board?.copy(places = secondArg())
        }
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `the first place of a day creates its board, a second one joins it, a repeat changes nothing`() = runTest {
        assertTrue(repository.addPlace(day, "Marseille · Le Panier"))
        assertTrue(repository.addPlace(day, "Paris"))
        assertFalse(repository.addPlace(day, "marseille · le panier"))

        coVerify(exactly = 1) { dashboardDao.insertDashboard(DailyDashboardEntity(date = day)) }
        assertTrue(board?.places == "Marseille · Le Panier\nParis")
    }

    @Test
    fun `a wrong place is removed by its name, and an unknown one changes nothing`() = runTest {
        board = DailyDashboardEntity(date = day, places = "Marseille · Le Panier\nParis")

        assertTrue(repository.removePlace(day, "Paris"))
        assertFalse(repository.removePlace(day, "Lyon"))

        assertTrue(board?.places == "Marseille · Le Panier")
    }

    @Test
    fun `a day without a board has nothing to remove`() = runTest {
        assertFalse(repository.removePlace(day, "Paris"))
        coVerify(exactly = 0) { dashboardDao.updatePlaces(any(), any()) }
    }

    @Test
    fun `a device that doesn't write the board records and removes nothing`() = runTest {
        VaultWriteGate.readOnly = true
        board = DailyDashboardEntity(date = day, places = "Paris")

        assertFalse(repository.addPlace(day, "Marseille"))
        assertFalse(repository.removePlace(day, "Paris"))

        coVerify(exactly = 0) { dashboardDao.updatePlaces(any(), any()) }
        coVerify(exactly = 0) { dashboardDao.insertDashboard(any()) }
    }
}
