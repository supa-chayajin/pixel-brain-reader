package cloud.wafflecommons.pixelbrainreader.data.meetings

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * A meeting's reminder comes ten minutes before it, and Screen-share safe goes on as the call starts (15.1's
 * MT): the title leaves the reminder that already waits in the shade, as it would never have been written there
 * a moment later. For the app's life.
 */
class SharedScreenReminders @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val modes: ModesRepository
) {
    suspend fun follow() {
        modes.visibility.map { it.screenShareSafe }.distinctUntilChanged().filter { it }
            .collect { NotificationHelper.hideMeetingTitles(context) }
    }
}
