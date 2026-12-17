package cloud.wafflecommons.pixelbrainreader.data.review

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GameMinutes
import cloud.wafflecommons.pixelbrainreader.data.games.GamingPeriod
import cloud.wafflecommons.pixelbrainreader.data.games.GamingStatsRepository
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.DraftWriter
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceFigures
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceRepository
import cloud.wafflecommons.pixelbrainreader.data.work.EvidenceScope
import cloud.wafflecommons.pixelbrainreader.data.work.LogEntry
import cloud.wafflecommons.pixelbrainreader.data.work.LogKind
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogSettings
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultLockedException
import cloud.wafflecommons.pixelbrainreader.data.work.WorkNote
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class MonthlyReportsTest {

    private val october = YearMonth.of(2026, 10)
    private val lastNight = LocalDateTime.of(2026, 10, 31, 23, 50)
    private val workPath = "Travail/Rapports/Rapport d'activité 2026-10.md"
    private val personalPath = "00_Inbox/Rapport d'activité personnel 2026-10.md"

    private val evidenceRepository: EvidenceRepository = mockk()
    private val missionLogRepository: MissionLogRepository = mockk()
    private val modesRepository: ModesRepository = mockk(relaxed = true)
    private val fileRepository: FileRepository = mockk()
    private val draftWriter: DraftWriter = mockk()
    private val userPrefs: UserPreferencesRepository = mockk(relaxed = true)
    private val gamingStats: GamingStatsRepository = mockk {
        coEvery { period(any(), any(), any(), any()) } returns null
    }
    private val fileDao: FileDao = mockk { coEvery { getAllPaths() } returns emptyList() }
    private val repository =
        MonthlyReportsRepository(evidenceRepository, missionLogRepository, modesRepository, fileRepository, draftWriter, userPrefs, gamingStats, fileDao)
    private val written = mutableMapOf<String, String>()

    private val workFigures = EvidenceFigures(
        listOf(LogEntry(LocalDateTime.of(2026, 10, 12, 9, 0), LogKind.FACT, "Mise en production")), emptyList(), scope = EvidenceScope.WORK
    )
    private val personalFigures = EvidenceFigures(
        emptyList(),
        listOf(WorkNote("20_Projects/21_App/Plan.md", "Plan", "✅ Terminé", LocalDate.of(2026, 10, 20), null, emptyList(), "")),
        scope = EvidenceScope.PERSONAL
    )

    @Before
    fun setUp() {
        every { userPrefs.monthlyReportsWritten } returns flowOf("2026-09")
        every { modesRepository.config } returns MutableStateFlow(ModesConfig(workFolders = listOf("Travail")))
        coEvery { missionLogRepository.reloadSettings() } returns MissionLogSettings()
        coEvery { evidenceRepository.figures(any(), EvidenceScope.WORK) } returns workFigures
        coEvery { evidenceRepository.figures(any(), EvidenceScope.PERSONAL) } returns personalFigures
        coEvery { fileRepository.fileExists(any()) } returns false
        coEvery { draftWriter.write(any(), any()) } answers { written[firstArg()] = secondArg(); firstArg() }
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    // --- When and where ---

    @Test
    fun `a month is due once its last day reaches the nightly run`() {
        assertEquals(YearMonth.of(2026, 11), MonthlyReports.lastDue(LocalDateTime.of(2026, 11, 30, 23, 50)))
        assertEquals(october, MonthlyReports.lastDue(LocalDateTime.of(2026, 11, 30, 8, 0)))
        assertEquals(october, MonthlyReports.lastDue(LocalDateTime.of(2026, 11, 1, 0, 30)))
        assertEquals(YearMonth.of(2026, 12), MonthlyReports.lastDue(LocalDateTime.of(2026, 12, 31, 23, 50)))
        assertEquals(YearMonth.of(2027, 1), MonthlyReports.lastDue(LocalDateTime.of(2027, 2, 27, 23, 50)))
        assertEquals(YearMonth.of(2027, 2), MonthlyReports.lastDue(LocalDateTime.of(2027, 2, 28, 23, 50)))
    }

    @Test
    fun `the work report goes to the first work folder, or to the inbox without one`() {
        assertEquals(workPath, MonthlyReports.workPath(october, listOf("Travail/", "Autre")))
        assertEquals("00_Inbox/Rapport d'activité 2026-10.md", MonthlyReports.workPath(october, emptyList()))
        assertEquals(personalPath, MonthlyReports.personalPath(october))
    }

    // --- Writing ---

    @Test
    fun `with work folders, the work report goes to the first one and the personal one to the inbox`() = runTest {
        val reports = repository.writeDue(lastNight)

        assertEquals(listOf(WrittenReport(workPath, EvidenceScope.WORK), WrittenReport(personalPath, EvidenceScope.PERSONAL)), reports)
        assertTrue(written.getValue(workPath).contains("Mise en production"))
        assertFalse(written.getValue(workPath).contains("## Synthèse"))
        assertTrue(written.getValue(workPath).contains("type: "))
        coVerify { userPrefs.setMonthlyReportsWritten("2026-10") }
    }

    @Test
    fun `without work folders there is one report, in the inbox`() = runTest {
        every { modesRepository.config } returns MutableStateFlow(ModesConfig())

        val reports = repository.writeDue(lastNight)

        assertEquals(listOf(WrittenReport("00_Inbox/Rapport d'activité 2026-10.md", EvidenceScope.WORK)), reports)
        coVerify(exactly = 0) { evidenceRepository.figures(any(), EvidenceScope.PERSONAL) }
    }

    @Test
    fun `an encrypted log keeps its work report encrypted beside it`() = runTest {
        coEvery { missionLogRepository.reloadSettings() } returns MissionLogSettings(encrypted = true)
        val encrypted = "99_Private/Mission log/Rapports/Rapport d'activité 2026-10.md.enc"
        coEvery { missionLogRepository.writeEncryptedReport("Rapport d'activité 2026-10", any()) } returns encrypted

        val reports = repository.writeDue(lastNight)

        assertEquals(WrittenReport(encrypted, EvidenceScope.WORK), reports.first())
        assertFalse(written.containsKey(workPath))
    }

    @Test
    fun `a report with nothing measured is not written`() = runTest {
        coEvery { evidenceRepository.figures(any(), EvidenceScope.WORK) } returns EvidenceFigures(emptyList(), emptyList())

        assertEquals(listOf(WrittenReport(personalPath, EvidenceScope.PERSONAL)), repository.writeDue(lastNight))
    }

    @Test
    fun `a failing work report spares the personal one, and the month is tried again`() = runTest {
        coEvery { evidenceRepository.figures(any(), EvidenceScope.WORK) } throws PrivateVaultLockedException()

        assertEquals(listOf(WrittenReport(personalPath, EvidenceScope.PERSONAL)), repository.writeDue(lastNight))
        coVerify(exactly = 0) { userPrefs.setMonthlyReportsWritten(any()) }
    }

    @Test
    fun `a report already on disk is never written twice`() = runTest {
        coEvery { fileRepository.fileExists(workPath) } returns true

        assertEquals(listOf(WrittenReport(personalPath, EvidenceScope.PERSONAL)), repository.writeDue(lastNight))
    }

    @Test
    fun `a month written before, or a read-only device, writes nothing`() = runTest {
        every { userPrefs.monthlyReportsWritten } returns flowOf("2026-10")
        assertEquals(emptyList<WrittenReport>(), repository.writeDue(lastNight))

        every { userPrefs.monthlyReportsWritten } returns flowOf("2026-09")
        VaultWriteGate.readOnly = true
        assertEquals(emptyList<WrittenReport>(), repository.writeDue(lastNight))
        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
    }

    // --- 13.6 (GV3): the month's play ---

    private val october13 = GamingPeriod(
        from = LocalDate.of(2026, 10, 1), to = LocalDate.of(2026, 10, 31), minutes = 400, days = 4,
        games = listOf(GameMinutes("30_Areas/Games/Glass_Tower/Glass_Tower.md", "Glass Tower", 400)),
        trophies = 3, achievements = 0, previousMinutes = 0
    )

    @Test
    fun `the personal report ends with the month's play, the work report never has it`() = runTest {
        coEvery { gamingStats.period(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), LocalDate.of(2026, 9, 1), any()) } returns october13

        repository.writeDue(lastNight)

        val personal = written.getValue(personalPath)
        assertTrue(
            personal.endsWith(
                "\n\n## 🎮 Jeux\n\n- Temps de jeu : 6 h 40 sur 4 jours (mois précédent : rien)\n" +
                    "- [[30_Areas/Games/Glass_Tower/Glass_Tower|Glass Tower]] : 6 h 40\n- Trophées : 3\n"
            )
        )
        assertFalse(written.getValue(workPath).contains("Jeux"))
    }

    @Test
    fun `gaming alone writes no report, and a failing read keeps the report`() = runTest {
        coEvery { gamingStats.period(any(), any(), any(), any()) } returns october13
        coEvery { evidenceRepository.figures(any(), EvidenceScope.PERSONAL) } returns EvidenceFigures(emptyList(), emptyList())
        assertEquals(listOf(WrittenReport(workPath, EvidenceScope.WORK)), repository.writeDue(lastNight))

        coEvery { evidenceRepository.figures(any(), EvidenceScope.PERSONAL) } returns personalFigures
        coEvery { gamingStats.period(any(), any(), any(), any()) } throws IllegalStateException("unreadable")
        written.clear()
        assertEquals(
            listOf(WrittenReport(workPath, EvidenceScope.WORK), WrittenReport(personalPath, EvidenceScope.PERSONAL)),
            repository.writeDue(lastNight)
        )
        assertFalse(written.getValue(personalPath).contains("Jeux"))
        coVerify { userPrefs.setMonthlyReportsWritten("2026-10") }
    }

    @Test
    fun `the personal report follows the newest earlier one wherever it was moved, never into an archive`() {
        val september = "Rapport d'activité personnel 2026-09.md"
        val august = "Rapport d'activité personnel 2026-08.md"

        assertEquals("30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md", MonthlyReports.personalPath(october, listOf("30_Areas/Me/Reports/$september")))
        // Of two copies, the one out of the inbox; a month without one looks further back.
        assertEquals("30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md", MonthlyReports.personalPath(october, listOf("00_Inbox/$september", "30_Areas/Me/Reports/$september")))
        assertEquals("30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md", MonthlyReports.personalPath(october, listOf("30_Areas/Me/Reports/$august")))
        // An archived one is passed over; a vault-root one keeps the root.
        assertEquals("30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md", MonthlyReports.personalPath(october, listOf("90_Archives/Old/$september", "30_Areas/Me/Reports/$august")))
        assertEquals(personalPath, MonthlyReports.personalPath(october, listOf("90_Archives/Old/$september")))
        assertEquals("Rapport d'activité personnel 2026-10.md", MonthlyReports.personalPath(october, listOf(september)))
        // A work report or another name never leads it.
        assertEquals(personalPath, MonthlyReports.personalPath(october, listOf("Travail/Rapports/Rapport d'activité 2026-09.md")))
    }

    @Test
    fun `this month's personal report is found where it was written or moved since`() {
        val moved = "30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md"

        assertEquals(listOf(moved, personalPath), MonthlyReports.personalCandidates(october, listOf(moved)))
        assertEquals(listOf(personalPath), MonthlyReports.personalCandidates(october, emptyList()))
    }

    @Test
    fun `the personal report is written beside last month's, and not again once moved`() = runTest {
        val beside = "30_Areas/Me/Reports/Rapport d'activité personnel 2026-10.md"
        coEvery { fileDao.getAllPaths() } returns listOf("30_Areas/Me/Reports/Rapport d'activité personnel 2026-09.md")

        assertEquals(listOf(WrittenReport(workPath, EvidenceScope.WORK), WrittenReport(beside, EvidenceScope.PERSONAL)), repository.writeDue(lastNight))

        written.clear()
        coEvery { fileDao.getAllPaths() } returns listOf("Elsewhere/Rapport d'activité personnel 2026-10.md")
        coEvery { fileRepository.fileExists("Elsewhere/Rapport d'activité personnel 2026-10.md") } returns true
        assertFalse(repository.writeDue(lastNight).any { it.scope == EvidenceScope.PERSONAL })
    }
}
