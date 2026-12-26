package cloud.wafflecommons.pixelbrainreader.ui.guard

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the guard's page says of held changes, on the phone and on a second device (15.0's SD8). */
class HeldLineTest {

    @Test
    fun `the phone can edit, move to the private vault or allow`() {
        assertEquals(
            "1 item in 1 note. Nothing reaches your git remote until each one is edited, moved to the private vault, or allowed.",
            heldLine(items = 1, notes = 1, secondDevice = false)
        )
    }

    @Test
    fun `a second device is never sent to the phone's private vault`() {
        assertEquals(
            "3 items in 2 notes. Nothing reaches your git remote until each one is edited or allowed.",
            heldLine(items = 3, notes = 2, secondDevice = true)
        )
    }
}
