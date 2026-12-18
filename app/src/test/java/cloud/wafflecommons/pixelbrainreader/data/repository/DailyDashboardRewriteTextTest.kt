package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.games.GameTimelineSource
import cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.GratitudeDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.GratitudeEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** 15.0's MV: a move's links in today's note change in the board Room holds, which the burn writes back. */
class DailyDashboardRewriteTextTest {

    private val dashboardDao: DailyDashboardDao = mockk(relaxed = true)
    private val gratitudeDao: GratitudeDao = mockk(relaxed = true)
    private val fileRepository: FileRepository = mockk(relaxed = true)
    private val repository = DailyDashboardRepository(
        dashboardDao = dashboardDao,
        scratchDao = mockk(relaxed = true),
        fileRepository = fileRepository,
        briefingGenerator = mockk(relaxed = true),
        weatherRepository = mockk(relaxed = true),
        gratitudeDao = gratitudeDao,
        widgetUpdateManager = mockk(relaxed = true),
        pushScheduler = mockk(relaxed = true),
        healthMetricsRepository = mockk(relaxed = true),
        recoveryRepository = mockk(relaxed = true),
        gameTimeline = dagger.Lazy { GameTimelineSource { emptyList() } }
    )

    // A past day: the burn reads no active scrap for it.
    private val date = LocalDate.of(2026, 12, 1)
    private val rewrite: (String) -> String? = { text -> text.replace("[[Old]]", "[[New]]").takeIf { it != text } }

    @Test
    fun `no board in Room gives null and writes nothing`() = runBlocking {
        coEvery { dashboardDao.getDashboard(date) } returns null

        assertNull(repository.rewriteText(date, rewrite))
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
    }

    @Test
    fun `each text naming the moved note changes in Room, then the day's note is burned`() = runBlocking {
        coEvery { dashboardDao.getDashboard(date) } returns
            DailyDashboardEntity(date = date, dailyMantra = "calm", ideasContent = "see [[Old]]", notesContent = "")
        val entry = TimelineEntryEntity(id = "t1", date = date, time = LocalTime.of(9, 0), content = "met about [[Old]]")
        coEvery { dashboardDao.getTimelineSnapshot(date) } returns listOf(entry, entry.copy(id = "t2", content = "lunch"))
        val task = DailyTaskEntity(id = "k1", scheduledDate = "2026-12-01", label = "read [[Old]]")
        coEvery { dashboardDao.getTasksSnapshot(date) } returns listOf(task)
        val thanks = GratitudeEntity(id = "g1", date = "2026-12-01", content = "[[Old]] helped")
        coEvery { gratitudeDao.getGratitudesForDateOneShot("2026-12-01") } returns listOf(thanks)

        assertEquals(true, repository.rewriteText(date, rewrite))

        coVerify(exactly = 1) { dashboardDao.updateIdeas(date, "see [[New]]") }
        coVerify(exactly = 0) { dashboardDao.updateMantra(any(), any()) }
        coVerify(exactly = 0) { dashboardDao.updateNotes(any(), any()) }
        coVerify(exactly = 1) { dashboardDao.insertTimelineEntry(any()) }
        coVerify { dashboardDao.insertTimelineEntry(entry.copy(content = "met about [[New]]")) }
        coVerify { dashboardDao.insertTask(task.copy(label = "read [[New]]")) }
        coVerify { gratitudeDao.insertGratitude(thanks.copy(content = "[[New]] helped")) }
        coVerify(exactly = 1) { fileRepository.saveFileLocally("10_Journal/2026-12-01.md", any()) }
    }

    @Test
    fun `a board with nothing to change gives false and burns nothing`() = runBlocking {
        coEvery { dashboardDao.getDashboard(date) } returns DailyDashboardEntity(date = date, ideasContent = "nothing here")
        coEvery { dashboardDao.getTimelineSnapshot(date) } returns emptyList()
        coEvery { dashboardDao.getTasksSnapshot(date) } returns emptyList()
        coEvery { gratitudeDao.getGratitudesForDateOneShot(any()) } returns emptyList()

        assertEquals(false, repository.rewriteText(date, rewrite))
        coVerify(exactly = 0) { fileRepository.saveFileLocally(any(), any()) }
    }
}
