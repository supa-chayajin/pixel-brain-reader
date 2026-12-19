package cloud.wafflecommons.pixelbrainreader.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the Places page's Allow turns into Open settings (15.0's EC, after the review). */
class PlaceAskingTest {

    /** One answer: what the page shows next, and what it carries to the answer after. */
    private data class Step(val stopsAsking: Boolean, val unchanged: Boolean)

    private fun answer(lacking: Boolean, before: Boolean, now: Boolean, unchangedBefore: Boolean) = Step(
        PlaceAsking.stopsAsking(lacking, before, now, unchangedBefore),
        PlaceAsking.unchanged(lacking, before, now)
    )

    @Test
    fun `refused once the system asks again, refused once more it stops`() {
        val first = answer(lacking = true, before = false, now = true, unchangedBefore = false)
        assertFalse(first.stopsAsking)
        val second = answer(lacking = true, before = true, now = false, unchangedBefore = first.unchanged)
        assertTrue(second.stopsAsking)
    }

    @Test
    fun `a dialog dismissed refuses nothing, a second answer that changes nothing opens the app's page`() {
        // Never refused before (the approximate location came from Daily's weather card): Back on the upgrade.
        val dismissed = answer(lacking = true, before = false, now = false, unchangedBefore = false)
        assertFalse(dismissed.stopsAsking)
        assertTrue(dismissed.unchanged)
        // Dismissed again, or a request the system no longer shows (refused in an earlier session).
        assertTrue(answer(lacking = true, before = false, now = false, unchangedBefore = dismissed.unchanged).stopsAsking)
    }

    @Test
    fun `a refusal between resets the count, and nothing lacking never opens the app's page`() {
        val refused = answer(lacking = true, before = false, now = true, unchangedBefore = true)
        assertFalse(refused.stopsAsking)
        assertFalse(refused.unchanged)
        assertFalse(answer(lacking = false, before = true, now = false, unchangedBefore = true).stopsAsking)
        assertFalse(answer(lacking = false, before = false, now = false, unchangedBefore = false).unchanged)
    }
}
