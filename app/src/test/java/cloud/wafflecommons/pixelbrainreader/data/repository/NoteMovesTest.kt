package cloud.wafflecommons.pixelbrainreader.data.repository

import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePaths
import cloud.wafflecommons.pixelbrainreader.data.device.SecondDevicePlaces
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.LinkDao
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.sync.GitSyncCoordinator
import cloud.wafflecommons.pixelbrainreader.data.sync.VaultPushScheduler
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** 15.0's MV: a move rewrites what links to it in one commit, refuses what it must, and comes back with Undo. */
class NoteMovesTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val fileRepository: FileRepository = mockk(relaxed = true)
    private val noteRepository: NoteRepository = mockk(relaxed = true)
    private val fileDao: FileDao = mockk(relaxed = true)
    private val linkDao: LinkDao = mockk(relaxed = true)
    private val fileContentDao: FileContentDao = mockk(relaxed = true)
    private val board: DailyDashboardRepository = mockk(relaxed = true)
    private val discovery: VaultDiscoveryRepository = mockk(relaxed = true)
    private val git: JGitProvider = mockk(relaxed = true)
    private val push: VaultPushScheduler = mockk(relaxed = true)
    private val clock: AppClock = mockk { every { today } returns MutableStateFlow(this@NoteMovesTest.today) }
    private val coordinator = GitSyncCoordinator()
    private val followers: MoveFollowers = mockk(relaxed = true)
    private val noteMoves = NoteMoves(
        fileRepository, noteRepository, fileDao, linkDao, fileContentDao, board, discovery, git, coordinator, push, clock,
        dagger.Lazy { followers }
    )

    /** The vault on "disk": path → text. Room's copy is never read for a rewrite. */
    private val disk = linkedMapOf<String, String>()

    @Before
    fun setUp() {
        VaultWriteGate.readOnly = false
        coEvery { fileRepository.filesUnder(any()) } answers {
            val path = firstArg<String>()
            disk.keys.filter { it == path || it.startsWith("$path/") }.sorted()
        }
        coEvery { fileRepository.readFile(any()) } answers { disk[firstArg()] }
        coEvery { fileRepository.fileExists(any()) } answers {
            val path = firstArg<String>()
            disk.keys.any { it == path || it.startsWith("$path/") }
        }
        coEvery { fileRepository.moveOnDisk(any(), any()) } answers {
            val from = firstArg<String>()
            val to = secondArg<String>()
            disk.keys.filter { it == from || it.startsWith("$from/") }.forEach { disk[to + it.removePrefix(from)] = disk.remove(it)!! }
            Result.success(Unit)
        }
        coEvery { noteRepository.saveNote(any(), any()) } answers { disk[firstArg()] = secondArg() }
        coEvery { fileDao.getFilePaths() } answers { disk.keys.toList() }
        coEvery { linkDao.sourcesLinkingTo(any()) } returns emptyList()
        // Room's text is stale on purpose: candidates come from it, the text from disk.
        coEvery { fileContentDao.pathsContaining(any()) } answers { disk.keys.filter { it.endsWith(".md") } }
        coEvery { board.rewriteText(any(), any()) } returns false
        coEvery { git.commit(any()) } returns Result.success(Unit)
    }

    @After
    fun tearDown() {
        VaultWriteGate.follow(DeviceKind.PHONE)
        VaultWriteGate.places = SecondDevicePlaces.NONE
    }

    /** A second device (15.0's SD6) whose lowest writers check where they write, as the real ones do. */
    private fun becomeSecondDevice() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        VaultWriteGate.places = object : SecondDevicePlaces {
            override fun allows(path: String) = SecondDevicePaths.allows(path, today, "0a1b2c3d", null)
            override fun allowsFolder(folder: String) = SecondDevicePaths.allowsFolder(folder, today, "0a1b2c3d", null)
        }
        coEvery { noteRepository.saveNote(any(), any()) } answers {
            VaultWriteGate.check(firstArg<String>())
            disk[firstArg()] = secondArg()
        }
        coEvery { fileRepository.moveOnDisk(any(), any()) } answers {
            val from = firstArg<String>()
            val to = secondArg<String>()
            VaultWriteGate.check(from)
            VaultWriteGate.check(to)
            disk.keys.filter { it == from || it.startsWith("$from/") }.forEach { disk[to + it.removePrefix(from)] = disk.remove(it)!! }
            Result.success(Unit)
        }
    }

    @Test
    fun `a second device moves its note and the links it may write, and leaves the phone's to the phone`() = runBlocking {
        becomeSecondDevice()
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Plan]]."
        disk["10_Journal/system/Index.md"] = "Plan: [[00_Inbox/Plan]]."
        disk["10_Journal/2026-12-18.md"] = "- 09:00 Read [[00_Inbox/Plan]]"

        val outcome = noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md")

        assertTrue(outcome is MoveOutcome.Done)
        assertEquals("# Plan", disk["20_Projects/Plan.md"])
        assertEquals("See [[20_Projects/Plan]].", disk["30_Areas/Hub.md"])
        assertEquals("Plan: [[00_Inbox/Plan]].", disk["10_Journal/system/Index.md"])
        assertEquals("- 09:00 Read [[00_Inbox/Plan]]", disk["10_Journal/2026-12-18.md"])
        coVerify(exactly = 0) { board.rewriteText(any(), any()) }
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Plan.md to 20_Projects/Plan.md (links updated in 1 note)") }
        coVerify(exactly = 1) { followers.follow("00_Inbox/Plan.md", "20_Projects/Plan.md", today) }

        val undone = noteMoves.undo((outcome as MoveOutcome.Done).record)

        assertTrue(undone is MoveOutcome.Done)
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
        assertEquals("See [[00_Inbox/Plan]].", disk["30_Areas/Hub.md"])
    }

    @Test
    fun `a second device moves nothing into or out of the phone's places`() = runBlocking {
        becomeSecondDevice()
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["10_Journal/system/Notes.md"] = "# Notes"
        disk["30_Areas/Work/a.md"] = "# A"

        val into = noteMoves.relocate("00_Inbox/Plan.md", "10_Journal/system/Plan.md")
        val outOf = noteMoves.relocate("10_Journal/system/Notes.md", "00_Inbox/Notes.md")
        val folder = noteMoves.relocate("30_Areas/Work", "10_Journal/data/Work")

        for (outcome in listOf(into, outOf, folder)) {
            assertEquals("Only your phone writes there: nothing moved.", (outcome as MoveOutcome.Refused).reason)
        }
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
        assertEquals("# Notes", disk["10_Journal/system/Notes.md"])
        assertEquals("# A", disk["30_Areas/Work/a.md"])
        coVerify(exactly = 0) { git.commit(any()) }
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }
    }

    @Test
    fun `a move rewrites the notes that linked to it from their text on disk, in one commit and one push`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Plan|the plan]]."
        disk["30_Areas/Other.md"] = "Nothing to see."

        val outcome = noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md")

        assertTrue(outcome is MoveOutcome.Done)
        assertEquals("# Plan", disk["20_Projects/Plan.md"])
        assertNull(disk["00_Inbox/Plan.md"])
        assertEquals("See [[20_Projects/Plan|the plan]].", disk["30_Areas/Hub.md"])
        assertEquals(listOf("30_Areas/Hub.md"), (outcome as MoveOutcome.Done).record.rewritten.map { it.path })
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Plan.md to 20_Projects/Plan.md (links updated in 1 note)") }
        coVerify(exactly = 1) { discovery.reindexAll(any()) }
        verify(exactly = 1) { push.requestPush() }
        coVerify(exactly = 0) { noteRepository.saveNote("30_Areas/Other.md", any()) }
    }

    @Test
    fun `undo puts the note and each text back, and reverses the rewrite on a note changed since`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Plan]]."
        disk["30_Areas/Log.md"] = "Linked: [[00_Inbox/Plan.md]]"
        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record
        disk["30_Areas/Log.md"] = disk.getValue("30_Areas/Log.md") + "\nA line written after the move."

        val undone = noteMoves.undo(record)

        assertTrue(undone is MoveOutcome.Done)
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
        assertNull(disk["20_Projects/Plan.md"])
        assertEquals("See [[00_Inbox/Plan]].", disk["30_Areas/Hub.md"])
        assertEquals("Linked: [[00_Inbox/Plan.md]]\nA line written after the move.", disk["30_Areas/Log.md"])
        coVerify(exactly = 1) { git.commit("Undo the move of 00_Inbox/Plan.md") }
    }

    @Test
    fun `filing edits the moved note in the same commit, and Undo takes the edit back too`() = runBlocking {
        val original = "---\nstatus: inbox\n---\n# Idea"
        disk["00_Inbox/Idea.md"] = original

        val outcome = noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("status: inbox", "status: filed") }
        val record = (outcome as MoveOutcome.Done).record

        assertEquals("---\nstatus: filed\n---\n# Idea", disk["30_Areas/Idea.md"])
        assertEquals(RewrittenNote("30_Areas/Idea.md", original, "---\nstatus: filed\n---\n# Idea"), record.rewritten.single())
        coVerify(exactly = 1) { git.commit(any()) }

        noteMoves.undo(record)
        assertEquals(original, disk["00_Inbox/Idea.md"])
    }

    @Test
    fun `a held commit says Held, with the files moved and no push`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        coEvery { git.commit(any()) } returns Result.failure(CommitHeldException(emptyList()))

        val outcome = noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md")

        assertTrue(outcome is MoveOutcome.Held)
        assertEquals("# Plan", disk["20_Projects/Plan.md"])
        verify(exactly = 0) { push.requestPush() }
    }

    @Test
    fun `today's note follows through the board, never a write of its file`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["10_Journal/$today.md"] = "- 09:00 [[00_Inbox/Plan]]"
        coEvery { board.rewriteText(today, any()) } answers {
            val transform = secondArg<(String) -> String?>()
            assertEquals("- 09:00 [[20_Projects/Plan]]", transform("- 09:00 [[00_Inbox/Plan]]"))
            true
        }

        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record

        assertTrue(record.todayRewritten)
        assertEquals(1, record.linkedNotes)
        coVerify(exactly = 0) { noteRepository.saveNote("10_Journal/$today.md", any()) }
    }

    @Test
    fun `without a board in Room, today's note is rewritten on disk like any other`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["10_Journal/$today.md"] = "- 09:00 [[00_Inbox/Plan]]"
        coEvery { board.rewriteText(today, any()) } returns null

        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record

        assertEquals("- 09:00 [[20_Projects/Plan]]", disk["10_Journal/$today.md"])
        assertFalse(record.todayRewritten)
        assertEquals(1, record.linkedNotes)
    }

    @Test
    fun `a filing's edit alone updates no link`() = runBlocking {
        disk["00_Inbox/Idea.md"] = "---\nstatus: inbox\n---\n# Idea"

        val record = (noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("inbox", "filed") } as MoveOutcome.Done).record

        assertEquals(0, record.linkedNotes)
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Idea.md to 30_Areas/Idea.md") }
    }

    @Test
    fun `refused - private notes, what the desktop writes, today's note, a taken name, a read-only device`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/Plan.md"] = "# Another plan"
        disk["99_Private/Secret.md"] = "x"
        disk["20_Projects/App/Repo/README.md"] = "---\nmirror_of: app:README.md\n---\n# App"
        disk["20_Projects/App/Worklog/2026-12-01.md"] = "# Worklog"
        disk["10_Journal/$today.md"] = "# Today"

        assertTrue(noteMoves.relocate("99_Private/Secret.md", "00_Inbox/Secret.md") is MoveOutcome.Refused)
        assertTrue(noteMoves.relocate("00_Inbox/Plan.md", "99_Private/Plan.md") is MoveOutcome.Refused)
        assertTrue(noteMoves.relocate("20_Projects/App/Repo/README.md", "00_Inbox/README.md") is MoveOutcome.Refused)
        assertTrue(noteMoves.relocate("20_Projects/App", "40_Archives/App") is MoveOutcome.Refused) // it holds a mirror and a worklog
        assertTrue(noteMoves.relocate("10_Journal/$today.md", "00_Inbox/$today.md") is MoveOutcome.Refused)
        assertTrue(noteMoves.relocate("10_Journal", "Journal") is MoveOutcome.Refused)
        assertTrue(noteMoves.relocate("00_Inbox/Plan.md", "30_Areas/Plan.md") is MoveOutcome.Refused)
        VaultWriteGate.readOnly = true
        assertEquals(MoveOutcome.ReadOnly, noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md"))

        assertFalse("20_Projects/Plan.md" in disk)
        coVerify(exactly = 0) { fileRepository.moveOnDisk(any(), any()) }
        coVerify(exactly = 0) { git.commit(any()) }
    }

    @Test
    fun `an empty folder moves too, with nothing to rewrite`() = runBlocking {
        val emptyFolders = mutableSetOf("00_Inbox/Old")
        coEvery { fileRepository.fileExists(any()) } answers { firstArg<String>() in emptyFolders }
        coEvery { fileRepository.moveOnDisk("00_Inbox/Old", "40_Archives/Old") } answers {
            emptyFolders.remove("00_Inbox/Old")
            emptyFolders.add("40_Archives/Old")
            Result.success(Unit)
        }

        val record = (noteMoves.relocate("00_Inbox/Old", "40_Archives/Old") as MoveOutcome.Done).record

        assertTrue(record.files.isEmpty())
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Old to 40_Archives/Old") }
        assertTrue(noteMoves.undo(record) is MoveOutcome.Done)
        coVerify(exactly = 1) { fileRepository.moveOnDisk("40_Archives/Old", "00_Inbox/Old") }
    }

    @Test
    fun `a folder's move takes its notes, rewrites their links once, and names the folder in its commit`() = runBlocking {
        disk["20_Projects/App/Notes.md"] = "Design: [[20_Projects/App/Design]]"
        disk["20_Projects/App/Design.md"] = "# Design"
        disk["30_Areas/Hub.md"] = "[[20_Projects/App/Notes]] and [[Design]]"

        val record = (noteMoves.relocate("20_Projects/App", "40_Archives/App") as MoveOutcome.Done).record

        assertEquals("Design: [[40_Archives/App/Design]]", disk["40_Archives/App/Notes.md"])
        assertEquals("[[40_Archives/App/Notes]] and [[Design]]", disk["30_Areas/Hub.md"])
        assertEquals(2, record.files.size)
        coVerify(exactly = 1) { git.commit("Move 20_Projects/App to 40_Archives/App (links updated in 2 notes)") }
    }

    @Test
    fun `what names the old path follows once the lock is released, and back on undo`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        val lockedWhileFollowing = mutableListOf<Boolean>()
        coEvery { followers.follow(any(), any(), any()) } answers { lockedWhileFollowing += coordinator.mutex.isLocked }

        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record
        noteMoves.undo(record)

        coVerifyOrder {
            followers.follow("00_Inbox/Plan.md", "20_Projects/Plan.md", today)
            followers.follow("20_Projects/Plan.md", "00_Inbox/Plan.md", today)
        }
        assertEquals(listOf(false, false), lockedWhileFollowing)
    }

    @Test
    fun `a held move is followed too, a refused one isn't`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/Plan.md"] = "# Taken"

        assertTrue(noteMoves.relocate("00_Inbox/Plan.md", "30_Areas/Plan.md") is MoveOutcome.Refused)
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }

        coEvery { git.commit(any()) } returns Result.failure(CommitHeldException(emptyList()))
        assertTrue(noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") is MoveOutcome.Held)
        coVerify(exactly = 1) { followers.follow("00_Inbox/Plan.md", "20_Projects/Plan.md", today) }
    }

    @Test
    fun `a typed path is read as a vault path first, so no spelling steps around a refusal`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"

        val private = noteMoves.relocate("00_Inbox/Plan.md", "00_Inbox/../99_Private/Plan.md")
        val outside = noteMoves.relocate("00_Inbox/Plan.md", "../../Plan.md")

        assertEquals("Private notes stay in the private journal: nothing moved.", (private as MoveOutcome.Refused).reason)
        assertEquals("That isn't a place in the vault: nothing moved.", (outside as MoveOutcome.Refused).reason)
        coVerify(exactly = 0) { fileRepository.moveOnDisk(any(), any()) }

        val moved = noteMoves.relocate("00_Inbox/./Plan.md", "30_Areas//Notes/../Plan.md")
        assertEquals("30_Areas/Plan.md", (moved as MoveOutcome.Done).record.to)
        assertEquals("# Plan", disk["30_Areas/Plan.md"])
    }

    @Test
    fun `a move that fails before any other note is written is put back and refused`() = runBlocking {
        val original = "---\nstatus: inbox\n---\n# Idea"
        disk["00_Inbox/Idea.md"] = original
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Idea]]."
        coEvery { noteRepository.saveNote("30_Areas/Idea.md", any()) } throws java.io.IOException("No space left")

        val outcome = noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("status: inbox", "status: filed") }

        assertTrue(outcome is MoveOutcome.Refused)
        assertEquals(original, disk["00_Inbox/Idea.md"])
        assertNull(disk["30_Areas/Idea.md"])
        assertEquals("See [[00_Inbox/Idea]].", disk["30_Areas/Hub.md"])
        coVerify(exactly = 0) { git.commit(any()) }
        verify(exactly = 0) { push.requestPush() }
        coVerify(exactly = 0) { followers.follow(any(), any(), any()) }
    }

    @Test
    fun `a move that fails after a note was rewritten keeps it, recorded for Undo`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/A.md"] = "See [[00_Inbox/Plan]]."
        disk["30_Areas/B.md"] = "Also [[00_Inbox/Plan]]."
        coEvery { noteRepository.saveNote("30_Areas/B.md", any()) } throws java.io.IOException("No space left")

        val outcome = noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md")

        val record = (outcome as MoveOutcome.Done).record
        assertEquals("# Plan", disk["20_Projects/Plan.md"])
        assertEquals("See [[20_Projects/Plan]].", disk["30_Areas/A.md"])
        assertEquals(listOf("30_Areas/A.md"), record.rewritten.map { it.path })
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Plan.md to 20_Projects/Plan.md (links updated in 1 note)") }

        noteMoves.undo(record)
        assertEquals("See [[00_Inbox/Plan]].", disk["30_Areas/A.md"])
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
    }

    @Test
    fun `an edit whose save wrote the file before the index failed is put back too`() = runBlocking {
        val original = "---\nstatus: inbox\n---\n# Idea"
        disk["00_Inbox/Idea.md"] = original
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Idea]]."
        // The file is written, then the index update fails; the save that puts it back goes through.
        var saves = 0
        coEvery { noteRepository.saveNote("30_Areas/Idea.md", any()) } answers {
            disk[firstArg()] = secondArg()
            if (saves++ == 0) throw java.io.IOException("database or disk is full")
        }

        val outcome = noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("status: inbox", "status: filed") }

        assertTrue(outcome is MoveOutcome.Refused)
        assertEquals(original, disk["00_Inbox/Idea.md"])
        assertNull(disk["30_Areas/Idea.md"])
        assertEquals("See [[00_Inbox/Idea]].", disk["30_Areas/Hub.md"])
        coVerify(exactly = 0) { git.commit(any()) }
    }

    @Test
    fun `a refused filing whose edit was saved has the index follow the note back`() = runBlocking {
        val original = "---\nstatus: inbox\n---\n# Idea"
        disk["00_Inbox/Idea.md"] = original
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Idea]]."
        coEvery { noteRepository.saveNote("30_Areas/Hub.md", any()) } throws java.io.IOException("No space left")

        val outcome = noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("status: inbox", "status: filed") }

        assertTrue(outcome is MoveOutcome.Refused)
        assertEquals(original, disk["00_Inbox/Idea.md"])
        assertNull(disk["30_Areas/Idea.md"])
        // The edit's save indexed the note at its new path: a scan takes that row away.
        coVerify(exactly = 1) { discovery.reindexAll(any()) }
        coVerify(exactly = 0) { git.commit(any()) }
    }

    @Test
    fun `a moved note that can't be read back after the links is recorded for Undo with what its edit wrote`() = runBlocking {
        val original = "---\nstatus: inbox\n---\n# Idea"
        val filed = "---\nstatus: filed\n---\n# Idea"
        disk["00_Inbox/Idea.md"] = original
        disk["30_Areas/Hub.md"] = "See [[00_Inbox/Idea]]."
        // The disk goes bad once the hub is written: the moved note's last read fails.
        var failing = false
        coEvery { noteRepository.saveNote("30_Areas/Hub.md", any()) } answers {
            disk[firstArg()] = secondArg()
            failing = true
        }
        coEvery { fileRepository.readFile("30_Areas/Idea.md") } answers {
            if (failing) throw java.io.IOException("I/O error") else disk[firstArg()]
        }

        val outcome = noteMoves.relocate("00_Inbox/Idea.md", "30_Areas/Idea.md") { it.replace("status: inbox", "status: filed") }

        val record = (outcome as MoveOutcome.Done).record
        assertEquals(filed, disk["30_Areas/Idea.md"])
        assertEquals("See [[30_Areas/Idea]].", disk["30_Areas/Hub.md"])
        assertEquals(RewrittenNote("30_Areas/Idea.md", original, filed), record.rewritten.last())
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Idea.md to 30_Areas/Idea.md (links updated in 1 note)") }
    }

    @Test
    fun `a link rewrite whose save wrote the file before the index failed counts as written, in a move and its Undo`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        disk["30_Areas/A.md"] = "See [[00_Inbox/Plan]]."
        // Every save of A writes the file, then the index update fails.
        coEvery { noteRepository.saveNote("30_Areas/A.md", any()) } answers {
            disk[firstArg()] = secondArg()
            throw java.io.IOException("database or disk is full")
        }

        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record
        assertEquals("# Plan", disk["20_Projects/Plan.md"])
        assertEquals("See [[20_Projects/Plan]].", disk["30_Areas/A.md"])
        assertEquals(listOf("30_Areas/A.md"), record.rewritten.map { it.path })
        coVerify(exactly = 1) { git.commit("Move 00_Inbox/Plan.md to 20_Projects/Plan.md (links updated in 1 note)") }

        noteMoves.undo(record)
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
        assertNull(disk["20_Projects/Plan.md"])
        assertEquals("See [[00_Inbox/Plan]].", disk["30_Areas/A.md"])
    }

    @Test
    fun `an Undo once the move's day has ended puts the links back in its note, never re-burning the board`() = runBlocking {
        disk["00_Inbox/Plan.md"] = "# Plan"
        coEvery { board.rewriteText(today, any()) } returns true // the day's board linked to it
        val record = (noteMoves.relocate("00_Inbox/Plan.md", "20_Projects/Plan.md") as MoveOutcome.Done).record
        assertTrue(record.todayRewritten)
        // That night the burn wrote the day's note with the new link; Undo comes the next day.
        disk["10_Journal/2026-12-18.md"] = "- 09:00 Read [[20_Projects/Plan]]"
        every { clock.today } returns MutableStateFlow(today.plusDays(1))

        val undone = noteMoves.undo(record)

        assertTrue(undone is MoveOutcome.Done)
        assertEquals("# Plan", disk["00_Inbox/Plan.md"])
        assertEquals("- 09:00 Read [[00_Inbox/Plan]]", disk["10_Journal/2026-12-18.md"])
        coVerify(exactly = 1) { board.rewriteText(any(), any()) } // the move's own; the Undo never re-burns
    }
}
