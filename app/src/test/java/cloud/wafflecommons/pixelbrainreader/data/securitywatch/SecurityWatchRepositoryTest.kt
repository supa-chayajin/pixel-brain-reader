package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.NoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.review.ReviewWeek
import cloud.wafflecommons.pixelbrainreader.data.work.DraftWriter
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class SecurityWatchRepositoryTest {

    private val noteRepository: NoteRepository = mockk()
    private val fileRepository: FileRepository = mockk()
    private val draftWriter: DraftWriter = mockk()
    private val userPrefs: UserPreferencesRepository = mockk(relaxed = true)
    private val modesRepository: ModesRepository = mockk()

    /** osv.dev, faked: [answer] for each call, the calls counted. */
    private var calls = 0
    private var answer: () -> OsvHttpResponse = { OsvHttpResponse(200, "{}") }
    private val transport = object : OsvTransport {
        override suspend fun post(url: String, json: String): OsvHttpResponse {
            calls++
            return answer()
        }
    }

    private val monday = LocalDate.of(2026, 11, 30)
    private val notePath = "20_Projects/41_Example_Work/Security watch/2026-W49.md"
    private val watchlist = "# Security watch list\n> The format.\nPyPI: example-lib\nnpm: @example/tool 2.0.1\n"

    private lateinit var repository: SecurityWatchRepository

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        coEvery { modesRepository.currentConfig() } returns ModesConfig(workFolders = listOf("20_Projects/41_Example_Work"))
        every { userPrefs.securityWatchWritten } returns flowOf(null)
        coEvery { fileRepository.fileExists(any()) } returns false
        coEvery { noteRepository.getNoteContent(SecurityWatchlist.PATH) } returns watchlist
        coEvery { draftWriter.write(any(), any()) } answers { firstArg() }
        repository = SecurityWatchRepository(noteRepository, fileRepository, draftWriter, userPrefs, modesRepository, OsvClient(transport))
    }

    @After
    fun tearDown() {
        VaultWriteGate.readOnly = false
    }

    @Test
    fun `the week's note is written once in the first work folder, and the week remembered`() = runTest {
        answer = { OsvHttpResponse(200, """{"vulns":[{"id":"GHSA-aaaa-bbbb-cccc","summary":"An issue"}]}""") }
        val content = slot<String>()
        coEvery { draftWriter.write(notePath, capture(content)) } answers { firstArg() }

        val outcome = repository.writeDue(monday)

        assertEquals(SecurityWatchOutcome.Written(notePath, ReviewWeek(2026, 49), packages = 2, advisories = 2, unchecked = 0), outcome)
        assertEquals(2, calls)
        assertTrue(content.captured.contains("# Veille sécurité — semaine 49 (2026)"))
        coVerify { userPrefs.setSecurityWatchWritten("2026-W49") }
    }

    @Test
    fun `no watchlist, or an empty one, means no call and no note`() = runTest {
        coEvery { noteRepository.getNoteContent(SecurityWatchlist.PATH) } returns null
        assertEquals(SecurityWatchOutcome.NotDue, repository.writeDue(monday))

        coEvery { noteRepository.getNoteContent(SecurityWatchlist.PATH) } returns "# Security watch list\n> Nothing yet.\n"
        assertEquals(SecurityWatchOutcome.NotDue, repository.writeDue(monday))

        assertEquals(0, calls)
        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
        coVerify(exactly = 0) { userPrefs.setSecurityWatchWritten(any()) }
    }

    @Test
    fun `a week already written, or its note on disk, is kept`() = runTest {
        every { userPrefs.securityWatchWritten } returns flowOf("2026-W49")
        assertEquals(SecurityWatchOutcome.NotDue, repository.writeDue(monday))

        every { userPrefs.securityWatchWritten } returns flowOf("2026-W48")
        coEvery { fileRepository.fileExists(notePath) } returns true
        assertEquals(SecurityWatchOutcome.NotDue, repository.writeDue(monday))

        assertEquals(0, calls)
        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
        coVerify { userPrefs.setSecurityWatchWritten("2026-W49") }
    }

    @Test
    fun `nothing answering is tried again later, without a note`() = runTest {
        answer = { throw IOException("offline") }

        assertEquals(SecurityWatchOutcome.Retry, repository.writeDue(monday))

        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
        coVerify(exactly = 0) { userPrefs.setSecurityWatchWritten(any()) }
    }

    @Test
    fun `refusals still write the note, which says what couldn't be checked`() = runTest {
        answer = { OsvHttpResponse(400, "{}") }
        val content = slot<String>()
        coEvery { draftWriter.write(notePath, capture(content)) } answers { firstArg() }

        val outcome = repository.writeDue(monday) as SecurityWatchOutcome.Written

        assertEquals(2, outcome.unchecked)
        assertTrue(content.captured.contains("## Non vérifiés"))
    }

    @Test
    fun `a run past its time keeps what answered and lists the packages not asked`() = runTest {
        var clock = 0L
        repository.newBudget = { RunBudget(SecurityWatchRepository.RUN_BUDGET_MS) { clock } }
        coEvery { noteRepository.getNoteContent(SecurityWatchlist.PATH) } returns watchlist + "Maven: org.example:widget 1.4.2\n"
        // Each answer takes four minutes: the third package is past the run's time.
        answer = {
            clock += 4 * 60_000L
            OsvHttpResponse(200, "{}")
        }
        val content = slot<String>()
        coEvery { draftWriter.write(notePath, capture(content)) } answers { firstArg() }

        val outcome = repository.writeDue(monday) as SecurityWatchOutcome.Written

        assertEquals(2, calls)
        assertEquals(3, outcome.packages)
        assertEquals(1, outcome.unchecked)
        assertTrue(content.captured.contains("## Non vérifiés\n\n- Maven : `org.example:widget` `1.4.2` — osv.dev n'a pas répondu"))
    }

    @Test
    fun `a run whose time ran out before anything answered is tried again later`() = runTest {
        var clock = 0L
        repository.newBudget = { RunBudget(SecurityWatchRepository.RUN_BUDGET_MS) { clock } }
        // The first package's first page takes the whole run: its partial answer isn't kept.
        answer = {
            clock += 8 * 60_000L
            OsvHttpResponse(200, """{"vulns":[{"id":"GHSA-aaaa-bbbb-cccc"}],"next_page_token":"p2"}""")
        }

        assertEquals(SecurityWatchOutcome.Retry, repository.writeDue(monday))

        assertEquals(1, calls)
        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
        coVerify(exactly = 0) { userPrefs.setSecurityWatchWritten(any()) }
    }

    @Test
    fun `without work folders the note goes to the inbox`() = runTest {
        coEvery { modesRepository.currentConfig() } returns ModesConfig()

        val outcome = repository.writeDue(monday) as SecurityWatchOutcome.Written

        assertEquals("00_Inbox/Security watch/2026-W49.md", outcome.path)
    }

    @Test
    fun `a read-only device asks nothing and writes nothing`() = runTest {
        VaultWriteGate.readOnly = true

        assertEquals(SecurityWatchOutcome.NotDue, repository.writeDue(monday))

        assertEquals(0, calls)
        coVerify(exactly = 0) { noteRepository.getNoteContent(any()) }
        coVerify(exactly = 0) { draftWriter.write(any(), any()) }
    }
}
