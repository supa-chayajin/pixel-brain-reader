package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyDeviceException
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHeldException
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.remote.PushRejectedException
import cloud.wafflecommons.pixelbrainreader.data.utils.NoteDiff
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/** 13.6 (WM4): Settings › Vault & device › Changed files. */
class ChangedFilesTest {

    private val workFolders = listOf("20_Projects/41_Example_Work")
    private val work = Visibility(ContextMode.WORK, workFolders = workFolders)
    private val personal = Visibility(ContextMode.PERSONAL, workFolders = workFolders)
    private val sharing = Visibility(ContextMode.WORK, screenShareSafe = true, workFolders = workFolders)

    @Test
    fun `an encrypted note only says it changed, whatever the mode`() {
        assertEquals(ChangedFiles.Shown.ENCRYPTED, ChangedFiles.shown("99_Private/2026-11-30.md.enc", work))
        assertEquals(ChangedFiles.Shown.ENCRYPTED, ChangedFiles.shown("99_Private/People/person-0a1b2c3d.md.enc", personal))
    }

    @Test
    fun `work outside Work mode, and anything while the screen is shared, shows its path only`() {
        assertEquals(ChangedFiles.Shown.DIFF, ChangedFiles.shown("20_Projects/41_Example_Work/Plan.md", work))
        assertEquals(ChangedFiles.Shown.PATH_ONLY, ChangedFiles.shown("20_Projects/41_Example_Work/Plan.md", personal))
        assertEquals(ChangedFiles.Shown.DIFF, ChangedFiles.shown("10_Journal/2026-11-30.md", personal))
        assertEquals(ChangedFiles.Shown.PATH_ONLY, ChangedFiles.shown("10_Journal/2026-11-30.md", sharing))
    }

    @Test
    fun `an open diff gives way to its path once the mode hides the file`() {
        val path = "20_Projects/41_Example_Work/Plan.md"
        val read = ChangedFileDiff.Text(NoteDiff.of("Old plan\n", "New plan\n"))
        assertEquals(read, ChangedFiles.showing(read, path, work))
        assertEquals(ChangedFileDiff.PathOnly, ChangedFiles.showing(read, path, personal))
        assertEquals(ChangedFileDiff.PathOnly, ChangedFiles.showing(read, "30_Areas/Plan.md", sharing))
        // A personal file keeps its diff in any mode; what isn't a diff stays as it was.
        assertEquals(read, ChangedFiles.showing(read, "30_Areas/Plan.md", personal))
        assertEquals(ChangedFileDiff.Encrypted, ChangedFiles.showing(ChangedFileDiff.Encrypted, path, personal))
        assertEquals(null, ChangedFiles.showing(null, path, personal))
    }

    @Test
    fun `only text is compared`() {
        assertEquals(ChangedFiles.Shown.DIFF, ChangedFiles.shown("10_Journal/data/config/feeds.json", personal))
        assertEquals(ChangedFiles.Shown.BINARY, ChangedFiles.shown("00_Inbox/photo.jpg", personal))
        assertEquals(ChangedFiles.Shown.BINARY, ChangedFiles.shown("00_Inbox/README", personal))
    }

    @Test
    fun `the newest save comes first, the deleted files last`() {
        val files = listOf(
            PendingFile("b.md", PendingFile.Kind.MODIFIED, 1_000),
            PendingFile("gone.md", PendingFile.Kind.DELETED, null),
            PendingFile("a.md", PendingFile.Kind.ADDED, 3_000),
            PendingFile("c.md", PendingFile.Kind.MODIFIED, 1_000)
        )

        assertEquals(listOf("a.md", "b.md", "c.md", "gone.md"), ChangedFiles.ordered(files).map { it.path })
    }

    @Test
    fun `Push now says what happened, a refused push first`() {
        assertEquals(PushNowOutcome.PUSHED, ChangedFiles.outcome(null, null))
        assertEquals(PushNowOutcome.REJECTED, ChangedFiles.outcome(null, PushRejectedException("Push rejected: REJECTED_NONFASTFORWARD")))
        assertEquals(PushNowOutcome.HELD, ChangedFiles.outcome(CommitHeldException(emptyList()), null))
        // A hold still pushes what was committed before: a refusal of that push says so first.
        assertEquals(PushNowOutcome.REJECTED, ChangedFiles.outcome(CommitHeldException(emptyList()), PushRejectedException("Push rejected")))
        assertEquals(PushNowOutcome.FAILED, ChangedFiles.outcome(null, IOException("offline")))
        assertEquals(PushNowOutcome.READ_ONLY, ChangedFiles.outcome(ReadOnlyDeviceException("commit"), null))
    }

    @Test
    fun `a second device's own hold says why, a refused push still first (15_0's SD8)`() {
        assertEquals(PushNowOutcome.WAITING_FOR_LIST, ChangedFiles.outcome(SecondDeviceHeldException.noPhoneList(), null))
        assertEquals(
            PushNowOutcome.OUTSIDE_PLACES,
            ChangedFiles.outcome(SecondDeviceHeldException.outside(listOf("10_Journal/data/habits/habits.json")), null)
        )
        assertEquals(PushNowOutcome.REJECTED, ChangedFiles.outcome(SecondDeviceHeldException.noPhoneList(), PushRejectedException("Push rejected")))
    }
}
