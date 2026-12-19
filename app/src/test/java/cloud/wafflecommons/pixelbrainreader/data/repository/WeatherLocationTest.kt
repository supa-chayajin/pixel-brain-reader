package cloud.wafflecommons.pixelbrainreader.data.repository

import com.google.android.gms.location.Granularity
import com.google.android.gms.location.Priority
import org.junit.Assert.assertEquals
import org.junit.Test

/** The weather's fix stays approximate once Places holds the precise location (15.0's EC). */
class WeatherLocationTest {

    @Test
    fun `the cached fix is asked coarse whatever the grant`() {
        assertEquals(Granularity.GRANULARITY_COARSE, WeatherLocation.last().granularity)
    }

    @Test
    fun `the active fix is asked coarse, at the balanced priority it always had`() {
        val request = WeatherLocation.current()
        assertEquals(Granularity.GRANULARITY_COARSE, request.granularity)
        assertEquals(Priority.PRIORITY_BALANCED_POWER_ACCURACY, request.priority)
    }
}
