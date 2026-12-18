package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.device.DeviceRole
import cloud.wafflecommons.pixelbrainreader.data.local.dao.HabitDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitConfigEntity
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 15.0's TN (14.1's H11): a habit's title without the spaces around it, read, saved and written back. */
class HabitTitlesTest {

    private val configFile = "10_Journal/data/habits/config.json"
    private val disk = mutableMapOf<String, String>()
    private val written = mutableMapOf<String, String>()
    private val fileRepository: FileRepository = mockk(relaxed = true) {
        coEvery { readFile(any()) } answers { disk[firstArg()] }
        coEvery { saveFileLocally(any(), any()) } answers { written[firstArg()] = secondArg() }
    }
    private var habits = listOf<HabitConfigEntity>()
    private val saved = slot<HabitConfigEntity>()
    private val habitDao: HabitDao = mockk(relaxed = true) {
        coEvery { getAllConfigs() } answers { habits }
        coEvery { insertConfig(capture(saved)) } answers { habits = habits.filter { it.id != saved.captured.id } + saved.captured }
    }
    private val habitRepository = HabitRepository(
        fileRepository, habitDao, mockk(relaxed = true), mockk<SecretManager>(relaxed = true),
        mockk<WidgetUpdateManager>(relaxed = true), mockk<VaultPushScheduler>(relaxed = true), mockk<DeviceRole>(relaxed = true)
    )

    private fun vaultHabit(id: String, title: String) =
        """{"id":"$id","title":"$title","description":"","frequency":[],"type":"BOOLEAN","targetValue":0.0,""" +
            """"unit":"","color":"#FF5722","icon":"check_circle","createdDate":"","archived":false,"sortOrder":0}"""

    private fun entity(id: String, title: String) =
        HabitConfigEntity(id = id, title = title, description = "", frequency = emptyList(), targetValue = 0.0, unit = "")

    @Test
    fun `a habit saved with spaces around its title keeps the title alone`() = runBlocking {
        habitRepository.addHabitConfig(HabitConfig(id = "read", title = " Lire 20 pages "))

        assertEquals("Lire 20 pages", saved.captured.title)
        assertTrue(written.getValue(configFile).contains("\"title\": \"Lire 20 pages\""))
    }

    @Test
    fun `a title the vault holds with a trailing space shows without it, and the next save writes it so`() = runBlocking {
        // Every field, as the phone writes them: Gson leaves a missing one null, past Kotlin's defaults.
        disk[configFile] = "[" + vaultHabit("walk", "Marcher ") + "," + vaultHabit("read", "Lire") + "]"

        habitRepository.importConfigFromJson()

        coVerify { habitDao.replaceAllConfigs(match { list -> list.map { it.title } == listOf("Marcher", "Lire") }) }
        habits = listOf(entity("walk", "Marcher "), entity("read", "Lire"))
        habitRepository.exportConfigToJson()
        val json = written.getValue(configFile)
        assertTrue(json.contains("\"title\": \"Marcher\""))
        assertFalse(json.contains("Marcher "))
    }
}
