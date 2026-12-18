package cloud.wafflecommons.pixelbrainreader.data.sync

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The vault pings' Android side (15.0's VP): their one notice. Mocked in tests. */
@Singleton
class VaultPingNotifier @Inject constructor(@param:ApplicationContext private val context: Context) {

    /**
     * Shows the notice, or updates it in place; false when Android can't show it (the permission, the
     * app's notifications or the channel turned off).
     */
    fun post(notice: PingNotice): Boolean = NotificationHelper.postVaultPings(context, notice)

    /** Updates the notice only while it still shows: one the owner swiped away stays away. */
    fun refresh(notice: PingNotice) {
        if (showing()) NotificationHelper.postVaultPings(context, notice)
    }

    /** True while the notice shows (neither tapped, swiped nor cleared). */
    fun showing(): Boolean = NotificationHelper.vaultPingsShowing(context)

    fun cancel() = NotificationHelper.cancelVaultPings(context)
}
