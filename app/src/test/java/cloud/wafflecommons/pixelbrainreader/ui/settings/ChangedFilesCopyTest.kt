package cloud.wafflecommons.pixelbrainreader.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangedFilesCopyTest {

    @Test
    fun `a read-only device's lines never name Push now nor claim it saved anything`() {
        assertFalse(changedFilesSummaryLine(readOnly = true).contains("Push now"))
        assertFalse(changedFilesEmptyLine(readOnly = true).contains("Push now"))
        assertFalse(changedFilesEmptyLine(readOnly = true).contains("saved"))
    }

    @Test
    fun `a writing device's summary still explains Push now`() {
        assertTrue(changedFilesSummaryLine(readOnly = false).contains("Push now"))
        assertTrue(changedFilesEmptyLine(readOnly = false).startsWith("Nothing waiting"))
    }
}
