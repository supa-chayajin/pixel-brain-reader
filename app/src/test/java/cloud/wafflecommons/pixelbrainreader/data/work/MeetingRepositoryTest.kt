package cloud.wafflecommons.pixelbrainreader.data.work

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.PathContent
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MeetingRepositoryTest {

    private val fileContentDao: FileContentDao = mockk()
    private val repository = MeetingRepository(fileContentDao, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

    private fun tagged(title: String) = "---\ntitle: \"$title\"\ntags:\n  - reunion\n---\n# $title\n"

    @Test
    fun `a daily note is never a meeting, live or archived, even when tagged as one`() = runTest {
        coEvery { fileContentDao.contentsUnder("") } returns listOf(
            PathContent("30_Areas/Réunions/2026-12-01 Point.md", tagged("Point")),
            PathContent("10_Journal/2026-12-02.md", tagged("2026-12-02")),
            PathContent("90_Archives/91_Journal/2026/11/2026-11-03.md", tagged("2026-11-03"))
        )

        assertEquals(listOf("30_Areas/Réunions/2026-12-01 Point.md"), repository.meetings().map { it.note.path })
    }
}
