package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The vault pings' Android side (15.0's VP): their one notice. Mocked in tests. */
@Singleton
class VaultPingNotifier @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** Shows the notice, or updates it in place. */
    fun post(notice: PingNotice) = NotificationHelper.postVaultPings(context, notice)

    /** Updates the notice only while it still shows: one the owner swiped away stays away. */
    fun refresh(notice: PingNotice) {
        if (NotificationHelper.vaultPingsShowing(context)) NotificationHelper.postVaultPings(context, notice)
    }

    fun cancel() = NotificationHelper.cancelVaultPings(context)
}
