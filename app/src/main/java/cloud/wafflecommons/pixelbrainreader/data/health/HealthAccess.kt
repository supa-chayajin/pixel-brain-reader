package cloud.wafflecommons.pixelbrainreader.data.health

import androidx.health.connect.client.permission.HealthPermission

/** How a Health Connect permission request ended, for the Health Connect page's message (13.6, SM1). */
enum class ConnectOutcome { ALL, CONNECTED_WITHOUT_SOME, NOT_CONNECTED }

/** The permission sets the app asks Health Connect for (13.6, SM1). Pure: the manager gives its sets. */
object HealthAccess {

    /** Reads older than 30 days before the app's first grant (Health Connect's own limit without it). */
    const val HISTORY_PERMISSION = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    /** Core + optional, and the history read only where this phone's Health Connect can grant it. */
    fun requested(core: Set<String>, optional: Set<String>, historyAvailable: Boolean): Set<String> =
        if (historyAvailable) core + optional + HISTORY_PERMISSION else core + optional

    /** Connected = every core grant; the optional grants and the history read never decide it. */
    fun outcome(granted: Set<String>, core: Set<String>, requested: Set<String>): ConnectOutcome = when {
        !granted.containsAll(core) -> ConnectOutcome.NOT_CONNECTED
        granted.containsAll(requested) -> ConnectOutcome.ALL
        else -> ConnectOutcome.CONNECTED_WITHOUT_SOME
    }
}
