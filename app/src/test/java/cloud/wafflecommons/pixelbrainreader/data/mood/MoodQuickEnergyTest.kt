package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickEnergy.EnergyTap
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickEnergy.Pending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MoodQuickEnergyTest {

    private val day = LocalDate.of(2026, 12, 12)
    private val tap = 1_797_000_000_000L
    private val asked = Pending(day, "4b763afe", 4, tap)
    private val minute = 60_000L

    @Test
    fun `the question the widget keeps reads back as written`() {
        val raw = MoodQuickEnergy.encode(asked)
        assertEquals("2026-12-12|4b763afe|4|1797000000000", raw)
        assertEquals(asked, MoodQuickEnergy.decode(raw))
    }

    @Test
    fun `anything this version didn't write is no question`() {
        listOf(
            null,
            "",
            "2026-12-12|4b763afe|4",
            "2026-12-12|4b763afe|4|1797000000000|x",
            "2026-13-12|4b763afe|4|1797000000000",
            "2026-12-12||4|1797000000000",
            "2026-12-12|#1|4|1797000000000",
            "2026-12-12|4b76 3afe|4|1797000000000",
            "2026-12-12|4b763afe|0|1797000000000",
            "2026-12-12|4b763afe|6|1797000000000",
            "2026-12-12|4b763afe|good|1797000000000",
            "2026-12-12|4b763afe|4|soon"
        ).forEach { raw -> assertNull("\"$raw\" read as a question", MoodQuickEnergy.decode(raw)) }
    }

    @Test
    fun `the widget asks for ten minutes from the face`() {
        assertTrue(MoodQuickEnergy.asking(asked, tap))
        assertTrue(MoodQuickEnergy.asking(asked, tap + 10 * minute - 1))
        assertFalse(MoodQuickEnergy.asking(asked, tap + 10 * minute))
        assertFalse(MoodQuickEnergy.asking(null, tap))
    }

    @Test
    fun `a clock set back before the face stops drawing the question, but its answer still counts`() {
        assertFalse(MoodQuickEnergy.asking(asked, tap - 1))
        assertEquals(EnergyTap.WRITE, MoodQuickEnergy.energyTap(asked, tap - 1))
    }

    @Test
    fun `a tap within the guard after the face is the face's own double tap`() {
        assertEquals(EnergyTap.IGNORE, MoodQuickEnergy.energyTap(asked, tap))
        assertEquals(EnergyTap.IGNORE, MoodQuickEnergy.energyTap(asked, tap + MoodQuickEnergy.TAP_GUARD_MS - 1))
        assertEquals(EnergyTap.WRITE, MoodQuickEnergy.energyTap(asked, tap + MoodQuickEnergy.TAP_GUARD_MS))
        assertEquals(EnergyTap.WRITE, MoodQuickEnergy.energyTap(asked, tap + 10 * minute - 1))
    }

    @Test
    fun `an answer counts while its question is kept, past the ten minutes, and none only draws the faces`() {
        // The row is still drawn until the end job clears the question: a tap there is an answer, not lost.
        assertEquals(EnergyTap.WRITE, MoodQuickEnergy.energyTap(asked, tap + 10 * minute))
        assertEquals(EnergyTap.WRITE, MoodQuickEnergy.energyTap(asked, tap + 120 * minute))
        assertEquals(EnergyTap.REDRAW, MoodQuickEnergy.energyTap(null, tap + minute))
    }

    @Test
    fun `a face right after an energy or a Skip is that tap's double`() {
        val rowTap = tap + 30_000L
        assertTrue(MoodQuickEnergy.faceIsDoubleTap(rowTap, rowTap))
        assertTrue(MoodQuickEnergy.faceIsDoubleTap(rowTap, rowTap + MoodQuickEnergy.TAP_GUARD_MS - 1))
        assertFalse(MoodQuickEnergy.faceIsDoubleTap(rowTap, rowTap + MoodQuickEnergy.TAP_GUARD_MS))
        assertFalse(MoodQuickEnergy.faceIsDoubleTap(rowTap, rowTap - 1))
        // No row tapped in this process yet.
        assertFalse(MoodQuickEnergy.faceIsDoubleTap(0L, rowTap))
    }
}
