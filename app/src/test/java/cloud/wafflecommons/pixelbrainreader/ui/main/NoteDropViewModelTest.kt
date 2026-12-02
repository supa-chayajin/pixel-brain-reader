package cloud.wafflecommons.pixelbrainreader.ui.main

import android.content.Context
import android.net.Uri
import cloud.wafflecommons.pixelbrainreader.data.repository.AssetRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Dropping files into a note (E6, 13.6 L4): one file that can't be read never stops the others. */
class NoteDropViewModelTest {

    private val context: Context = mockk()
    private val assets: AssetRepository = mockk()
    private val pushScheduler: VaultPushScheduler = mockk(relaxed = true)
    private val viewModel = NoteDropViewModel(context, assets, pushScheduler)
    private val first: Uri = mockk()
    private val second: Uri = mockk()

    init {
        // No display name: the query isn't answered here.
        every { context.contentResolver } throws IllegalStateException("no resolver in a unit test")
    }

    @Test
    fun `a file that can't be opened is skipped and the others still land`() = runTest {
        var calls = 0
        coEvery { assets.saveDroppedImage("Notes/Day.md", "image/png", null, any()) } coAnswers {
            calls++
            if (calls == 1) throw SecurityException("the drag carried no read grant") else "Attachments/Pasted image 2.png"
        }
        coEvery { assets.saveDropped("Notes/Day.md", "application/pdf", null, any()) } throws java.io.IOException("disk full")

        val embeds = viewModel.save(
            "Notes/Day.md",
            listOf(first to "image/png", second to "image/png", first to "application/pdf")
        )

        assertEquals(listOf("![[Pasted image 2.png]]"), embeds)
        coVerify(exactly = 1) { pushScheduler.requestPush() }
    }

    @Test
    fun `nothing that lands requests no push`() = runTest {
        coEvery { assets.saveDroppedImage(any(), any(), any(), any()) } throws java.io.FileNotFoundException("revoked")

        assertEquals(emptyList<String>(), viewModel.save("Notes/Day.md", listOf(first to "image/jpeg")))
        coVerify(exactly = 0) { pushScheduler.requestPush() }
    }

    @Test
    fun `a cancelled drop stops, never skipped as a failed file`() = runTest {
        coEvery { assets.saveDroppedImage(any(), any(), any(), any()) } throws CancellationException("left the note")

        try {
            viewModel.save("Notes/Day.md", listOf(first to "image/jpeg", second to "image/jpeg"))
            fail("the cancellation must go on")
        } catch (e: CancellationException) {
            coVerify(exactly = 1) { assets.saveDroppedImage(any(), any(), any(), any()) }
        }
    }
}
