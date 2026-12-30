package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.remote.ChangedPath
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.PulledMoveFollower
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the digest does with the moves a pull brought (15.0's SD7), and with the ones an error left behind (15.1's PM). */
class SyncDigestRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val jGit = mockk<JGitProvider> { coEvery { headId() } returns "after" }
    private val moves = mockk<PulledMoveFollower>(relaxed = true)
    private val pings = mockk<VaultPingCheck>(relaxed = true)
    private val context = mockk<Context> { every { filesDir } answers { temp.root } }
    private val digest = SyncDigestRepository(context, jGit, { pings }, { moves })

    @Test
    fun `a pull that moved files hands them over once, whatever they are`() = runTest {
        coEvery { jGit.changesBetween("before", "after", any()) } returns listOf(ChangedPath("40_Archives/x.jpg", "rename", "30_Areas/x.jpg"))
        digest.recordPull("before")
        coVerify(exactly = 1) { moves.pulled("before", "after") }
        verify(exactly = 0) { moves.resume() }
    }

    @Test
    fun `any other pull gives the moves an error left behind another try`() = runTest {
        coEvery { jGit.changesBetween("before", "after", any()) } returns listOf(ChangedPath("10_Journal/data/x.json", "modify"))
        digest.recordPull("before")
        // One that brought nothing, one from an empty clone, one that can't be read.
        digest.recordPull("after")
        digest.recordPull(null)
        coEvery { jGit.changesBetween("broken", "after", any()) } throws IllegalStateException("unreadable")
        digest.recordPull("broken")

        verify(exactly = 4) { moves.resume() }
        coVerify(exactly = 0) { moves.pulled(any(), any()) }
        coVerify(exactly = 4) { pings.afterPull(any()) }
    }
}
