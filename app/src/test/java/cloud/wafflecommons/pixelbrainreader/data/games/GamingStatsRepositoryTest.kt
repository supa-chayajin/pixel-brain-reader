package cloud.wafflecommons.pixelbrainreader.data.games

import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Where a period's awards are read (13.6; 15.1: Steam's folder too), over a real folder. */
class GamingStatsRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Paris")
    private val from = LocalDate.of(2026, 11, 2)
    private val games: GamesRepository = mockk {
        coEvery { pages() } returns emptyList()
        coEvery { links() } returns GameLinks()
        coEvery { past(any(), any()) } returns PastPlay({ null }, emptyMap(), emptySet())
        coEvery { sessionsBetween(any(), any()) } returns emptyList()
    }
    private val files: FileRepository = mockk { every { getLocalFile(any()) } answers { File(temp.root, firstArg<String>()) } }
    private val repository = GamingStatsRepository(games, mockk(), files)

    private fun file(path: String, changed: LocalDate) = File(temp.root, path).apply {
        parentFile!!.mkdirs()
        writeText("{}")
        setLastModified(changed.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
    }

    private fun set(id: String, day: String) = AchievementSetFile(id, achievements = listOf(AchievementRecord("A", earnedAt = "${day}T20:00:00Z"), AchievementRecord("B")))

    @Test
    fun `a period's achievements are Xbox's and Steam's, each from its own folder`() = runTest {
        file(GameFiles.achievements(GameConsole.XBOX, "1001"), changed = from.plusDays(1))
        file(GameFiles.achievements(GameConsole.STEAM, "1001"), changed = from.plusDays(2))
        file(GameFiles.achievements(GameConsole.STEAM, "1002"), changed = from.minusDays(30))
        coEvery { games.achievementSet(GameConsole.XBOX, "1001") } returns set("1001", "2026-11-03")
        coEvery { games.achievementSet(GameConsole.STEAM, "1001") } returns set("1001", "2026-11-04")

        val week = repository.period(from, from.plusDays(6), previousFrom = from, zone = zone)!!

        assertEquals(2, week.achievements)
        // Not changed since: not even read.
        coVerify(exactly = 0) { games.achievementSet(GameConsole.STEAM, "1002") }
    }

    @Test
    fun `what still waits where 15-0 kept it counts, once`() = runTest {
        val folder = GameFiles.FOLDER
        file("$folder/trophies/NPWR1_00.json", changed = from.plusDays(1))
        file("$folder/achievements/1001.json", changed = from.plusDays(1))
        file("$folder/xbox/1001.json", changed = from.plusDays(2))
        coEvery { games.trophySet("NPWR1_00") } returns
            TrophySetFile("NPWR1_00", "trophy2", trophies = listOf(TrophyRecord(1, "First Flame", earnedAt = "2026-11-03T20:00:00Z")))
        coEvery { games.achievementSet(GameConsole.XBOX, "1001") } returns set("1001", "2026-11-04")

        val week = repository.period(from, from.plusDays(6), previousFrom = from, zone = zone)!!

        assertEquals(1, week.trophies)
        assertEquals(1, week.achievements)
        coVerify(exactly = 1) { games.achievementSet(GameConsole.XBOX, "1001") }
    }

    @Test
    fun `no folder yet is no award`() = runTest {
        assertNull(repository.period(from, from.plusDays(6), previousFrom = from, zone = zone))
    }
}
