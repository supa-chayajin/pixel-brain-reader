package cloud.wafflecommons.pixelbrainreader.ui.guard

import androidx.lifecycle.ViewModelStore
import cloud.wafflecommons.pixelbrainreader.data.guard.ConfidentialityGuard
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardSettings
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.FileRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.PrivateNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** The guard's page: "Move to private" says how it ended wherever the owner is (15.1's SR). */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfidentialityViewModelTest {

    private val guard = mockk<ConfidentialityGuard> {
        every { settings } returns MutableStateFlow(GuardSettings())
        every { held } returns MutableStateFlow(emptyList())
        every { lastCheckMillis } returns MutableStateFlow(null)
        every { secondDeviceHold } returns MutableStateFlow(null)
        every { settingsWereReset } returns false
        every { current() } returns GuardSettings()
    }
    private val git = mockk<JGitProvider> { coEvery { reviewPendingChanges() } returns Result.success(emptyList()) }

    /** The private copy, until it is written. */
    private val encrypted = CompletableDeferred<Unit>()
    private val privateNotes = mockk<PrivateNoteRepository> {
        coEvery { verifyPassword(any()) } returns true
        coEvery { getPrivateNotes() } returns emptyList()
        coEvery { createNote("Held", "un texte", any<CharArray>()) } coAnswers { encrypted.await() }
    }
    private val files = mockk<FileRepository> {
        coEvery { readFile(NOTE) } returns "un texte"
        coEvery { deleteFile(NOTE) } returns Result.success(Unit)
    }
    private val store = ViewModelStore()
    private val said = mutableListOf<String>()
    private lateinit var page: ConfidentialityViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        page = ConfidentialityViewModel(mockk(), guard, git, GitSyncCoordinator(), mockk(relaxed = true), privateNotes, files)
        store.put("page", page)
    }

    @After
    fun tearDown() {
        encrypted.cancel()
        page.cancelAndAwait() // its first check starts on a real thread
        Dispatchers.resetMain()
    }

    private fun move() = page.moveToPrivate(NOTE, "Held", "secret".toCharArray()) { said += it }

    @Test
    fun `while its page is open, the page says the note moved`() = runTest {
        move()

        encrypted.complete(Unit)

        assertEquals("Moved to the private vault.", page.messages.first())
        assertTrue(said.isEmpty())
    }

    @Test
    fun `its page closed meanwhile, the note moves all the same and it is said`() {
        move()
        store.clear()
        assertTrue(said.isEmpty())

        encrypted.complete(Unit)

        assertEquals(listOf("Moved to the private vault."), said)
        coVerify(exactly = 1) { files.deleteFile(NOTE) }
    }

    @Test
    fun `its page closed meanwhile, a move that fails is said and the clear note stays`() {
        move()
        store.clear()

        encrypted.completeExceptionally(IOException("disk"))

        assertEquals(listOf("Could not move the note: disk"), said)
        coVerify(exactly = 0) { files.deleteFile(any()) }
    }

    private companion object {
        const val NOTE = "00_Inbox/Held.md"
    }
}
