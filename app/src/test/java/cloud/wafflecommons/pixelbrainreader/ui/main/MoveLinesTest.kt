package cloud.wafflecommons.pixelbrainreader.ui.main

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveLinesTest {

    @Test
    fun `a move says how many notes had their links updated`() {
        assertEquals("Moved", MoveLines.done("Moved", 0))
        assertEquals("Renamed · links updated in 1 note", MoveLines.done("Renamed", 1))
        assertEquals("Filed in 30_Areas · links updated in 4 notes", MoveLines.done("Filed in 30_Areas", 4))
    }

    @Test
    fun `a held move says the guard holds it`() {
        assertEquals("Moved · held by the confidentiality guard", MoveLines.held("Moved"))
    }
}
