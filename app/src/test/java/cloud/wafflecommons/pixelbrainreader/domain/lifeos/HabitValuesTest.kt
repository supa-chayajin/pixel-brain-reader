package cloud.wafflecommons.pixelbrainreader.domain.lifeos

import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class HabitValuesTest {

    @Test
    fun `a day's number is done at its target, partial above zero, skipped at zero`() {
        assertEquals(HabitStatus.COMPLETED, HabitValues.statusOf(2000.0, 2000.0))
        assertEquals(HabitStatus.COMPLETED, HabitValues.statusOf(2250.0, 2000.0))
        assertEquals(HabitStatus.PARTIAL, HabitValues.statusOf(1750.0, 2000.0))
        assertEquals(HabitStatus.SKIPPED, HabitValues.statusOf(0.0, 2000.0))
    }

    @Test
    fun `a press is a glass for ml, mg and g, one otherwise`() {
        assertEquals(250.0, HabitValues.stepOf("ml"), 0.0)
        assertEquals(250.0, HabitValues.stepOf(" ML "), 0.0)
        assertEquals(250.0, HabitValues.stepOf("g"), 0.0)
        assertEquals(250.0, HabitValues.stepOf("mg"), 0.0)
        assertEquals(1.0, HabitValues.stepOf("pages"), 0.0)
        assertEquals(1.0, HabitValues.stepOf(""), 0.0)
    }
}
