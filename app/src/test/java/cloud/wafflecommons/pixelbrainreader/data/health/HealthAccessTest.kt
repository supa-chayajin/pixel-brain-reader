package cloud.wafflecommons.pixelbrainreader.data.health

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the app asks Health Connect for (13.6, SM1), and what a request's answer means. */
class HealthAccessTest {

    private val core = setOf("android.permission.health.READ_STEPS", "android.permission.health.READ_SLEEP")
    private val optional = setOf("android.permission.health.READ_RESTING_HEART_RATE")

    @Test
    fun `the history read is Health Connect's own permission`() {
        assertEquals("android.permission.health.READ_HEALTH_DATA_HISTORY", HealthAccess.HISTORY_PERMISSION)
    }

    @Test
    fun `the history read is asked for only where the phone can grant it`() {
        assertEquals(core + optional + HealthAccess.HISTORY_PERMISSION, HealthAccess.requested(core, optional, historyAvailable = true))
        assertEquals(core + optional, HealthAccess.requested(core, optional, historyAvailable = false))
    }

    @Test
    fun `connected means every core grant, whatever the optional ones and the history read`() {
        val requested = HealthAccess.requested(core, optional, historyAvailable = true)

        assertEquals(ConnectOutcome.ALL, HealthAccess.outcome(requested, core, requested))
        assertEquals(ConnectOutcome.CONNECTED_WITHOUT_SOME, HealthAccess.outcome(core, core, requested))
        assertEquals(ConnectOutcome.CONNECTED_WITHOUT_SOME, HealthAccess.outcome(core + optional, core, requested))
        assertEquals(ConnectOutcome.CONNECTED_WITHOUT_SOME, HealthAccess.outcome(core + HealthAccess.HISTORY_PERMISSION, core, requested))
        // The history read or an optional grant alone isn't a connection.
        assertEquals(ConnectOutcome.NOT_CONNECTED, HealthAccess.outcome(setOf(HealthAccess.HISTORY_PERMISSION), core, requested))
        assertEquals(ConnectOutcome.NOT_CONNECTED, HealthAccess.outcome(optional, core, requested))
        assertEquals(ConnectOutcome.NOT_CONNECTED, HealthAccess.outcome(emptySet(), core, requested))
        // A phone without the history read: every requested grant is all of them.
        val withoutHistory = HealthAccess.requested(core, optional, historyAvailable = false)
        assertEquals(ConnectOutcome.ALL, HealthAccess.outcome(core + optional, core, withoutHistory))
    }
}
