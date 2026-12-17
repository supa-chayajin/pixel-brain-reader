package cloud.wafflecommons.pixelbrainreader.wear.today

import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitNumberTest {

    private val water = HabitNumber(value = 1500.0, target = 2000.0, unit = "ml", step = 250.0)

    @Test
    fun `the stepper runs to twice the target, in whole steps`() {
        assertEquals(4000.0, water.top, 0.0)
        assertEquals(15, water.steps)
    }

    @Test
    fun `past the target, the stepper always reaches a few steps beyond the value`() {
        val over = water.copy(value = 5000.0)

        assertEquals(6000.0, over.top, 0.0)
        assertEquals(23, over.steps)
    }

    @Test
    fun `the top never passes the bridge's bound`() {
        val huge = HabitNumber(value = 0.0, target = WatchActions.MAX_HABIT_VALUE, unit = "", step = 1.0)

        assertEquals(WatchActions.MAX_HABIT_VALUE, huge.top, 0.0)
    }

    @Test
    fun `its text, with the unit and thousands`() {
        assertEquals("1,500 / 2,000 ml", water.text())
        assertEquals("1,750 / 2,000 ml", water.text(1750.0))
        assertEquals("3 / 8", HabitNumber(3.0, 8.0, "", 1.0).text())
        assertEquals("2.5", HabitNumber.format(2.5))
        assertEquals("1,500 of 2,000 ml", water.spoken())
    }

    @Test
    fun `only a change of half a step or more is sent`() {
        assertFalse(water.changed(1500.0))
        assertFalse(water.changed(1600.0))
        assertTrue(water.changed(1750.0))
        assertTrue(water.changed(1250.0))
    }

    @Test
    fun `the stepper's value goes out on its nearest step, between 0 and the top`() {
        assertEquals(1500.0, water.snap(1612.3), 0.0)
        assertEquals(1750.0, water.snap(1630.0), 0.0)
        assertEquals(0.0, water.snap(-10.0), 0.0)
        assertEquals(4000.0, water.snap(9000.0), 0.0)
    }

    @Test
    fun `a habit's number needs a target, a missing step is 1, an unreadable value 0`() {
        assertNull(HabitNumber.of(WatchHabit("h", "Read")))
        assertNull(HabitNumber.of(WatchHabit("h", "Read", target = 0.0)))
        assertEquals(HabitNumber(0.0, 8.0, "glasses", 1.0), HabitNumber.of(WatchHabit("h", "Glasses", target = 8.0, unit = "glasses", value = Double.NaN, step = 0.0)))
    }
}
