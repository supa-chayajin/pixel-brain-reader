package cloud.wafflecommons.pixelbrainreader.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveLinesTest {

    @Test
    fun `an Undo shows soon after its move, and acts while its snackbar can still be up`() {
        val offer = MoveUndoOffer(1, "Moved", at = 1_000)
        assertTrue(MoveUndoWindow.canShow(offer, 1_000))
        assertTrue(MoveUndoWindow.canShow(offer, 16_000))
        assertFalse(MoveUndoWindow.canShow(offer, 16_001))
        assertTrue(MoveUndoWindow.canAct(offer, 151_000))
        assertFalse(MoveUndoWindow.canAct(offer, 151_001))
        assertFalse(MoveUndoWindow.canAct(offer, 999)) // a clock before the move: never
    }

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
